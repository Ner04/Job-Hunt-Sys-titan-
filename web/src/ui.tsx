import { createContext, useCallback, useContext, useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react';
import { ArrowLeft, Check, X } from 'lucide-react';
import { ApiError, get, type Apply, type Job, type State } from './api';

export type Shell = {
  state: State; refresh: () => Promise<void>; toast: (t: string) => void; ask: (text: string, yes: string) => Promise<boolean>; version: number; go: (page: string) => void;
  apply: Apply; act: (step: string, body?: unknown) => Promise<boolean>; start: (job?: number) => void; showChat: () => void;
};
export const ShellContext = createContext<Shell>(null!);
export const useShell = () => useContext(ShellContext);

/** Loads data for a page, and again whenever something changed anywhere. */
export function useData<T>(path: string) {
  const { version, toast } = useShell();
  const [data, setData] = useState<T>();
  const [again, setAgain] = useState(0);
  useEffect(() => {
    let live = true;
    get<T>(path).then(d => { if (live) setData(d); }, e => { if (live) toast(e.message); });
    return () => { live = false; };
  }, [path, version, again, toast]);
  return [data, () => setAgain(n => n + 1)] as const;
}

/** Runs an action once at a time and shows any error to the person. */
export function useAction() {
  const { toast, refresh } = useShell();
  const [busy, setBusy] = useState(false);
  const run = useCallback(async (f: () => Promise<unknown>, done?: string) => {
    setBusy(true);
    try { const r = await f(); await refresh(); if (done && r !== null) toast(done); return true; }
    catch (e) { toast((e as Error).message); return false; }
    finally { setBusy(false); }
  }, [toast, refresh]);
  return [run, busy] as const;
}

/** The app refuses a second application to the same company and title unless the person insists. */
export function useDuplicateCheck() {
  const { ask } = useShell();
  return async <T,>(send: (force: boolean) => Promise<T>): Promise<T | null> => {
    try { return await send(false); }
    catch (e) {
      if (!(e instanceof ApiError) || e.status !== 409) throw e;
      return await ask(e.message + ' Is this a different opening?', 'Yes, record it') ? send(true) : null;
    }
  };
}

export function Dialog({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => { const d = ref.current!; if (!d.open) d.showModal(); return () => d.close(); }, []);
  return (
    <dialog ref={ref} aria-label={title} onCancel={e => { e.preventDefault(); onClose(); }}>
      <div className="dialog-top"><h2>{title}</h2><button className="icon" aria-label="Close" onClick={onClose}><X size={18} /></button></div>
      {children}
    </dialog>
  );
}

export function Field({ label, hint, children }: { label: string; hint?: string; children: ReactNode }) {
  return <label className="field"><span>{label}</span>{hint && <small>{hint}</small>}{children}</label>;
}
export function Page({ title, sub, back, actions, children }: { title: string; sub?: ReactNode; back?: [string, string]; actions?: ReactNode; children?: ReactNode }) {
  const { go } = useShell();
  return <><div className="page-top"><div>{back && <button className="back" onClick={() => go(back[1])}><ArrowLeft size={16} />{back[0]}</button>}<h1>{title}</h1>{sub && <div className="sub">{sub}</div>}</div>{actions && <div className="row">{actions}</div>}</div>{children}</>;
}
export function Card({ title, side, children, warm }: { title?: string; side?: ReactNode; children?: ReactNode; warm?: boolean }) {
  return <section className={'card' + (warm ? ' warm' : '')}>{title && <div className="card-top"><h2>{title}</h2>{side}</div>}{children}</section>;
}
export const Empty = ({ title, children, action }: { title: string; children: ReactNode; action?: ReactNode }) => <Card title={title}><p className="soft">{children}</p>{action && <div style={{ marginTop: 16 }}>{action}</div>}</Card>;
export const Row = ({ mark, title, sub, open, children }: { mark?: ReactNode; title: string; sub?: ReactNode; open?: () => void; children?: ReactNode }) =>
  <>{mark}<div className="grow">{open ? <button className="link title" onClick={open}>{title}</button> : <b>{title}</b>}{sub && <div className="soft">{sub}</div>}{children}</div></>;
export function Tabs({ names, at, onPick, label }: { names: string[]; at: number; onPick: (i: number) => void; label: string }) {
  return <div className="tabs" role="group" aria-label={label}>{names.map((n, i) => <button key={i} aria-pressed={at === i} onClick={() => onPick(i)}>{n}</button>)}</div>;
}
export const Choice = ({ legend, hint, all, on, onPick, one }: { legend: string; hint?: string; all: string[]; on: string[]; onPick: (next: string[]) => void; one?: boolean }) => (
  <fieldset><legend>{legend}</legend>{hint && <p className="soft">{hint}</p>}<div className="choices">{all.map(x => <label key={x}><input type={one ? 'radio' : 'checkbox'} name={legend} checked={on.includes(x)} onChange={() => onPick(one ? [x] : on.includes(x) ? on.filter(y => y !== x) : [...on, x])} /><span>{x}</span></label>)}</div></fieldset>);
export const CheckBox = ({ label, hint, on, onFlip, fixed }: { label: string; hint?: string; on: boolean; onFlip?: (on: boolean) => void; fixed?: boolean }) =>
  <label className="check"><input type="checkbox" checked={on} disabled={fixed} onChange={e => onFlip?.(e.target.checked)} /><span>{label}{hint && <small>{hint}</small>}</span></label>;
export const Tick = ({ on, label, onFlip }: { on: boolean; label: string; onFlip: () => void }) => <button className={'tick' + (on ? ' on' : '')} aria-pressed={on} aria-label={label} onClick={onFlip}>{on && <Check size={14} />}</button>;
export function SearchBox({ label, value, onChange }: { label: string; value: string; onChange: (v: string) => void }) {
  return <label className="search"><input type="search" aria-label={label} placeholder={label} value={value} onChange={e => onChange(e.target.value)} /></label>;
}
/** Adds things one at a time, with Enter or the button, and takes them off again. */
export function Chips({ label, hint, list, onChange, placeholder }: { label: string; hint?: string; list: string[]; onChange: (l: string[]) => void; placeholder?: string }) {
  const [text, setText] = useState('');
  const add = () => {
    const next = [...list];
    for (const x of text.split(',').map(t => t.trim())) if (x && !next.some(y => y.toLowerCase() === x.toLowerCase())) next.push(x);
    onChange(next); setText('');
  };
  return <div className="stack tight">{!!list.length && <div className="row near">{list.map(x => <span className="chip" key={x}>{x}<button type="button" aria-label={'Remove ' + x} onClick={() => onChange(list.filter(y => y !== x))}><X size={14} /></button></span>)}</div>}
    <Field label={label} hint={hint}><span className="row near" style={{ flexWrap: 'nowrap' }}><input value={text} placeholder={placeholder} onChange={e => setText(e.target.value)} onKeyDown={e => { if (e.key === 'Enter') { e.preventDefault(); add(); } }} /><button type="button" disabled={!text.trim()} onClick={add}>Add</button></span></Field></div>;
}

const FIT = { good: 'Good fit', stretch: 'Stretch', long: 'Long shot', unknown: 'Years not stated' };
export const Fit = ({ job }: { job: Job }) => <span className={'chip' + (job.fit === 'good' ? '' : ' plain')}>{FIT[job.fit]}</span>;
export function Badge({ name, round }: { name: string; round?: boolean }) {
  const clean = name.replace(/\(.*?\)/g, '').trim() || '?', words = clean.split(/[\s.-]+/).filter(Boolean);
  return <span aria-hidden className={'badge' + (round ? ' round' : '')}>{(words.length > 1 ? words[0][0] + words[1][0] : clean.slice(0, 2)).toUpperCase()}</span>;
}
/** A "j" drawn as a line on the map, with a station for its dot. */
export function Logo() {
  return (
    <div className="brand" role="img" aria-label="jobHunt by sys titan">
      <svg viewBox="0 0 64 64" aria-hidden><rect width="64" height="64" rx="17" fill="#d6b478" /><path d="M41 30.5V40Q41 50.5 30.5 50.5H22" fill="none" stroke="#1c2638" strokeWidth="9.5" strokeLinecap="round" /><circle cx="41" cy="14" r="5.2" fill="#d6b478" stroke="#1c2638" strokeWidth="4.4" /></svg>
      <span aria-hidden><strong>jobHunt</strong><small>by sys titan</small></span>
    </div>
  );
}
export const values = (e: FormEvent<HTMLFormElement>) => { e.preventDefault(); return Object.fromEntries(new FormData(e.currentTarget)) as Record<string, string>; };
