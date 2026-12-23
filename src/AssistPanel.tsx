import { AlertTriangle, Check, Loader2, RotateCcw, X } from 'lucide-react';
import type { AssistResponse } from '../shared/types';

export type PanelState =
  | { status: 'loading'; mode: 'reply' | 'compose'; meaning?: string | null; translation?: string | null }
  | { status: 'error'; mode: 'reply' | 'compose'; message: string }
  | { status: 'ready'; mode: 'reply' | 'compose'; data: AssistResponse; checking?: boolean };

interface Props {
  state: PanelState;
  meaningName: string;
  onUse: (text: string) => void;
  onRetry: () => void;
  onClose: () => void;
}

/** Shows what a message means and the options to send. Tapping an option only fills the message box. */
export function AssistPanel({ state, meaningName, onUse, onRetry, onClose }: Props) {
  const reply = state.mode === 'reply';
  return (
    <section data-testid="assist-panel" aria-live="polite" className="border-t border-slate-200 bg-white max-h-[55vh] overflow-y-auto">
      <div className="sticky top-0 bg-white flex items-center justify-between px-4 pt-3 pb-2">
        <h2 className="text-sm font-semibold text-slate-900">{reply ? 'How to reply' : 'Ways to say it'}</h2>
        <button onClick={onClose} aria-label="Close" className="p-2 -m-2 text-slate-500 hover:text-slate-900"><X size={18} /></button>
      </div>

      <div className="px-4 pb-4 space-y-3">
        {state.status === 'loading' && (
          <>
            {state.meaning && (
              <div className="rounded-lg bg-slate-100 p-3">
                <p className="text-xs text-slate-600">Meaning in {meaningName}</p>
                <p data-testid="quick-meaning" className="text-[15px] text-slate-900 mt-0.5">{state.meaning}</p>
              </div>
            )}
            {state.translation && (
              <button data-testid="quick-translation" onClick={() => onUse(state.translation!)} className="w-full text-left rounded-xl border border-slate-300 p-3 hover:bg-emerald-50">
                <span className="block text-xs font-semibold text-slate-700">Quick translation</span>
                <span className="block text-[15px] text-slate-900 mt-1">{state.translation}</span>
              </button>
            )}
            <p className="flex items-center gap-2 text-sm text-slate-600 py-1"><Loader2 size={16} className="animate-spin" />{reply ? 'Writing replies…' : 'Writing better versions…'}</p>
          </>
        )}

        {state.status === 'error' && (
          <div role="alert" className="rounded-lg bg-red-50 text-red-900 text-sm p-3 flex items-start justify-between gap-3">
            <span>{state.message}</span>
            <button onClick={onRetry} className="shrink-0 font-semibold underline">Try again</button>
          </div>
        )}

        {state.status === 'ready' && (
          <>
            {state.data.meaning && (
              <div className="rounded-lg bg-slate-100 p-3">
                <p className="text-xs text-slate-600">{reply ? `Meaning in ${meaningName}` : `Understood as (${meaningName})`}</p>
                <p data-testid="meaning" className="text-[15px] text-slate-900 mt-0.5">{state.data.meaning}</p>
              </div>
            )}
            {state.data.notice && (
              <div data-testid="notice" className="rounded-lg bg-amber-50 text-amber-950 text-sm p-3 flex gap-2">
                <AlertTriangle size={16} className="shrink-0 mt-0.5" /><span>{state.data.notice}</span>
              </div>
            )}
            <ul className="space-y-2">
              {state.data.options.map((o, i) => (
                <li key={o.id}>
                  <button
                    data-testid={`option-${i}`}
                    onClick={() => onUse(o.text)}
                    className={`w-full text-left rounded-xl border p-3 hover:bg-emerald-50 focus-visible:outline-2 focus-visible:outline-emerald-700 ${i === 0 ? 'border-emerald-600 bg-emerald-50/60' : 'border-slate-300'}`}
                  >
                    <span className="flex items-center gap-1.5 text-xs font-semibold text-emerald-800">{i === 0 && <Check size={14} />}{o.label}</span>
                    <span data-testid="option-text" className="block text-[15px] text-slate-900 mt-1">{o.text}</span>
                    {o.meaning
                      ? <span data-testid="option-meaning" className="block text-sm text-slate-600 mt-1">{o.meaning}</span>
                      : <span className="block text-sm text-slate-500 mt-1">{state.checking ? `Checking the ${meaningName} meaning…` : `${meaningName} check not available for this one.`}</span>}
                    {o.warnings.map(w => <span key={w} data-testid="warning" className="block text-sm font-medium text-amber-800 mt-1">⚠ {w}</span>)}
                  </button>
                </li>
              ))}
            </ul>
            <div className="flex items-center justify-between text-xs text-slate-600">
              <span>Tap one to put it in the message box. {state.data.basis === 'ai' && 'AI can be wrong, so check the meaning.'}</span>
              {state.data.basis !== 'ai' && <button onClick={onRetry} className="flex items-center gap-1 font-semibold"><RotateCcw size={13} />Try again</button>}
            </div>
          </>
        )}
      </div>
    </section>
  );
}
