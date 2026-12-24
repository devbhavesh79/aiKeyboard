/**
 * LLM router. Tries each AI provider that has a key, in order, until one returns a VALID answer.
 * If none does, it throws AiUnavailableError. It never makes up an answer.
 */

export class AiUnavailableError extends Error {
  constructor(message: string, public readonly reason: 'no_key' | 'failed') {
    super(message);
    this.name = 'AiUnavailableError';
  }
}

interface Provider {
  id: string;
  name: string;
  url: string;
  keyEnv: string;
  modelEnv: string;
  models: string[];
  extra?: Record<string, unknown>;
}

/** Model names change often. Override with e.g. GEMINI_MODEL=... in .env instead of editing code. */
const PROVIDERS: Provider[] = [
  {
    id: 'gemini', name: 'Google Gemini', keyEnv: 'GEMINI_API_KEY', modelEnv: 'GEMINI_MODEL',
    url: 'https://generativelanguage.googleapis.com/v1beta/openai/chat/completions',
    // Flash-Lite models answer fastest; the bigger ones are backup.
    models: ['gemini-3.5-flash-lite', 'gemini-3.1-flash-lite', 'gemini-3.6-flash', 'gemini-flash-latest'], extra: { reasoning_effort: 'minimal' }
  },
  {
    id: 'groq', name: 'Groq', keyEnv: 'GROQ_API_KEY', modelEnv: 'GROQ_MODEL',
    url: 'https://api.groq.com/openai/v1/chat/completions',
    models: ['openai/gpt-oss-120b'], extra: { reasoning_effort: 'low' }
  },
  {
    id: 'nvidia', name: 'NVIDIA', keyEnv: 'NVIDIA_API_KEY', modelEnv: 'NVIDIA_MODEL',
    url: 'https://integrate.api.nvidia.com/v1/chat/completions',
    models: ['openai/gpt-oss-120b', 'meta/llama-3.3-70b-instruct']
  },
  {
    id: 'openai', name: 'OpenAI', keyEnv: 'OPENAI_API_KEY', modelEnv: 'OPENAI_MODEL',
    url: 'https://api.openai.com/v1/chat/completions', models: ['gpt-4o-mini']
  },
  {
    id: 'openrouter', name: 'OpenRouter', keyEnv: 'OPENROUTER_API_KEY', modelEnv: 'OPENROUTER_MODEL',
    url: 'https://openrouter.ai/api/v1/chat/completions', models: ['openai/gpt-oss-120b']
  },
  {
    id: 'deepseek', name: 'DeepSeek', keyEnv: 'DEEPSEEK_API_KEY', modelEnv: 'DEEPSEEK_MODEL',
    url: 'https://api.deepseek.com/chat/completions', models: ['deepseek-chat']
  }
];

/** Someone is waiting in a chat: if a model has not answered by then, the next one starts alongside it. */
const START_NEXT_AFTER_MS = Number(process.env.AI_START_NEXT_AFTER_MS) || 2500;
/** With a streamed answer the first words come early, so silence shows sooner that a model is stuck. */
const QUIET_STREAM_MS = Math.min(1800, START_NEXT_AFTER_MS);
const TOTAL_TIMEOUT_MS = Number(process.env.AI_TIMEOUT_MS) || 15000;

interface Attempt { provider: Provider; model: string }

function parseJson(raw: string): any {
  const start = raw.indexOf('{');
  const end = raw.lastIndexOf('}');
  if (start < 0 || end <= start) throw new Error('no JSON in answer');
  return JSON.parse(raw.slice(start, end + 1));
}

/** Server-sent events: `data: {"choices":[{"delta":{"content":"..."}}]}` */
async function readStream(res: Response, onPartial: (soFar: string) => void): Promise<string> {
  const reader = res.body!.pipeThrough(new TextDecoderStream()).getReader();
  let rest = '', content = '';
  for (;;) {
    const { value, done } = await reader.read();
    const lines = (rest + (value ?? '\n')).split('\n');
    rest = lines.pop()!;
    const before = content.length;
    for (const line of lines) {
      const json = line.startsWith('data:') ? line.slice(5).trim() : '';
      if (json && json !== '[DONE]') content += JSON.parse(json)?.choices?.[0]?.delta?.content || '';
    }
    if (content.length > before) onPartial(content);
    if (done) break;
  }
  if (!content.trim()) throw new Error('empty answer');
  return content;
}

export class LlmService {
  /** Keyed by provider id (bad key) or provider/model (rate limit, retired model). */
  private cooldownUntil: Record<string, number> = {};
  private noExtras = new Set<string>();
  /** Models that were too slow just now go to the back of the line for a while. */
  private slowUntil: Record<string, number> = {};
  private lastError: Record<string, string> = {};

  // Keys are read on every call, so they work no matter when .env was loaded.
  private key(p: Provider): string {
    const k = (process.env[p.keyEnv] || '').trim();
    return !k || /^(MY_|YOUR_)/i.test(k) ? '' : k;
  }

  hasKey(): boolean {
    return PROVIDERS.some(p => this.key(p));
  }

  status() {
    return PROVIDERS.map(p => ({
      id: p.id,
      name: p.name,
      configured: Boolean(this.key(p)),
      active: Boolean(this.key(p)) && Date.now() >= (this.cooldownUntil[p.id] || 0),
      currentModel: process.env[p.modelEnv] || p.models[0],
      lastError: this.lastError[p.id] || null
    }));
  }

  private attempts(): Attempt[] {
    const ready = (id: string) => Date.now() >= (this.cooldownUntil[id] || 0);
    const list = PROVIDERS.filter(p => this.key(p) && ready(p.id)).flatMap(provider =>
      (process.env[provider.modelEnv] ? [process.env[provider.modelEnv]!] : provider.models)
        .filter(model => ready(`${provider.id}/${model}`))
        .map(model => ({ provider, model })));
    const slow = (a: Attempt) => Number(Date.now() < (this.slowUntil[`${a.provider.id}/${a.model}`] || 0));
    return list.sort((a, b) => slow(a) - slow(b)); // otherwise the listed order, best first
  }

  /**
   * Returns the first VALID answer. `validate` must throw if an answer is unusable.
   * The next model starts when one fails, or when one is slow; the losers are cancelled.
   * `onPartial` gets the unfinished answer while it is written, always from one model at a time.
   */
  async askJson<T>(system: string, user: object, validate: (data: any) => T, onPartial?: (soFar: string) => void): Promise<{ data: T; provider: string }> {
    if (!this.hasKey()) throw new AiUnavailableError('No AI key is set on the server.', 'no_key');
    const queue = this.attempts();
    const stop = new AbortController();
    const text = JSON.stringify(user);

    return new Promise((resolve, reject) => {
      let running = 0;
      let done = false;
      let writer: string | null = null; // the model whose unfinished answer is being shown
      let timer: NodeJS.Timeout | undefined;
      const finish = (action: () => void) => {
        if (done) return;
        done = true;
        clearTimeout(timer);
        clearTimeout(deadline);
        action();
        stop.abort();
      };
      const fail = () => finish(() => reject(new AiUnavailableError('The AI service did not give a usable answer.', 'failed')));
      const deadline = setTimeout(fail, TOTAL_TIMEOUT_MS);

      const startNext = () => {
        clearTimeout(timer);
        if (done) return;
        const next = queue.shift();
        if (!next) { if (!running) fail(); return; }
        const id = `${next.provider.id}/${next.model}`;
        if (Date.now() < (this.cooldownUntil[next.provider.id] || 0)) return startNext(); // its key was just refused
        running++;
        const waitForNext = () => {
          clearTimeout(timer);
          timer = setTimeout(() => { this.slowUntil[id] = Date.now() + 120000; startNext(); }, onPartial ? QUIET_STREAM_MS : START_NEXT_AFTER_MS);
        };
        waitForNext();
        this.call(next.provider, next.model, system, text, stop.signal, onPartial && (soFar => {
          if (done || (writer ??= id) !== id) return;
          waitForNext(); // it is writing, so no second model is needed
          onPartial(soFar);
        }))
          .then(content => {
            const data = validate(parseJson(content));
            finish(() => {
              delete this.lastError[next.provider.id];
              resolve({ data, provider: `${next.provider.name} (${next.model})` });
            });
          })
          .catch(err => {
            running--;
            if (writer === id) writer = null;
            if (done) return;
            this.noteFailure(next, err);
            startNext();
          });
      };
      startNext();
    });
  }

  private noteFailure({ provider, model }: Attempt, err: any) {
    const status: number | undefined = err?.status;
    const pause = (key: string, ms: number) => (this.cooldownUntil[key] = Date.now() + ms);
    // Never log message text or keys: only the provider, model and error kind.
    this.lastError[provider.id] = status ? `HTTP ${status}` : String(err?.message || err).slice(0, 80);
    console.warn(`[AI] ${provider.id}/${model} failed: ${this.lastError[provider.id]}`);
    if (status === 401 || status === 403) pause(provider.id, 60000);
    else if (status === 404) pause(`${provider.id}/${model}`, 3600000); // retired model
    else if (status === 429) pause(`${provider.id}/${model}`, 30000);
    else if (status && status >= 500) pause(`${provider.id}/${model}`, 10000);
  }

  private async call(p: Provider, model: string, system: string, user: string, signal: AbortSignal, onPartial?: (soFar: string) => void): Promise<string> {
    const base = {
      model,
      messages: [{ role: 'system', content: system }, { role: 'user', content: user }],
      temperature: 0.2
    };
    const send = (body: object) => fetch(process.env[`${p.id.toUpperCase()}_URL`] || p.url, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${this.key(p)}` },
      body: JSON.stringify(body),
      signal
    });

    const id = `${p.id}/${model}`;
    let res = await send(this.noExtras.has(id) ? base : { ...base, response_format: { type: 'json_object' }, ...(p.extra || {}), ...(onPartial ? { stream: true } : {}) });
    // Some models reject the optional settings; remember that, so only the first call pays for it.
    if (res.status === 400 && !this.noExtras.has(id)) {
      res = await send(base);
      if (res.ok) this.noExtras.add(id);
    }
    if (!res.ok) throw Object.assign(new Error(`HTTP ${res.status}`), { status: res.status });
    if (onPartial && (res.headers.get('content-type') || '').includes('event-stream')) return readStream(res, onPartial);
    const data: any = await res.json();
    const content = data?.choices?.[0]?.message?.content;
    if (typeof content !== 'string' || !content.trim()) throw new Error('empty answer');
    return content;
  }
}

export const llmService = new LlmService();
