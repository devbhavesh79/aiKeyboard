import type { ApiResponse, AssistResponse, AssistStage, UserDictionaryEntry } from '../shared/types';

let accessCode = '';
try { accessCode = localStorage.getItem('ai-keyboard-code') || ''; } catch { /* storage not available */ }
export function setAccessCode(code: string) {
  accessCode = code.trim();
  try { localStorage.setItem('ai-keyboard-code', accessCode); } catch { /* kept until the page is closed */ }
}
const headers = () => ({ 'Content-Type': 'application/json', ...(accessCode ? { 'X-Access-Code': encodeURIComponent(accessCode) } : {}) });

export class ApiError extends Error { constructor(message: string, readonly needsCode: boolean) { super(message); } }

async function call<T>(method: string, url: string, body?: object, signal?: AbortSignal): Promise<T> {
  let res: Response;
  try {
    res = await fetch(url, { method, signal, headers: headers(), body: body && JSON.stringify(body) });
  } catch (e) {
    if ((e as Error).name === 'AbortError') throw e;
    throw new Error('Cannot reach the server. Is it still running?');
  }
  const json = (await res.json().catch(() => null)) as ApiResponse<T> | null;
  if (!json?.success) throw new ApiError(json?.error?.message || `Server error (${res.status}).`, res.status === 401);
  return json.data as T;
}

/** Reads the stages as they arrive. Returns the final answer. */
async function stream(url: string, body: object, signal: AbortSignal, onStage: (s: AssistStage) => void): Promise<AssistResponse> {
  let res: Response;
  try {
    res = await fetch(url, { method: 'POST', signal, headers: { ...headers(), Accept: 'application/x-ndjson' }, body: JSON.stringify(body) });
  } catch (e) {
    if ((e as Error).name === 'AbortError') throw e;
    throw new Error('Cannot reach the server. Is it still running?');
  }
  if (!res.ok || !res.body) {
    const json = (await res.json().catch(() => null)) as ApiResponse<never> | null;
    throw new ApiError(json?.error?.message || `Server error (${res.status}).`, res.status === 401);
  }
  const reader = res.body.pipeThrough(new TextDecoderStream()).getReader();
  let rest = '';
  for (;;) {
    const { value, done } = await reader.read();
    if (done) throw new Error('The connection was cut off. Please try again.');
    const lines = (rest + value).split('\n');
    rest = lines.pop()!;
    for (const line of lines) {
      const s = JSON.parse(line) as AssistStage;
      if (s.stage === 'error') throw new Error(s.message);
      if (s.stage === 'done') return s.data;
      onStage(s);
    }
  }
}

export type OnStage = (s: AssistStage) => void;
export interface Lang { replyLang: string; meaningLang: string }

export const api = {
  aiReady: () => call<{ aiReady: boolean }>('GET', '/api/v1/providers').then(d => d.aiReady),
  reply: (message: string, wantsToSay: string, l: Lang, signal: AbortSignal, onStage: OnStage) =>
    stream('/api/v1/assist/reply', { message, wantsToSay, ...l }, signal, onStage),
  compose: (draft: string, l: Lang, signal: AbortSignal, onStage: OnStage) =>
    stream('/api/v1/assist/compose', { draft, targetLang: l.replyLang, meaningLang: l.meaningLang }, signal, onStage),
  words: () => call<UserDictionaryEntry[]>('GET', '/api/v1/dictionary'),
  addWord: (term: string) => call<UserDictionaryEntry>('POST', '/api/v1/dictionary', { term, category: 'name', action: 'never_translate' }),
  removeWord: (id: string) => call('DELETE', `/api/v1/dictionary/${encodeURIComponent(id)}`)
};
