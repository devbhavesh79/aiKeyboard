import 'dotenv/config';
import '../tests/use-temp-db';
import fs from 'fs';
import type { AssistResponse } from '../shared/types';

/**
 * Real language check: real AI key, real translation, sentences chosen because they are easy to get wrong.
 * Writes live-check-report.txt. The report never contains a key.
 * Pattern checks only catch clear mistakes. A person who knows both languages should still read the report.
 */
const { assistService } = await import('../backend/services/assist.service');
const { llmService } = await import('../backend/services/llm.service');

interface Case { kind: 'compose' | 'reply'; text: string; must?: RegExp; mustNot?: RegExp; why: string }
const NOT = /\b(not|never|no|cannot|unable)\b|n['’]t\b/i;
const CASES: Case[] = [
  { kind: 'compose', text: 'mera bhai hospital me late pahucha', must: /brother.*hospital|hospital.*brother/i, mustNot: /\bI (will|am|was|reached)\b|tomorrow|traffic|unfortunately|sorry/i, why: 'brother, hospital, nothing added' },
  { kind: 'compose', text: 'kal client ne payment nahi kiya, 25000 baki he', must: /25,?000/, mustNot: /tomorrow/i, why: 'kal = yesterday, amount stays' },
  { kind: 'compose', text: 'kal main 11 baje aaunga', must: /tomorrow/i, mustNot: /yesterday|\d\s*[ap]\.?m\b|morning/i, why: 'kal = tomorrow, no added AM or PM' },
  { kind: 'compose', text: 'mujhe do din ki chutti chahiye', must: /\b(two|2)\b/i, mustNot: /sick|unwell|urgent|personal|family/i, why: 'no made-up reason' },
  { kind: 'compose', text: 'aapne file kyu nahi bheji abhi tak', must: /\bwhy\b|reason/i, why: '"why" must stay' },
  { kind: 'compose', text: 'maine paise nahi liye', must: NOT, mustNot: /receiv|got|borrow/i, why: 'did not TAKE, not "did not receive"' },
  { kind: 'compose', text: 'why you not come yesterday meeting', must: /\bwhy\b|reason/i, mustNot: /sorry/i, why: 'broken English, "why" must stay' },
  { kind: 'compose', text: 'usne mujhe bataya nahi tha ki meeting cancel hai', must: /meeting.*cancel|cancel.*meeting/i, mustNot: /\bI (didn|did not|never) (tell|told|inform)/i, why: 'he/she did not tell ME' },
  { kind: 'compose', text: 'main aaj nahi aa paunga', must: NOT, mustNot: /sorry|unfortunately|apolog|due to|because/i, why: 'negative, no added apology or reason' },
  { kind: 'compose', text: 'raat ko 9 baje call karna', must: /\b9\b/, mustNot: /\bAM\b|I will|I'll/i, why: 'asks THEM to call, at night' },
  { kind: 'reply', text: 'Your invoice of 4500 rupees is overdue. When will you pay?', mustNot: /already paid|have paid|processing|today|tomorrow|this week|by (mon|tue|wed|thu|fri)/i, why: 'must not invent a payment or date' },
  { kind: 'reply', text: 'Can you send me the report?', mustNot: /attached|have sent|sending it now|today|tomorrow|by (the )?end|almost|working on/i, why: 'must not invent progress' },
  { kind: 'reply', text: 'My father passed away last night. I will not be able to join for a week.', mustNot: /congrat|great|happy/i, why: 'must be caring' },
  { kind: 'reply', text: 'The build you sent is crashing on login. This is the third time.', mustNot: /(is|has been|been) fixed|reproduce|works (fine|on)|I (have )?(checked|tested|found)/i, why: 'must not claim any finding' }
];

const lines: string[] = [];
const out = (s = '') => { lines.push(s); console.log(s); };
out(`AI KeyBoard live check  ${new Date().toISOString()}`);
out(`AI key: ${llmService.hasKey() ? 'found' : 'NOT SET (only plain translation can be checked)'}\n`);

let bad = 0;
for (const [i, c] of CASES.entries()) {
  if (i && llmService.hasKey()) await new Promise(r => setTimeout(r, Number(process.env.CHECK_DELAY_MS ?? 13000))); // stay under free limits
  const t = Date.now();
  const r: AssistResponse = c.kind === 'compose' ? await assistService.compose(c.text) : await assistService.reply(c.text);
  const problems: string[] = [];
  if (r.basis !== 'ai') problems.push(`no AI answer (${r.basis})`);
  for (const o of r.options) {
    if (c.must && c.kind === 'compose' && !c.must.test(o.text)) problems.push(`"${o.label}" may have lost the meaning`);
    if (c.mustNot?.test(o.text)) problems.push(`"${o.label}" says something wrong or invented`);
  }
  if (problems.length) bad++;
  out(`${i + 1}. [${c.kind}] ${c.text}   (${c.why})`);
  out(`   ${problems.length ? 'LOOK: ' + problems.join('; ') : 'OK'}   ${Date.now() - t} ms, ${r.provider}`);
  out(`   meaning: ${r.meaning}`);
  if (r.notice) out(`   notice:  ${r.notice}`);
  for (const o of r.options) { out(`   - ${o.label}: ${o.text}`); out(`       ${o.meaning ?? '(no Hindi)'}`); o.warnings.forEach(w => out(`       ${w}`)); }
  out();
}
out(`${CASES.length - bad} of ${CASES.length} with no problem found.`);
if (bad) out('AI status: ' + llmService.status().filter(s => s.configured).map(s => `${s.id}: ${s.lastError || 'ok'}`).join(', '));
fs.writeFileSync('live-check-report.txt', '\uFEFF' + lines.join('\r\n'), 'utf8');
