import { detectLanguage, engineSource, normalizeHinglish } from './language';

/**
 * Plain machine translation through Google Translate's public web endpoint (no key).
 * Returns null when it is unreachable. It never guesses.
 */
export class TranslateService {
  async translate(text: string, target: string): Promise<string | null> {
    const detected = detectLanguage(text);
    const src = engineSource(detected);
    const tl = target === 'hinglish' ? 'hi' : target;
    if (detected === tl) return text;
    const q = detected === 'hinglish' ? normalizeHinglish(text) : text;
    const base = process.env.TRANSLATE_URL || 'https://translate.googleapis.com/translate_a/single';
    try {
      const res = await fetch(`${base}?client=gtx&sl=${src}&tl=${encodeURIComponent(tl)}&dt=t&q=${encodeURIComponent(q)}`, {
        signal: AbortSignal.timeout(7000)
      });
      if (!res.ok) { console.warn(`[Translate] HTTP ${res.status}`); return null; }
      const data: any = await res.json();
      const out = Array.isArray(data?.[0]) ? data[0].map((p: any) => p?.[0] || '').join('').trim() : '';
      if (!out) return null;
      // A Hinglish sentence that comes back unchanged was not translated.
      if (detected !== 'en' && out.toLowerCase() === q.toLowerCase()) return null;
      return out;
    } catch (e: any) {
      console.warn(`[Translate] ${e?.name || 'failed'}`);
      return null;
    }
  }

  /** Several short texts in ONE request: faster, and many requests at the same moment get refused. */
  async translateAll(texts: string[], target: string): Promise<(string | null)[]> {
    const lines = texts.map(t => t.replace(/\s*\n\s*/g, ' ').trim());
    const joined = await this.translate(lines.join('\n'), target);
    const out = joined?.split('\n').map(l => l.trim()).filter(Boolean);
    // If the lines do not match up one to one, a meaning could land under the wrong text. Then use none.
    return out && out.length === lines.length ? out : texts.map(() => null);
  }
}

export const translateService = new TranslateService();
