import { AssistOption, AssistResponse, AssistStage } from '../../shared/types';
import { composePrompt, meaningsPrompt, replyPrompt } from './assist.prompts';
import { dictionaryService } from './dictionary.service';
import { detectLanguage } from './language';
import { AiUnavailableError, llmService } from './llm.service';
import { translateService } from './translate.service';

/**
 * Assist engine shared by the web app, the Android keyboard and the Windows helper.
 *
 * Nothing here is assumed to be correct:
 *  - every option carries its meaning in the user's language, translated back by a separate engine;
 *  - numbers and links are compared between input and output, differences become warnings;
 *  - when the AI is not available, that is said openly instead of inventing an answer.
 */

const STANCE_LABEL: Record<string, string> = {
  safe: 'Best reply', yes: 'Say yes', no: 'Politely say no', ask: 'Ask for details',
  thanks: 'Thank them', greeting: 'Greet back', care: 'Show you care'
};

// Neutral on purpose: true for any message, commits the user to nothing.
const GENERAL_REPLIES: Array<{ en: string; hi: string }> = [
  { en: 'Thank you for your message. Let me check and get back to you.', hi: 'आपके संदेश के लिए धन्यवाद। मैं देखकर आपको बताता/बताती हूँ।' },
  { en: 'Noted, thank you. I will reply to you properly soon.', hi: 'ठीक है, धन्यवाद। मैं आपको जल्द ही ठीक से जवाब दूँगा/दूँगी।' },
  { en: 'Could you please share a few more details?', hi: 'क्या आप कृपया थोड़ी और जानकारी दे सकते हैं?' }
];

const noAiNotice = (e: unknown) => e instanceof AiUnavailableError && e.reason === 'no_key'
  ? 'No AI key is set, so tone choices and smart replies are off. Add a key to .env and restart.'
  : 'The AI did not answer just now. Please try again in a moment.';

const str = (v: unknown) => (typeof v === 'string' ? v.trim() : '');

const digits = (s: string) =>
  (s.replace(/(\d):00\b/g, '$1').replace(/[०-९]/g, d => String('०१२३४५६७८९'.indexOf(d))).replace(/(\d),(?=\d)/g, '$1').match(/\d+(?:\.\d+)?/g) || []);
const links = (s: string) => s.match(/https?:\/\/\S+|\S+@\S+\.\w+/g) || [];

const SAYS_DAY_PART = /\d\s*[ap]\.?m\b|\b(?:[ap]\.?m|morning|afternoon|noon|evening|tonight|night|subah|savere|dopahar|dopeher|shaam|sham|raat|rat|savar|sanje|bapore)\b|सुबह|सवेरे|दोपहर|शाम|रात|સવાર|બપોર|સાંજ|રાત/i;

/** Models like to turn "11 baje" into "11:00 AM". If the person never said so, take it out again: it may be 11 at night. */
export function removeInventedAmPm(source: string, output: string): string {
  if (SAYS_DAY_PART.test(source)) return output;
  return output.replace(/(\d{1,2}(?::\d{2})?)\s*[ap](?:\.m\.|m\b)/gi, (all, time, at) => {
    const endsSentence = /\.$/.test(all) && /^\s*($|[A-Z])/.test(output.slice(at + all.length));
    return time.replace(/:00$/, '') + (endsSentence ? '.' : '');
  });
}

/** Compares facts that must survive. Returns plain-language warnings. */
export function checkFacts(source: string, output: string, mode: 'compose' | 'reply'): string[] {
  const warnings: string[] = [];
  const src = new Set(digits(source)), out = new Set(digits(output));
  if (mode === 'compose') {
    const lost = [...src].filter(n => !out.has(n));
    if (lost.length) warnings.push(`Check: ${lost.join(', ')} is in your text but not in this version.`);
    const lostLinks = links(source).filter(l => !output.includes(l));
    if (lostLinks.length) warnings.push('Check: a link or email address changed.');
  }
  // "do din" can rightly become "2 days", so added numbers are flagged, not blocked.
  const added = [...out].filter(n => !src.has(n));
  if (added.length) warnings.push(`Check: ${added.join(', ')} was not in the original message.`);
  if (mode === 'reply' && detectLanguage(source) === 'en') {
    const promised = (output.match(/\b(today|tonight|tomorrow|(?:mon|tues|wednes|thurs|fri|satur|sun)day|this week|next week)\b/gi) || [])
      .filter(d => !new RegExp(`\\b${d}`, 'i').test(source));
    if (promised.length) warnings.push(`Check: "${promised[0]}" was not in the original message. Is it true?`);
  }
  const dayPart = output.match(/(?<=\d\s*)[ap]\.?m\b\.?|\b(?:morning|afternoon|evening|tonight|night)\b/i);
  if (dayPart && !SAYS_DAY_PART.test(source)) warnings.push(`Check: "${dayPart[0]}" was not in the original message.`);
  if (/\[[^\]]+\]|\{[^}]+\}/.test(output) && !/\[|\{/.test(source)) warnings.push('Check: this has a blank to fill in.');
  return warnings;
}

function inTargetLanguage(text: string, target: string): boolean {
  const d = detectLanguage(text);
  if (target === 'en') return d === 'en';
  if (target === 'hi' || target === 'mr') return d === 'hi';
  if (target === 'gu') return d === 'gu';
  return true;
}

type Progress = (stage: AssistStage) => void;

export class AssistService {
  private cache = new Map<string, AssistResponse>();

  private remember(key: string, value: AssistResponse): AssistResponse {
    if (value.basis === 'ai') {
      if (this.cache.size > 300) this.cache.delete(this.cache.keys().next().value!);
      this.cache.set(key, value);
    }
    return value;
  }

  private option(id: string, label: string, text: string, source: string, mode: 'compose' | 'reply'): AssistOption {
    text = removeInventedAmPm(source, text);
    return { id, label, text, meaning: null, warnings: checkFacts(source, text, mode) };
  }

  /** Shows the options first, then adds what each one means. */
  private async withMeanings(response: AssistResponse, meaningLang: string, progress?: Progress): Promise<AssistResponse> {
    progress?.({ stage: 'options', data: response });
    const texts = response.options.map(o => o.text);
    let meanings = await translateService.translateAll(texts, meaningLang);
    if (meanings.includes(null) && response.basis === 'ai') {
      meanings = await llmService.askJson(meaningsPrompt(meaningLang), { texts }, raw => {
        const list = Array.isArray(raw.meanings) ? raw.meanings.map(str) : [];
        if (list.length !== texts.length || list.some((m: string) => !m)) throw new Error('unusable meanings');
        return list as string[];
      }).then(r => r.data, () => meanings);
    }
    return { ...response, options: response.options.map((o, i) => ({ ...o, meaning: meanings[i] })) };
  }

  /** The user received `message`: explain it and suggest replies. */
  async reply(message: string, opts: { replyLang?: string; meaningLang?: string; wantsToSay?: string } = {}, progress?: Progress): Promise<AssistResponse> {
    const { replyLang = 'en', meaningLang = 'hi', wantsToSay = '' } = opts;
    const key = JSON.stringify(['r', message, replyLang, meaningLang, wantsToSay]);
    if (this.cache.has(key)) return this.cache.get(key)!;

    // The message translation does not depend on the AI, so the Hindi still shows if the AI is down.
    const directMeaning = translateService.translate(message, meaningLang);
    if (progress) directMeaning.then(meaning => meaning && progress({ stage: 'quick', meaning, translation: null }));
    try {
      const { data, provider } = await llmService.askJson(
        replyPrompt(replyLang, meaningLang),
        { message, wants_to_say: wantsToSay },
        raw => {
          const seen = new Set<string>();
          const options = (Array.isArray(raw.options) ? raw.options : [])
            .map((o: any) => ({ stance: str(o?.stance).toLowerCase(), text: str(o?.text) }))
            .filter((o: any) => o.text && inTargetLanguage(o.text, replyLang) && !seen.has(o.text.toLowerCase()) && seen.add(o.text.toLowerCase()));
          if (options.length < 2) throw new Error('unusable replies');
          return { meaning: str(raw.meaning), options: options.slice(0, 4) };
        }
      );
      const source = `${message} ${wantsToSay}`;
      const options = data.options.map((o: any, i: number) =>
        this.option(`reply-${i + 1}`, i === 0 && !STANCE_LABEL[o.stance] ? 'Best reply' : STANCE_LABEL[o.stance] || 'Another way', o.text, source, 'reply'));
      return this.remember(key, await this.withMeanings({
        mode: 'reply', basis: 'ai', meaning: data.meaning || (await directMeaning), options, notice: null, provider
      }, meaningLang, progress));
    } catch (e) {
      if (!(e instanceof AiUnavailableError)) throw e;
      const options: AssistOption[] = [];
      for (const [i, g] of GENERAL_REPLIES.entries()) {
        const text = replyLang === 'en' ? g.en : replyLang === 'hi' ? g.hi : await translateService.translate(g.en, replyLang);
        const meaning = meaningLang === 'hi' ? g.hi : meaningLang === 'en' ? g.en : await translateService.translate(g.en, meaningLang);
        if (text) options.push({ id: `general-${i + 1}`, label: 'General reply', text, meaning, warnings: [] });
      }
      return {
        mode: 'reply', basis: 'template', meaning: await directMeaning, options,
        notice: `${noAiNotice(e)} These are general replies, not based on this message.`, provider: 'none'
      };
    }
  }

  /** The user typed `draft`: give correct versions to send. Best (professional) one comes first. */
  async compose(draft: string, opts: { targetLang?: string; meaningLang?: string } = {}, progress?: Progress): Promise<AssistResponse> {
    const { targetLang = 'en', meaningLang = 'hi' } = opts;
    const key = JSON.stringify(['c', draft, targetLang, meaningLang]);
    if (this.cache.has(key)) return this.cache.get(key)!;

    const { protectedText, tokens } = dictionaryService.protectEntities(draft);
    const finish = (s: string) => dictionaryService.applyGlossary(dictionaryService.restoreEntities(s, tokens)).text;
    const alreadyTarget = detectLanguage(draft) === targetLang;
    const quick = alreadyTarget ? Promise.resolve(null) : translateService.translate(protectedText, targetLang)
      .then(t => (t && inTargetLanguage(t, targetLang) ? finish(t) : null));
    if (progress) quick.then(translation => translation && progress({ stage: 'quick', meaning: null, translation }));
    try {
      const { data, provider } = await llmService.askJson(composePrompt(targetLang, meaningLang), { draft: protectedText }, raw => {
        const versions = (['professional', 'polite', 'friendly', 'short'] as const)
          .map(tone => ({ tone, text: finish(str(raw[tone])) }))
          .filter(v => v.text && inTargetLanguage(v.text, targetLang) && !/__PROTECTED/.test(v.text));
        if (!versions.length || versions[0].tone !== 'professional') throw new Error('unusable versions');
        return { meaning: finish(str(raw.meaning)), unclear: str(raw.unclear), versions };
      });
      const labels = { professional: 'Professional (best)', polite: 'Polite', friendly: 'Friendly', short: 'Short' };
      const seen = new Set<string>();
      const options = data.versions
        .filter(v => !seen.has(v.text.toLowerCase()) && seen.add(v.text.toLowerCase()))
        .map(v => this.option(v.tone, labels[v.tone], v.text, draft, 'compose'));
      return this.remember(key, await this.withMeanings({
        mode: 'compose', basis: 'ai', meaning: data.meaning || null, options,
        notice: data.unclear ? `Please check: ${data.unclear}` : null, provider
      }, meaningLang, progress));
    } catch (e) {
      if (!(e instanceof AiUnavailableError)) throw e;
      const translated = await quick;
      if (translated) {
        return this.withMeanings({
          mode: 'compose', basis: 'translation', meaning: await translateService.translate(draft, meaningLang),
          options: [this.option('translation', 'Plain translation', translated, draft, 'compose')],
          notice: `${noAiNotice(e)} This is a plain machine translation. Read it before sending.`, provider: 'Google Translate'
        }, meaningLang);
      }
      return {
        mode: 'compose', basis: 'translation', meaning: null, options: [], provider: 'none',
        notice: alreadyTarget ? `${noAiNotice(e)} Your text was not changed.` : `${noAiNotice(e)} Translation is not reachable either. Check the internet connection.`
      };
    }
  }
}

export const assistService = new AssistService();
