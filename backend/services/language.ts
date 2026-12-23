import { SupportedLanguage } from '../../shared/types';

// Words that are clearly romanised Hindi / Gujarati.
const HI = new Set(('kya kiya kyu kyun kab kaise kese kaisa kahan kidhar hai hain hoon hoga hogi hoge kal aaj parso kar karo karna karke krna kr raha rahe rahi rha rhe rhi ' +
  'bhai yaar thoda bahut bohot bht mujhe mujhko tujhe tum tumhe tumhara tumhare tumhari aap aapka aapke aapki apka apke apki tera teri tere mera meri mere uska uski unka ' +
  'naam aaunga aunga aungi aayega jaunga jaaunga jayega bhejo bhej bhejna dunga dungi milte milna theek thik accha acha achha shukriya dhanyawad nahi nhi nahin mat ' +
  'chahiye kaam baat batao bolo suno abhi baad pehle ghar paisa paise gaya gayi gaye tha thi aur lekin kyunki wala wali baje din subah shaam raat ho hu haan jaldi pahucha pahunch chutti sakte sakta sakti kuch sab ' +
  'liye hum humko hame diya dena lena liya raho ruko chalo aao jao aana jana khana ko ka ki ke se ne').split(' '));
const GU = new Set('kem cho chho che chhe tamne tame tamaru tamaro tamari mane aaje kale aavish nathi hatu hati maja majama saru su shu karu karvu joie joiye pachi haji'.split(' '));
// Words that are normal English but are also used in Hinglish; they never decide on their own.
const EN = new Set(('the a an is are was were be been am i you he she it we they me my your his her our their this that these those to of in on at for from with and or but if so not no yes ' +
  'do does did have has had will would can could should may please what when where who why how there here by as about send need want know think get').split(' '));

export type DetectedLanguage = SupportedLanguage | 'hinglish' | 'gujlish';

export function detectLanguage(text: string): DetectedLanguage {
  const t = text.trim();
  if (/[\u0A80-\u0AFF]/.test(t)) return 'gu';
  if (/[\u0900-\u097F]/.test(t)) return 'hi';
  if (/[\u0600-\u06FF]/.test(t)) return 'ar';
  if (/[\u3040-\u30FF\u4E00-\u9FAF]/.test(t)) return 'ja';
  const words = t.toLowerCase().match(/[a-z']+/g) || [];
  const hi = words.filter(w => HI.has(w)).length;
  const gu = words.filter(w => GU.has(w)).length;
  const en = words.filter(w => EN.has(w)).length;
  if (gu > 0 && gu >= hi && gu >= en) return 'gujlish';
  if (hi > 0 && hi >= en) return 'hinglish';
  return 'en';
}

/** Source code for the translation engine. */
export function engineSource(d: DetectedLanguage): string {
  if (d === 'hinglish') return 'hi';
  if (d === 'gujlish') return 'gu';
  return d === 'en' ? 'auto' : d;
}

/** Spelling clean-up for the plain translation engine only. Run it ONLY on Hinglish: it would damage English. */
export function normalizeHinglish(text: string): string {
  const map: Record<string, string> = {
    mai: 'main', me: 'mein', hu: 'hoon', hun: 'hoon', nhi: 'nahi', kl: 'kal', aj: 'aaj', krna: 'karna', kr: 'kar', krke: 'karke',
    bht: 'bahut', bohot: 'bahut', pls: 'please', plz: 'please', msg: 'message', rha: 'raha', rhe: 'rahe', rhi: 'rahi', kese: 'kaise',
    kyu: 'kyun', he: 'hai', h: 'hai', nam: 'naam', apka: 'aapka', apke: 'aapke', apki: 'aapki', aunga: 'aaunga'
  };
  return text
    .replace(/^me\b/i, 'main')
    .replace(/\bkiya (h|he|hai|kar|kr|hua|chal)\b/gi, 'kya $1')
    .replace(/[A-Za-z]+/g, w => map[w.toLowerCase()] || w);
}
