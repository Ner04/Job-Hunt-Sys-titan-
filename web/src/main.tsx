import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { createRoot } from 'react-dom/client';
import '@fontsource-variable/onest';
import '@fontsource-variable/unbounded';
import { Bell, Briefcase, Building2, ChartNoAxesColumn, Contact, Gauge, Inbox as InboxIcon, Search, Send, Settings2, Sun } from 'lucide-react';
import { Auth } from './features/account/Auth';
import { Setup } from './features/account/Setup';
import { AiUsagePage } from './features/ai/AiUsage';
import { Chat } from './features/applying/Chat';
import { CheckAnswers } from './features/applying/CheckAnswers';
import { readySound, useBell } from './features/applying/bell';
import { Companies } from './features/jobs/Companies';
import { JobPage } from './features/jobs/JobPage';
import { JobsPage } from './features/jobs/JobsToFind';
import { Matches } from './features/jobs/Matches';
import { Inbox } from './features/mail/Inbox';
import { Reminders } from './features/notification/Reminders';
import { Emails } from './features/outreach/Emails';
import { ProfilePage } from './features/profile/ProfilePage';
import { SavedAnswers } from './features/profile/SavedAnswers';
import { Recruiters } from './features/recruiters/Recruiters';
import { SettingsPage } from './features/settings/SettingsPage';
import { Today } from './features/today/Today';
import { Applications } from './features/tracker/Applications';
import { Insights } from './features/tracker/WhatWorks';
import { get, post, signedOut } from './shared/api';
import { type Shell, ShellContext } from './shared/shell';
import { type Apply, type State, type User } from './shared/types';
import { Badge, Dialog, Logo } from './shared/ui';
import './styles/index.css';

const NAV = [['today', 'Today', Sun], ['matches', 'Matches', Search], ['applications', 'Applications', Briefcase], ['inbox', 'Inbox', InboxIcon], ['reminders', 'Reminders', Bell], ['insights', 'What works', ChartNoAxesColumn], ['companies', 'Companies', Building2], ['emails', 'Emails', Send], ['recruiters', 'Recruiters', Contact], ['ai', 'AI usage', Gauge], ['settings', 'Settings', Settings2]] as const;

/** Pages without a menu entry, and the entry they belong to. */
const UNDER: Record<string, string> = { check: 'today', answers: 'profile', profile: 'profile', jobs: 'settings', job: 'matches' };

const here = () => { const h = location.hash.slice(1), name = h.split('/')[0]; return NAV.some(n => n[0] === name) || UNDER[name] ? h : 'today'; };

const IDLE: Apply = { on: false, paused: false, wait: '', at: 0, total: 0, sent: 0, kept: 0, version: -1, help: '', log: [], answers: [] };

const pref = (k: string) => { try { return localStorage.getItem(k); } catch { return null; } }, keep = (k: string, v: string) => { try { localStorage.setItem(k, v); } catch { /* only a preference */ } };

function App() {
  const [user, setUser] = useState<User | null>(), [hello, setHello] = useState('');
  useEffect(() => {
    get<{ user: User | null }>('/auth/me').then(r => setUser(r.user), () => setUser(null));
    const out = () => setUser(null);
    signedOut.addEventListener('out', out);
    return () => signedOut.removeEventListener('out', out);
  }, []);
  if (user === undefined) return null;
  return user ? <Home key={user.id} hello={hello} onSignedOut={() => setUser(null)} /> : <Auth onSignedIn={(u, note = '') => { location.hash = 'today'; setHello(note); setUser(u); }} />;
}

function Home({ hello, onSignedOut }: { hello: string; onSignedOut: () => void }) {
  const [state, setState] = useState<State>(), [apply, setApply] = useState<Apply>(IDLE);
  const [page, setPage] = useState(here), [version, setVersion] = useState(0);
  const [message, setMessage] = useState(''), [question, setQuestion] = useState<{ text: string; yes: string; answer: (b: boolean) => void }>();
  const [lost, setLost] = useState(false), [chat, setChat] = useState(false), [sound, setSound] = useState(() => pref('bell') !== 'off');
  const list = useRef(''), busy = useRef(false), timer = useRef<ReturnType<typeof setTimeout>>(undefined);

  const toast = useCallback((t: string) => { setMessage(t); clearTimeout(timer.current); timer.current = setTimeout(() => setMessage(''), Math.max(3500, t.length * 60)); }, []);
  useEffect(() => { if (hello) toast(hello); }, [hello, toast]);
  /** Replaces the screen's copy only when something changed, so typing and scrolling are left alone. */
  const took = useCallback((a: Apply) => setApply(o => {
    if (o.on && !a.on || a.sent !== o.sent || a.kept !== o.kept) setVersion(v => v + 1);
    return a.version === o.version ? o : a;
  }), []);
  const load = useCallback(async () => {
    const s = await get<State>('/state'), working = s.progress.busy || s.gmail.busy;
    setState(s); setLost(false);
    if (busy.current && !working) { if (s.progress.result) toast(s.progress.result); setVersion(v => v + 1); }
    busy.current = working;
  }, [toast]);
  const refresh = useCallback(async () => { await load(); setVersion(v => v + 1); }, [load]);
  useEffect(() => {
    const tick = () => load().catch(() => setLost(true));
    tick();
    get<Apply>('/apply').then(a => { took(a); if (a.on) setChat(true); }, () => {});
    const t = setInterval(tick, 2000), h = () => { setPage(here()); scrollTo(0, 0); };
    addEventListener('hashchange', h);
    return () => { clearInterval(t); removeEventListener('hashchange', h); };
  }, [load, took]);
  const watching = apply.on || state?.applying;
  useEffect(() => { if (!watching) return; const t = setInterval(() => get<Apply>('/apply').then(took, () => {}), 700); return () => clearInterval(t); }, [watching, took]);
  const [ring, setRing] = useState(true);
  useEffect(() => { get<{ bell: boolean }>('/settings').then(s => setRing(s.bell), () => {}); }, [version]);
  useBell(apply, sound && ring);

  const ask = useCallback((text: string, yes: string) => new Promise<boolean>(answer => setQuestion({ text, yes, answer })), []);
  const go = useCallback((p: string) => { location.hash = p; }, []);
  const act = useCallback(async (step: string, body?: unknown) => {
    try { took(await post<Apply>('/apply/' + step, body)); return true; } catch (e) { toast((e as Error).message); return false; }
  }, [took, toast]);
  const start = useCallback((job?: number) => { readySound(); void act('start', { job }).then(ok => { if (ok) setChat(true); }); }, [act]);
  const showChat = useCallback(() => setChat(true), []);
  const shell = useMemo<Shell | undefined>(() => state && { state, refresh, toast, ask, version, go, apply, act, start, showChat }, [state, refresh, toast, ask, version, go, apply, act, start, showChat]);
  if (!shell || !state) return null;

  const [name, id, part] = page.split('/'), menu = name === 'job' ? part || list.current === 'applications' ? 'applications' : 'matches' : UNDER[name] ?? name, count: Record<string, number> = { matches: state.status.new ?? 0, inbox: state.inbox, reminders: state.tasks };
  if (name === 'matches' || name === 'applications') list.current = name;
  const answer = (b: boolean) => { question?.answer(b); setQuestion(undefined); };
  const view: Record<string, React.ReactNode> = { today: <Today />, matches: <Matches />, applications: <Applications />, inbox: <Inbox />, reminders: <Reminders />, insights: <Insights />, companies: <Companies />, emails: <Emails />, recruiters: <Recruiters />, ai: <AiUsagePage />, settings: <SettingsPage onSignedOut={onSignedOut} />, profile: <ProfilePage />, answers: <SavedAnswers />, check: <CheckAnswers />, jobs: <JobsPage />, job: <JobPage key={id} id={+id} part={part} /> };
  return (
    <ShellContext.Provider value={shell}>
      {state.setup || !state.profile ? <Setup /> : <div className="app">
        <nav aria-label="Main">
          <Logo />
          {NAV.map(([k, label, Icon]) => <a key={k} href={'#' + k} aria-current={menu === k ? 'page' : undefined}><Icon size={18} /><span>{label}</span>{!!count[k] && <b>{count[k]}</b>}</a>)}
          <a className="me" href="#profile" aria-current={menu === 'profile' ? 'page' : undefined}><Badge name={state.user.name} round /><span>{state.user.name}</span></a>
        </nav>
        <main>
          {state.update && <p className="news">Version {state.update.version} is ready. {state.update.notes} <a href={state.update.url} target="_blank" rel="noopener noreferrer">Download</a></p>}
          {lost && <p className="news bad">jobHunt is not answering. Open the app again.</p>}
          {view[name]}
        </main>
        {chat && name !== 'check' && <Chat onHide={() => setChat(false)} sound={sound} onSound={() => { readySound(); keep('bell', sound ? 'off' : 'on'); setSound(!sound); }} />}
      </div>}
      {question && <Dialog title="Please confirm" onClose={() => answer(false)}><p>{question.text}</p><div className="row" style={{ marginTop: 18 }}><button className="main" onClick={() => answer(true)}>{question.yes}</button><button onClick={() => answer(false)}>Cancel</button></div></Dialog>}
      <div className="toast" role="status" popover="manual" ref={el => { if (el) message ? (el.hidePopover(), el.showPopover()) : el.hidePopover(); }}>{message}</div>
    </ShellContext.Provider>
  );
}

createRoot(document.getElementById('root')!).render(<App />);
