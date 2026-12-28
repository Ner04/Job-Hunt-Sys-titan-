import { createContext, useCallback, useContext, useEffect, useState } from 'react';
import { ApiError, get } from './api';
import { type Apply, type State } from './types';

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
