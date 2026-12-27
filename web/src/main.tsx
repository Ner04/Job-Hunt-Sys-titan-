import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { Bell, Briefcase, Building2, ChartNoAxesColumn, Contact, Inbox as InboxIcon, Settings as Cog, Sparkles, Sun, UserRound } from 'lucide-react';
import '@fontsource-variable/unbounded';
import '@fontsource-variable/onest';
import './style.css';
import { day, get, post, signedOut, time, type State, type User } from './api';
import { Auth } from './Auth';
import { Applications, JobDialog, Matches } from './Jobs';
import { Badge, Logo } from './Metro';
import { Companies, Inbox, Insights, Reminders, SettingsPage, Today } from './Pages';
import { ProfilePage } from './Profile';
import { Recruiters } from './Recruiters';
import { Setup } from './Setup';
import { Dialog, ShellContext, type Shell } from './ui';

const NAV = [['today', 'Today', Sun], ['matches', 'Matches', Sparkles], ['applications', 'Applications', Briefcase], ['inbox', 'Inbox', InboxIcon], ['reminders', 'Reminders', Bell], ['insights', 'What works', ChartNoAxesColumn], ['companies', 'Companies', Building2], ['recruiters', 'Recruiters', Contact], ['profile', 'Profile', UserRound], ['settings', 'Settings', Cog]] as const;
const here = () => { const h = location.hash.slice(1); return NAV.some(n => n[0] === h) ? h : 'today'; };

function App() {
  const [user, setUser] = useState<User | null>();
  useEffect(() => {
    get<{ user: User | null }>('/auth/me').then(r => setUser(r.user), () => setUser(null));
    const out = () => setUser(null);
    signedOut.addEventListener('out', out);
    return () => signedOut.removeEventListener('out', out);
  }, []);
  if (user === undefined) return null;
  return user ? <Home key={user.id} onSignedOut={() => setUser(null)} /> : <Auth onSignedIn={u => { location.hash = 'today'; setUser(u); }} />;
}

function Home({ onSignedOut }: { onSignedOut: () => void }) {
  const [state, setState] = useState<State>();
  const [page, setPage] = useState(here);
  const [version, setVersion] = useState(0);
  const [job, setJob] = useState<number>();
  const [message, setMessage] = useState('');
  const [question, setQuestion] = useState<{ text: string; yes: string; answer: (b: boolean) => void }>();
  const [lost, setLost] = useState(false);
  const busy = useRef(false), timer = useRef<ReturnType<typeof setTimeout>>(undefined);

  const toast = useCallback((t: string) => { setMessage(t); clearTimeout(timer.current); timer.current = setTimeout(() => setMessage(''), Math.max(3500, t.length * 60)); }, []);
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
    const t = setInterval(tick, 2000), h = () => { setPage(here()); scrollTo(0, 0); };
    addEventListener('hashchange', h);
    return () => { clearInterval(t); removeEventListener('hashchange', h); };
  }, [load]);
  const ask = useCallback((text: string, yes: string) => new Promise<boolean>(answer => setQuestion({ text, yes, answer })), []);
  const go = useCallback((p: string) => { location.hash = p; }, []);
  const shell = useMemo<Shell | undefined>(() => state && { state, refresh, toast, ask, openJob: setJob, version, go }, [state, refresh, toast, ask, version, go]);
  if (!shell || !state) return null;

  const p = state.progress, count: Record<string, number> = { matches: state.status.new ?? 0, inbox: state.inbox, reminders: state.tasks };
  const answer = (b: boolean) => { question?.answer(b); setQuestion(undefined); };
  return (
    <ShellContext.Provider value={shell}>
      {state.setup || !state.profile ? <Setup /> : <div className="app">
        <nav aria-label="Main">
          <Logo />
          {NAV.filter(n => n[0] !== 'profile').map(([id, name, Icon]) => <a key={id} href={'#' + id} aria-current={page === id ? 'page' : undefined}><Icon size={18} /><span>{name}</span>{!!count[id] && <b>{count[id]}</b>}</a>)}
          <a className="me" href="#profile" aria-current={page === 'profile' ? 'page' : undefined}><Badge name={state.user.name} small /><span>{state.user.name}<small>Your profile</small></span></a>
          <div className="find">
            <button className="main" disabled={p.busy || !state.boards} onClick={() => post('/search').then(refresh, e => toast(e.message))}>{p.busy ? 'Searching' : 'Find new jobs'}</button>
            {p.busy ? <><progress max={p.total || 1} value={p.done} aria-label={p.doing} /><small>{p.done} of {p.total}</small></> : state.lastSearch && <small>Last search {day(state.lastSearch)}, {time(state.lastSearch)}</small>}
          </div>
        </nav>
        <main>
          {state.update && <p className="news"><span>Version {state.update.version} is ready. {state.update.notes}</span> <a href={state.update.url} target="_blank" rel="noopener noreferrer">Download</a></p>}
          {lost && <p className="late">jobHunt is not answering. Open the app again.</p>}
          {{ today: <Today />, matches: <Matches />, applications: <Applications />, inbox: <Inbox />, reminders: <Reminders />, insights: <Insights />, companies: <Companies />, recruiters: <Recruiters />, profile: <ProfilePage />, settings: <SettingsPage onSignedOut={onSignedOut} /> }[page]}
        </main>
      </div>}
      {job !== undefined && <JobDialog id={job} onClose={() => setJob(undefined)} />}
      {question && <Dialog title="Please confirm" onClose={() => answer(false)}><p>{question.text}</p><div className="acts top-gap"><button className="main" onClick={() => answer(true)}>{question.yes}</button><button onClick={() => answer(false)}>Cancel</button></div></Dialog>}
      <div className={'toast' + (message ? ' on' : '')} role="status" popover="manual" ref={el => { if (el) message ? (el.hidePopover(), el.showPopover()) : el.hidePopover(); }}>{message}</div>
    </ShellContext.Provider>
  );
}

createRoot(document.getElementById('root')!).render(<App />);
