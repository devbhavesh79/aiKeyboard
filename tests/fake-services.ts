import http from 'http';
import { AddressInfo } from 'net';

/**
 * Stand-ins for the AI provider and the translation engine, so failures can be forced.
 * They prove the app handles answers and errors correctly. They say NOTHING about language quality:
 * for that, run `npm run check:live` with a real key.
 */
export type AiMode = 'good' | 'badjson' | 'wronglang' | 'ratelimit' | 'badkey' | 'lostnumber' | 'slow' | 'strict400' | 'firststuck' | 'allstuck';

export async function startFakes() {
  const state = { ai: 'good' as AiMode, translateUp: true, aiCalls: 0, translateCalls: 0, lastSystem: '', models: [] as string[], lastUser: null as any };

  const ai = http.createServer((req, res) => {
    let body = '';
    req.on('data', c => (body += c));
    req.on('end', async () => {
      state.aiCalls++;
      const b = JSON.parse(body);
      state.models.push(b.model);
      state.lastSystem = b.messages[0].content;
      state.lastUser = JSON.parse(b.messages[1].content);
      const send = (code: number, content?: string) => {
        res.writeHead(code, { 'content-type': 'application/json' });
        res.end(JSON.stringify(content === undefined ? { error: 'x' } : { choices: [{ message: { content } }] }));
      };
      if (state.ai === 'allstuck' || (state.ai === 'firststuck' && b.model === 'gemini-3.5-flash-lite')) return; // never answers
      if (state.ai === 'ratelimit') return send(429);
      if (state.ai === 'badkey') return send(401);
      if (state.ai === 'badjson') return send(200, 'Sure! Here is your answer');
      if (state.ai === 'strict400' && b.response_format) return send(400);
      if (state.ai === 'slow') await new Promise(r => setTimeout(r, 1500));
      const u = state.lastUser;
      if ('texts' in u) return send(200, JSON.stringify({ meanings: u.texts.map(() => 'एआई अनुवाद') }));
      if ('message' in u) {
        const t = `[${u.message.slice(0, 12)}]`.replace(/[[\]]/g, '"');
        const pre = state.ai === 'wronglang' ? 'Main aapko kal batata hoon' : '';
        return send(200, '```json\n' + JSON.stringify({
          meaning: 'संदेश का अर्थ',
          options: [
            { stance: 'safe', text: pre || `Thank you for your message about ${t}. I will check and get back to you.` },
            { stance: 'yes', text: pre || 'Yes, that works for me.' },
            { stance: 'no', text: pre || 'I am sorry, that is not possible for me.' },
            { stance: 'ask', text: pre || 'Could you please share more details?' }
          ]
        }) + '\n```');
      }
      const keep = state.ai === 'lostnumber' ? '' : ` ${(u.draft.match(/\d+|__PROTECTED_ENTITY_\d+__/g) || []).join(' ')}`;
      if (state.ai === 'wronglang') return send(200, JSON.stringify({ professional: 'kal main aaunga bhai', polite: 'kal aaunga' }));
      return send(200, JSON.stringify({
        meaning: 'मसौदे का अर्थ', unclear: '',
        professional: `Professional version.${keep}`, polite: `Polite version, please.${keep}`, friendly: `Friendly version!${keep}`, short: `Short.${keep}`
      }));
    });
  });

  const translate = http.createServer((req, res) => {
    const q = new URL(req.url!, 'http://x').searchParams;
    if (!state.translateUp) { res.writeHead(503); return res.end(); }
    res.writeHead(200, { 'content-type': 'application/json' });
    state.translateCalls++;
    const lines = q.get('q')!.split('\n').map(l => {
      const nums = (l.match(/\d+/g) || []).join(' ');
      return [q.get('tl') === 'hi' ? `हिन्दी अनुवाद ${nums}\n` : `Translated text ${nums}\n`, l];
    });
    res.end(JSON.stringify([lines, null, q.get('sl')]));
  });

  const listen = (s: http.Server) => new Promise<number>(r => s.listen(0, '127.0.0.1', () => r((s.address() as AddressInfo).port)));
  const aiUrl = `http://127.0.0.1:${await listen(ai)}/v1`;
  const translateUrl = `http://127.0.0.1:${await listen(translate)}/t`;
  return { state, aiUrl, translateUrl, close: () => { ai.close(); translate.close(); } };
}
