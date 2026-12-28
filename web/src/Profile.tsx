import { useEffect, useRef, useState } from 'react';
import { FileText, Plus, Trash2, Upload } from 'lucide-react';
import { api, day, get, plural, readResume, safeUrl, type Parsed, type Profile, type Settings, type Study, type Work } from './api';
import { Badge, Card, CheckBox, Chips, Field, Page, useAction, useData, useShell } from './ui';

export const EMPTY: Profile = { name: '', email: '', phone: '', city: '', linkedin: '', github: '', portfolio: '', skills: [], work: [], education: [], resume: '' };
const JOB: Work = { company: '', title: '', from: '', to: '', now: false, about: '' };
type Change = (p: Partial<Profile>) => void;
export const saveProfile = (p: Profile) => api('PUT', '/profile', p);

/** Takes what the resume says, and keeps what the person had typed wherever the resume says nothing. */
export function merge(old: Profile, r: Parsed, file: string): Profile {
  const n = r.profile, links = { linkedin: n.linkedin || old.linkedin, github: n.github || old.github, portfolio: n.portfolio || old.portfolio };
  return { name: n.name || old.name, email: n.email || old.email, phone: n.phone || old.phone, city: n.city || old.city, ...links, skills: n.skills.length ? n.skills : old.skills, work: n.work.length ? n.work : old.work, education: n.education.length ? n.education : old.education, resume: file };
}

export function ResumeBox({ file, onRead, small }: { file: string; onRead: (r: Parsed, name: string) => void; small?: boolean }) {
  const [over, setOver] = useState(false), [busy, setBusy] = useState(false), [error, setError] = useState(''), [found, setFound] = useState<Parsed>();
  const input = useRef<HTMLInputElement>(null);
  async function take(f?: File) {
    if (!f) return;
    setBusy(true); setError(''); setFound(undefined);
    try { const r = await readResume(f); onRead(r, f.name); setFound(r); }
    catch (e) { setError((e as Error).message); }
    finally { setBusy(false); if (input.current) input.current.value = ''; }
  }
  return (
    <div className="stack tight">
      <label className={'drop' + (over ? ' over' : '') + (small ? ' small' : '')} onDragOver={e => { e.preventDefault(); setOver(true); }} onDragLeave={() => setOver(false)} onDrop={e => { e.preventDefault(); setOver(false); take(e.dataTransfer.files[0]); }}>
        {file && !busy ? <FileText size={34} /> : <Upload size={34} />}
        <b>{busy ? 'Reading your resume' : file || 'Choose your resume, or drop it here'}</b>
        <span className="soft">{file && !busy ? 'Choose another file' : 'PDF or Word (.docx), up to 5 MB'}</span>
        <input ref={input} type="file" aria-label="Resume" disabled={busy} accept=".pdf,.docx,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document" onChange={e => take(e.target.files?.[0])} />
      </label>
      <div role="status">{found && <div className="card warm stack tight"><b>Found {plural(found.profile.work.length, 'job')}, {plural(found.profile.skills.length, 'skill')} and {plural(found.profile.education.length, 'degree')}</b>
        {!!found.topSkills.length && <div className="row near">{found.topSkills.slice(0, 6).map(k => <span className="chip" key={k}>{k}</span>)}</div>}</div>}</div>
      {error && <p className="error" role="alert">{error}</p>}
      <p className="soft">Your resume is read on this computer. It is never sent to our server.</p>
    </div>
  );
}

export function Details({ p, set }: { p: Profile; set: Change }) {
  const work = (i: number, w: Partial<Work>) => set({ work: p.work.map((x, k) => k === i ? { ...x, ...w } : x) });
  const study = (i: number, s: Partial<Study>) => set({ education: p.education.map((x, k) => k === i ? { ...x, ...s } : x) });
  const text = (k: 'name' | 'email' | 'phone' | 'city' | 'linkedin' | 'github' | 'portfolio', label: string, more: object = {}) => <Field label={label}><input value={p[k]} onChange={e => set({ [k]: e.target.value })} {...more} /></Field>;
  return <>
    <div className="part"><h2>About you</h2><div className="grid">{text('name', 'Name', { autoComplete: 'name' })}{text('email', 'Email for applications', { type: 'email', autoComplete: 'email' })}{text('phone', 'Phone', { type: 'tel', autoComplete: 'tel' })}{text('city', 'City')}</div></div>
    <div className="part"><h2>Links</h2>{text('linkedin', 'LinkedIn', { placeholder: 'linkedin.com/in/yourname', inputMode: 'url' })}{text('github', 'GitHub (if you have one)', { placeholder: 'github.com/yourname', inputMode: 'url' })}{text('portfolio', 'Portfolio (if you have one)', { placeholder: 'yourname.dev', inputMode: 'url' })}</div>
    <div className="part"><h2>Work</h2>
      {p.work.map((w, i) => <div className="entry" key={i}>
        <div className="grid"><Field label="Job title"><input value={w.title} onChange={e => work(i, { title: e.target.value })} /></Field><Field label="Company"><input value={w.company} onChange={e => work(i, { company: e.target.value })} /></Field>
          <Field label="From"><input type="month" value={w.from} onChange={e => work(i, { from: e.target.value })} /></Field><Field label="To"><input type="month" value={w.now ? '' : w.to} disabled={w.now} onChange={e => work(i, { to: e.target.value })} /></Field></div>
        <div className="row apart"><CheckBox label="I currently work here" on={w.now} onFlip={now => work(i, { now, to: '' })} /><button type="button" className="quiet" aria-label={`Remove ${w.title || w.company || 'this job'}`} onClick={() => set({ work: p.work.filter((_, k) => k !== i) })}><Trash2 size={16} />Remove job</button></div>
        <Field label="Job description" hint="What you built or improved, and the result."><textarea rows={4} value={w.about ?? ''} maxLength={5000} onChange={e => work(i, { about: e.target.value })} /></Field></div>)}
      <div><button type="button" onClick={() => set({ work: [...p.work, JOB] })}><Plus size={16} />{p.work.length ? 'Add another job' : 'Add a job'}</button></div></div>
    <div className="part"><h2>Education</h2>
      {p.education.map((s, i) => <div className="entry" key={i}><div className="grid">
        <Field label="Degree"><input value={s.degree} onChange={e => study(i, { degree: e.target.value })} /></Field><Field label="School"><input value={s.school} onChange={e => study(i, { school: e.target.value })} /></Field><Field label="Years"><input value={s.years} placeholder="2017 to 2021" onChange={e => study(i, { years: e.target.value })} /></Field></div>
        <div><button type="button" className="quiet" aria-label={`Remove ${s.degree || s.school || 'this course'}`} onClick={() => set({ education: p.education.filter((_, k) => k !== i) })}><Trash2 size={16} />Remove</button></div></div>)}
      <div><button type="button" onClick={() => set({ education: [...p.education, { school: '', degree: '', years: '' }] })}><Plus size={16} />{p.education.length ? 'Add more education' : 'Add education'}</button></div></div>
    <div className="part"><h2>Skills</h2><p className="soft">Add anything that is missing, and remove what you would not want to be asked about.</p><Chips label="Add a skill" list={p.skills} onChange={skills => set({ skills })} /></div>
  </>;
}

const month = (m: string) => m ? day(m + '-01', { month: 'short', year: 'numeric' }) : '';

export function ProfilePage() {
  const { state, go } = useShell();
  const [data, again] = useData<{ profile: Profile | null }>('/profile');
  const [s] = useData<Settings>('/settings');
  const [p, setP] = useState<Profile>();
  const [run, busy] = useAction();
  if (!data || !s) return null;
  const me = data.profile ?? EMPTY;
  if (p) return (
    <Page title="Edit your details" back={['Profile', 'profile']}>
      <form className="card stack loose" onSubmit={e => { e.preventDefault(); run(() => saveProfile(p), 'Profile saved').then(ok => { if (ok) { setP(undefined); again(); scrollTo(0, 0); } }); }}>
        <ResumeBox small file={p.resume} onRead={(r, name) => setP(o => merge(o!, r, name))} />
        <Details p={p} set={c => setP(o => ({ ...o!, ...c }))} />
        <div className="row"><button className="main" disabled={busy}>Save profile</button><button type="button" onClick={() => setP(undefined)}>Cancel</button></div>
      </form>
    </Page>
  );
  const now = me.work[0], link = (u: string) => safeUrl(u) ? <a href={u} target="_blank" rel="noopener noreferrer">{u.replace(/^https?:\/\/(www\.)?/, '')}</a> : '';
  const facts: [string, React.ReactNode][] = [['Email', me.email], ['Phone', me.phone], ['LinkedIn', link(me.linkedin)], ['GitHub', link(me.github)], ['Portfolio', link(me.portfolio)]];
  return (
    <Page title="Profile" actions={<button className="main" onClick={() => setP(me)}>Edit details</button>}>
      <div className="two">
        <div className="stack">
          <Card><div className="row"><Badge name={me.name || state.user.name} round /><div className="grow"><h2>{me.name || state.user.name}</h2><div className="soft">{[now?.title, me.city, plural(s.myYears, 'year')].filter(Boolean).join(', ')}</div></div></div>
            <dl className="pairs" style={{ marginTop: 16 }}>{facts.filter(f => f[1]).map(([k, v]) => <div key={k}><dt>{k}</dt><dd>{v}</dd></div>)}</dl></Card>
          <Card title="Work">{!me.work.length && <p className="soft">Nothing here yet.</p>}<ul className="rows">{me.work.map((w, i) => <li key={i}><div className="grow"><b>{w.title}</b><div className="soft">{[w.company, w.from && `${month(w.from)} to ${w.to ? month(w.to) : 'now'}`].filter(Boolean).join(', ')}</div>{w.about && <p className="pre" style={{ marginTop: 8 }}>{w.about}</p>}</div></li>)}</ul></Card>
          <Card title="Education">{!me.education.length && <p className="soft">Nothing here yet.</p>}<ul className="rows">{me.education.map((e, i) => <li key={i}><div className="grow"><b>{e.degree}</b><div className="soft">{[e.school, e.years].filter(Boolean).join(', ')}</div></div></li>)}</ul></Card>
        </div>
        <div className="stack">
          <Card title="Resume"><div className="row"><FileText size={24} className="gold" /><div className="grow"><b>{me.resume || 'No resume yet'}</b>{!me.resume && <div className="soft">Every application form asks for one.</div>}</div><button onClick={() => setP(me)}>{me.resume ? 'Replace' : 'Add'}</button></div></Card>
          <Card title="Skills">{me.skills.length ? <div className="row near">{me.skills.map(k => <span className="chip" key={k}>{k}</span>)}</div> : <p className="soft">Nothing here yet.</p>}</Card>
          <Card title="Saved answers"><p className="soft">{plural(state.answers, 'answer')}, used to fill in forms.</p><div style={{ marginTop: 14 }}><button onClick={() => go('answers')}>See my answers</button></div></Card>
        </div>
      </div>
    </Page>
  );
}

/** Loads the profile once, for pages that only read it. */
export function useProfile() {
  const [p, setP] = useState<Profile | null>(null);
  useEffect(() => { get<{ profile: Profile | null }>('/profile').then(r => setP(r.profile), () => {}); }, []);
  return p;
}
