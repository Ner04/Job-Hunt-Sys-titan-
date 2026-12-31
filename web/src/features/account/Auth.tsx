import { type FormEvent, useEffect, useRef, useState } from 'react';
import { ArrowLeft, Eye, EyeOff } from 'lucide-react';
import { ApiError, get, post } from '../../shared/api';
import { type User } from '../../shared/types';
import { Field, Logo, values } from '../../shared/ui';
import { Ride } from './Ride';
import google_ from './google.png';

type Step = 'login' | 'register' | 'verify' | 'forgot' | 'reset';

type Reply = { user?: User; ticket?: string; resendIn?: number; onScreen?: boolean };

const COPY: Record<Step, [string, string]> = {
  login: ['Welcome back', 'Sign in to see what is due and who replied.'],
  register: ['Create your account', 'Your resume, applications and Gmail findings stay on this computer.'],
  verify: ['Check your email', ''],
  forgot: ['Reset your password', 'We will email you a six-digit code.'],
  reset: ['Choose a new password', ''],
};

function Password({ fresh }: { fresh?: boolean }) {
  const [show, setShow] = useState(false);
  return (
    <Field label={fresh ? 'New password' : 'Password'} hint={fresh ? 'At least 10 characters. A few random words work well.' : undefined}>
      <span className="with-button">
        <input name="password" type={show ? 'text' : 'password'} required minLength={fresh ? 10 : undefined} maxLength={200} autoComplete={fresh ? 'new-password' : 'current-password'} />
        <button type="button" className="icon" aria-label={show ? 'Hide password' : 'Show password'} onClick={() => setShow(!show)}>{show ? <EyeOff size={18} /> : <Eye size={18} />}</button>
      </span>
    </Field>
  );
}

/** One real input under six boxes, so pasting and phone or email autofill keep working. */
function Code({ onFull }: { onFull?: (form: HTMLFormElement) => void }) {
  const [v, setV] = useState('');
  return (
    <Field label="Six-digit code">
      <span className="code">
        <input name="code" value={v} required pattern="[0-9]{6}" title="Six digits" inputMode="numeric" autoComplete="one-time-code" autoFocus
          onChange={e => { const n = e.target.value.replace(/\D/g, '').slice(0, 6), form = e.target.form!; setV(n); if (n.length === 6 && v.length < 6 && onFull) setTimeout(() => onFull(form)); }} />
        {[0, 1, 2, 3, 4, 5].map(i => <i key={i} aria-hidden className={i === Math.min(v.length, 5) ? 'on' : ''}>{v[i] ?? ''}</i>)}
      </span>
    </Field>
  );
}

export function Auth({ onSignedIn }: { onSignedIn: (u: User, note?: string) => void }) {
  const [step, setStep] = useState<Step>('login');
  const [email, setEmail] = useState('');
  const [ticket, setTicket] = useState('');
  const [onScreen, setOnScreen] = useState(false);
  const [wait, setWait] = useState(0);
  const [error, setError] = useState('');
  const [note, setNote] = useState('');
  const [busy, setBusy] = useState(false);

  const [server, setServer] = useState(''), [google, setGoogle] = useState(false), [asking, setAsking] = useState(false);
  const attempt = useRef('');
  useEffect(() => { get<{ server: string; google: boolean }>('/auth/info').then(r => { setServer(r.server); setGoogle(r.google); }, () => {}); return () => { attempt.current = ''; }; }, []);
  useEffect(() => { if (wait > 0) { const t = setTimeout(() => setWait(wait - 1), 1000); return () => clearTimeout(t); } }, [wait]);
  const stopAsking = () => { attempt.current = ''; setAsking(false); };
  const move = (s: Step) => { stopAsking(); setStep(s); setError(''); setNote(''); };

  async function send(path: string, body: object, next?: Step) {
    setBusy(true); setError(''); setNote('');
    try {
      const r = await post<Reply>('/auth/' + path, body);
      if (r.resendIn) setWait(r.resendIn);
      if (r.ticket) { setTicket(r.ticket); setOnScreen(!!r.onScreen); }
      if (r.user) onSignedIn(r.user, step === 'reset' ? 'Password changed. Other devices were signed out.' : undefined);
      else if (next) move(next);
      else setNote('A new code is on its way.');
    } catch (e) {
      if (e instanceof ApiError && e.code === 'start_again') move(step === 'verify' ? 'register' : 'forgot');
      setError((e as Error).message);
    } finally { setBusy(false); }
  }
  /** Google opens in its own tab. This page keeps asking the app until that sign-in ends. */
  async function withGoogle() {
    const tab = window.open('', '_blank');
    setError(''); setNote('');
    try {
      const s = await post<{ url: string; attempt: string }>('/auth/google');
      if (!tab) throw new Error('Your browser blocked the Google window. Allow pop-ups for this page and try again.');
      tab.opener = null; tab.location.href = s.url;
      attempt.current = s.attempt; setAsking(true);
      for (const end = Date.now() + 600_000; attempt.current === s.attempt;) {
        await new Promise(r => setTimeout(r, 1200));
        if (attempt.current !== s.attempt) return;
        if (Date.now() > end) throw new Error('Google sign-in took too long. Try again.');
        const r = await post<Reply>('/auth/google/wait', { attempt: s.attempt });
        if (r.user) { attempt.current = ''; onSignedIn(r.user); return; }
      }
    } catch (e) { if (!attempt.current) tab?.close(); stopAsking(); setError((e as Error).message); }
  }
  function submit(e: FormEvent<HTMLFormElement>) {
    const v = values(e);
    stopAsking();
    if (v.email) setEmail(v.email);
    if (step === 'login') send('login', v);
    if (step === 'register') send('register', v, 'verify');
    if (step === 'forgot') send('forgot', v, 'reset');
    if (step === 'verify' || step === 'reset') send(step, { ...v, ticket });
  }

  const coded = step === 'verify' || step === 'reset', [title, sub] = COPY[step];
  return (
    <div className="auth">
      <aside>
        <Logo />
        <Ride />
      </aside>
      <main>
        <form key={step} onSubmit={submit}>
          {step !== 'login' && <button type="button" className="back" onClick={() => move(step === 'verify' ? 'register' : step === 'reset' ? 'forgot' : 'login')}><ArrowLeft size={16} /> Back</button>}
          <h1>{title}</h1>
          <p className="soft">{coded && onScreen ? <>Email is not set up yet, so the code is in the Terminal window that runs jobHunt.{step === 'reset' && ' If there is no code there, this email has no account.'}</> : coded ? step === 'reset' ? <>If <b>{email}</b> has an account, a code is on its way. Check spam too. It works for 10 minutes.</> : <>If <b>{email}</b> can be used, a code is on its way. Check spam too. It works for 10 minutes.</> : sub}</p>
          {google && (step === 'login' || step === 'register') && <>
            <button type="button" className="wide google" disabled={busy} onClick={asking ? stopAsking : withGoogle}>{!asking && <img src={google_} alt="" />}{asking ? 'Cancel Google sign-in' : 'Continue with Google'}</button>
            {asking && <p className="soft center" role="status">Finish signing in on the Google tab. This page will carry on by itself.</p>}
            <p className="or">or use your email</p></>}
          {step === 'register' && <Field label="Name"><input name="name" required maxLength={80} autoComplete="name" autoFocus /></Field>}
          {!coded && <Field label="Email"><input name="email" type="email" required defaultValue={email} autoComplete="email" autoFocus={step !== 'register'} /></Field>}
          {coded && <Code onFull={step === 'verify' ? f => f.requestSubmit() : undefined} />}
          {(step === 'login' || step === 'register' || step === 'reset') && <Password fresh={step !== 'login'} />}
          {step === 'login' && <button type="button" className="link right" onClick={() => move('forgot')}>Forgot password?</button>}
          <div role="alert" className="error">{error}</div>
          <button className="main wide" disabled={busy}>{busy ? 'One moment' : { login: 'Sign in', register: 'Create account', verify: 'Confirm email', forgot: 'Email me a code', reset: 'Save and sign in' }[step]}</button>
          {coded && <p className="soft center" role="status">{note && <>{note} </>}<button type="button" className="link" disabled={wait > 0 || busy} onClick={() => send('resend', { ticket })}>{wait > 0 ? `Send again in ${wait}s` : 'Send another code'}</button></p>}
          {step === 'login' && <p className="soft center">New here? <button type="button" className="link" onClick={() => move('register')}>Create an account</button></p>}
          {(step === 'register' || (step === 'login' && google)) && <p className="soft center small">By {step === 'register' ? 'creating an account' : 'continuing with Google'} you agree to the <a href={server + '/terms'} target="_blank" rel="noopener noreferrer">terms</a> and <a href={server + '/privacy'} target="_blank" rel="noopener noreferrer">privacy policy</a>.</p>}
          {step === 'register' && <p className="soft center">Already have an account? <button type="button" className="link" onClick={() => move('login')}>Sign in</button></p>}
        </form>
      </main>
    </div>
  );
}
