import { createContext, useCallback, useContext, useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react';
import { X } from 'lucide-react';
import { ApiError, get, type State } from './api';

export type Shell = { state: State; refresh: () => Promise<void>; toast: (t: string) => void; ask: (text: string, yes: string) => Promise<boolean>; openJob: (id: number) => void; version: number; go: (p: string) => void };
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

export function Dialog({ title, onClose, children, side }: { title: string; onClose: () => void; children: ReactNode; side?: boolean }) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => { const d = ref.current!; if (!d.open) d.showModal(); return () => d.close(); }, []);
  return (
    <dialog ref={ref} className={side ? 'sheet' : ''} aria-label={title} onCancel={e => { e.preventDefault(); onClose(); }} onMouseDown={e => { if (e.target === ref.current) onClose(); }}>
      <div className="dialog-in">
        <div className="dialog-top"><h2>{title}</h2><button className="icon" aria-label="Close" onClick={onClose}><X size={18} /></button></div>
        {children}
      </div>
    </dialog>
  );
}

export function Field({ label, hint, children }: { label: string; hint?: string; children: ReactNode }) {
  return <label className="field"><span>{label}</span>{hint && <small>{hint}</small>}{children}</label>;
}
export function Empty({ title, children, action }: { title: string; children: ReactNode; action?: ReactNode }) {
  return <div className="empty"><h2>{title}</h2><p>{children}</p>{action}</div>;
}
export function Page({ title, sub, actions, children }: { title: string; sub?: ReactNode; actions?: ReactNode; children: ReactNode }) {
  return <><div className="page-top"><div><h1>{title}</h1>{sub && <p>{sub}</p>}</div>{actions && <div className="acts">{actions}</div>}</div>{children}</>;
}
export const values = (e: FormEvent<HTMLFormElement>) => { e.preventDefault(); return Object.fromEntries(new FormData(e.currentTarget)) as Record<string, string>; };
