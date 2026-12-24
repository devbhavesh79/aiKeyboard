import { FormEvent, useEffect, useRef, useState } from 'react';
import { MessageSquarePlus, Send, Sparkles, Undo2, X } from 'lucide-react';
import type { UserDictionaryEntry } from '../shared/types';
import { api, ApiError, Lang, OnStage, setAccessCode } from './api';
import { AssistPanel, PanelState } from './AssistPanel';

interface Message { id: number; from: 'them' | 'me'; text: string }

const LANGUAGES: Array<[string, string]> = [
  ['en', 'English'], ['hi', 'Hindi'], ['gu', 'Gujarati'], ['mr', 'Marathi'], ['es', 'Spanish'], ['fr', 'French'], ['de', 'German']
];
const langName = (code: string) => LANGUAGES.find(l => l[0] === code)?.[1] || code;

const EXAMPLES: Message[] = [
  { id: 1, from: 'them', text: 'Hi, could you share the updated quotation by 4 PM today?' },
  { id: 2, from: 'them', text: 'Your invoice of 4500 rupees is overdue. When will you pay?' }
];

function loadLang(): Lang {
  try {
    const saved = JSON.parse(localStorage.getItem('ai-keyboard-lang') || 'null');
    if (saved?.replyLang && saved?.meaningLang) return saved;
  } catch { /* storage not available: use defaults */ }
  return { replyLang: 'en', meaningLang: 'hi' };
}

export default function App() {
  const [messages, setMessages] = useState<Message[]>(EXAMPLES);
  const [selected, setSelected] = useState<Message | null>(null);
  const [draft, setDraft] = useState('');
  const [previous, setPrevious] = useState<string | null>(null);
  const [wants, setWants] = useState('');
  const [incoming, setIncoming] = useState('');
  const [panel, setPanel] = useState<PanelState | null>(null);
  const [lang, setLang] = useState<Lang>(loadLang);
  const [aiReady, setAiReady] = useState<boolean | null>(null);
  const [words, setWords] = useState<UserDictionaryEntry[]>([]);
  const [newWord, setNewWord] = useState('');
  const [wordError, setWordError] = useState('');

  const [locked, setLocked] = useState(false);
  const [code, setCode] = useState('');
  const [codeError, setCodeError] = useState('');

  const nextId = useRef(100);
  const request = useRef<AbortController | null>(null);
  const retry = useRef<() => void>(() => {});
  const box = useRef<HTMLTextAreaElement>(null);
  const thread = useRef<HTMLDivElement>(null);

  async function connect() {
    try {
      setAiReady(await api.aiReady());
      setLocked(false);
      setCodeError('');
      setWords(await api.words());
    } catch (e) {
      if (e instanceof ApiError && e.needsCode) { setLocked(true); return e.message; }
    }
    return '';
  }
  useEffect(() => { connect(); }, []);

  async function unlock(e: FormEvent) {
    e.preventDefault();
    setAccessCode(code);
    setCodeError(await connect());
  }
  useEffect(() => {
    try { localStorage.setItem('ai-keyboard-lang', JSON.stringify(lang)); } catch { /* not important */ }
  }, [lang]);
  useEffect(() => { thread.current?.scrollTo({ top: thread.current.scrollHeight }); }, [messages]);

  /** Only the newest request may update the screen; older answers are cancelled. */
  async function ask(mode: 'reply' | 'compose', work: (signal: AbortSignal, onStage: OnStage) => ReturnType<typeof api.reply>) {
    request.current?.abort();
    const ctrl = new AbortController();
    request.current = ctrl;
    retry.current = () => ask(mode, work);
    setPanel({ status: 'loading', mode });
    try {
      const data = await work(ctrl.signal, s => {
        if (ctrl.signal.aborted) return;
        if (s.stage === 'quick') setPanel(p => (p?.status === 'loading' ? { ...p, meaning: s.meaning, translation: s.translation } : p));
        if (s.stage === 'options') setPanel({ status: 'ready', mode, data: s.data, checking: true });
      });
      if (!ctrl.signal.aborted) setPanel({ status: 'ready', mode, data });
    } catch (e) {
      if (e instanceof ApiError && e.needsCode) setLocked(true);
      if (!ctrl.signal.aborted) setPanel({ status: 'error', mode, message: (e as Error).message });
    }
  }

  function closePanel() {
    request.current?.abort();
    setPanel(null);
    setSelected(null);
    setWants('');
  }

  function selectMessage(m: Message, l = lang, wantsToSay = '') {
    setSelected(m);
    if (!wantsToSay) setWants('');
    ask('reply', (signal, onStage) => api.reply(m.text, wantsToSay, l, signal, onStage));
  }

  function improve(l = lang) {
    if (!draft.trim()) { box.current?.focus(); return; }
    setSelected(null);
    ask('compose', (signal, onStage) => api.compose(draft.trim(), l, signal, onStage));
  }

  function changeLang(next: Lang) {
    setLang(next);
    if (panel?.mode === 'reply' && selected) selectMessage(selected, next, wants.trim());
    else if (panel?.mode === 'compose') improve(next);
  }

  function useText(text: string) {
    setPrevious(draft);
    setDraft(text);
    closePanel();
    box.current?.focus();
  }

  function send() {
    if (!draft.trim()) return;
    setMessages(m => [...m, { id: nextId.current++, from: 'me', text: draft.trim() }]);
    setDraft('');
    setPrevious(null);
    closePanel();
  }

  function addIncoming(e: FormEvent) {
    e.preventDefault();
    if (!incoming.trim()) return;
    const m: Message = { id: nextId.current++, from: 'them', text: incoming.trim() };
    setMessages(all => [...all, m]);
    setIncoming('');
    selectMessage(m);
  }

  async function addWord(e: FormEvent) {
    e.preventDefault();
    if (!newWord.trim()) return;
    try {
      const w = await api.addWord(newWord.trim());
      setWords(all => [w, ...all]);
      setNewWord('');
      setWordError('');
    } catch (err) { setWordError((err as Error).message); }
  }

  async function removeWord(id: string) {
    try { await api.removeWord(id); setWords(all => all.filter(w => w.id !== id)); setWordError(''); }
    catch (err) { setWordError((err as Error).message); }
  }

  const select = 'rounded-lg border border-slate-400 bg-white px-2 py-1.5 text-sm';
  return (
    <div className="min-h-dvh bg-slate-200 text-slate-900 flex flex-col lg:grid lg:grid-cols-[22rem_minmax(0,34rem)] lg:justify-center lg:gap-8 lg:p-6">
      <aside className="order-2 lg:order-1 p-4 lg:p-0 space-y-5">
        <header>
          <h1 className="text-xl font-bold">AI KeyBoard</h1>
          <p className="text-sm text-slate-700 mt-1">Tap a message you received to see its meaning and replies. Or type in Hinglish and press Improve.</p>
        </header>

        {locked && (
          <form onSubmit={unlock} className="rounded-lg bg-amber-100 text-amber-950 p-3 space-y-2">
            <label htmlFor="code" className="text-sm font-semibold">Access code of this server</label>
            <div className="flex gap-2">
              <input id="code" data-testid="access-code" type="password" autoComplete="current-password" value={code} onChange={e => setCode(e.target.value)}
                className="min-w-0 flex-1 rounded-lg border border-slate-400 bg-white px-2 py-1.5 text-base" />
              <button data-testid="unlock" className="rounded-lg bg-slate-800 text-white text-sm font-semibold px-3">Unlock</button>
            </div>
            {codeError && <p role="alert" className="text-sm">{codeError}</p>}
          </form>
        )}

        {aiReady === false && (
          <p data-testid="no-key" className="rounded-lg bg-amber-100 text-amber-950 text-sm p-3">
            No AI key is set. Plain translation works, but smart replies and tone choices need a key in the <b>.env</b> file.
          </p>
        )}

        <div className="space-y-2">
          <label className="flex items-center justify-between gap-3 text-sm">Send messages in
            <select data-testid="reply-lang" className={select} value={lang.replyLang} onChange={e => changeLang({ ...lang, replyLang: e.target.value })}>
              {LANGUAGES.map(([c, n]) => <option key={c} value={c}>{n}</option>)}
            </select></label>
          <label className="flex items-center justify-between gap-3 text-sm">Explain to me in
            <select data-testid="meaning-lang" className={select} value={lang.meaningLang} onChange={e => changeLang({ ...lang, meaningLang: e.target.value })}>
              {LANGUAGES.map(([c, n]) => <option key={c} value={c}>{n}</option>)}
            </select></label>
        </div>

        <form onSubmit={addIncoming} className="space-y-2">
          <label htmlFor="incoming" className="text-sm font-semibold">Try a message someone sent you</label>
          <textarea id="incoming" data-testid="incoming" rows={2} maxLength={2000} value={incoming} onChange={e => setIncoming(e.target.value)}
            placeholder="Paste it here" className="w-full rounded-lg border border-slate-400 bg-white p-2 text-base" />
          <button data-testid="add-incoming" className="flex items-center gap-2 rounded-lg bg-slate-800 text-white text-sm font-semibold px-3 py-2"><MessageSquarePlus size={16} />Add to chat</button>
        </form>

        <form onSubmit={addWord} className="space-y-2">
          <label htmlFor="word" className="text-sm font-semibold">Names to never translate</label>
          <div className="flex gap-2">
            <input id="word" data-testid="word" maxLength={60} value={newWord} onChange={e => setNewWord(e.target.value)} placeholder="e.g. Bhavesh"
              className="min-w-0 flex-1 rounded-lg border border-slate-400 bg-white px-2 py-1.5 text-base" />
            <button data-testid="add-word" className="rounded-lg border border-slate-500 bg-white text-sm font-semibold px-3">Add</button>
          </div>
          {wordError && <p role="alert" className="text-sm text-red-800">{wordError}</p>}
          <ul className="flex flex-wrap gap-2">{words.map(w => (
            <li key={w.id} className="flex items-center gap-1 rounded-lg bg-white pl-2 text-sm">{w.term}
              <button type="button" aria-label={`Remove ${w.term}`} onClick={() => removeWord(w.id)} className="p-1.5"><X size={13} /></button></li>
          ))}</ul>
        </form>
      </aside>

      <main className="order-1 lg:order-2 flex flex-col shrink-0 bg-[#efe9e1] h-dvh lg:h-[calc(100dvh-3rem)] lg:rounded-2xl overflow-hidden shadow-lg">
        <div className="bg-emerald-800 text-white px-4 py-3 font-semibold">Practice chat</div>

        <div ref={thread} className="flex-1 min-h-24 overflow-y-auto p-4 space-y-2">
          {messages.map(m => m.from === 'them' ? (
            <button key={m.id} data-testid="incoming-message" aria-pressed={selected?.id === m.id} onClick={() => selectMessage(m)}
              className={`block max-w-[85%] text-left rounded-xl rounded-tl-sm bg-white px-3 py-2 text-[15px] shadow-sm break-words ${selected?.id === m.id ? 'ring-2 ring-emerald-700' : ''}`}>{m.text}</button>
          ) : (
            <p key={m.id} data-testid="sent-message" className="ml-auto w-fit max-w-[85%] rounded-xl rounded-tr-sm bg-emerald-200 px-3 py-2 text-[15px] shadow-sm break-words">{m.text}</p>
          ))}
        </div>

        {panel && <AssistPanel state={panel} meaningName={langName(lang.meaningLang)} onUse={useText} onRetry={() => retry.current()} onClose={closePanel} />}

        {panel?.mode === 'reply' && selected && (
          <form className="bg-white px-4 pb-3 flex gap-2" onSubmit={e => { e.preventDefault(); if (wants.trim()) selectMessage(selected, lang, wants.trim()); }}>
            <input data-testid="wants" aria-label="What do you want to say?" maxLength={500} value={wants} onChange={e => setWants(e.target.value)}
              placeholder="What do you want to say? e.g. kal bhej dunga" className="min-w-0 flex-1 rounded-lg border border-slate-400 px-3 py-2 text-base" />
            <button data-testid="wants-go" className="rounded-lg border border-emerald-800 text-emerald-900 px-3 text-sm font-semibold">Write it</button>
          </form>
        )}

        <div className="bg-slate-100 p-3 space-y-2">
          <textarea ref={box} data-testid="draft" aria-label="Message" rows={2} maxLength={2000} value={draft} onChange={e => setDraft(e.target.value)}
            onKeyDown={e => { if (e.key === 'Enter' && (e.ctrlKey || e.metaKey)) { e.preventDefault(); improve(); } }}
            placeholder="Type a message, Hinglish is fine" className="w-full resize-none rounded-xl border border-slate-300 bg-white p-3 text-base" />
          <div className="flex items-center gap-2">
            <button data-testid="improve" onClick={() => improve()} className="flex items-center gap-2 rounded-lg bg-emerald-800 text-white px-4 py-2.5 text-sm font-semibold"><Sparkles size={16} />Improve</button>
            {previous !== null && <button data-testid="undo" onClick={() => { setDraft(previous); setPrevious(null); }} className="flex items-center gap-1.5 px-3 py-2.5 text-sm font-semibold"><Undo2 size={16} />Undo</button>}
            <button data-testid="send" onClick={send} aria-label="Send" disabled={!draft.trim()} className="ml-auto rounded-full bg-emerald-800 text-white p-3 disabled:opacity-40"><Send size={18} /></button>
          </div>
        </div>
      </main>
    </div>
  );
}
