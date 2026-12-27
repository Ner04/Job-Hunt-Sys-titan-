import { useEffect, useRef, useState } from 'react';
import { FileText, Plus, Trash2, Upload } from 'lucide-react';
import { api, get, plural, readResume, type Parsed, type Profile, type Study, type Work } from './api';
import { LINES } from './Metro';
import { Field, Page, useAction } from './ui';

export const EMPTY: Profile = { name: '', email: '', phone: '', city: '', linkedin: '', github: '', portfolio: '', skills: [], work: [], education: [], resume: '' };
type Change = (p: Partial<Profile>) => void;

/** Takes what the resume says, and keeps what the person had typed wherever the resume says nothing. */
export function merge(old: Profile, r: Parsed, file: string): Profile {
  const n = r.profile, links = { linkedin: n.linkedin || old.linkedin, github: n.github || old.github, portfolio: n.portfolio || old.portfolio };
  return { name: n.name || old.name, email: n.email || old.email, phone: n.phone || old.phone, city: n.city || old.city, ...links, skills: n.skills.length ? n.skills : old.skills, work: n.work.length ? n.work : old.work, education: n.education.length ? n.education : old.education, resume: file };
}

export function ResumeBox({ file, onRead }: { file: string; onRead: (r: Parsed, name: string) => void }) {
  const [over, setOver] = useState(false), [busy, setBusy] = useState(false), [error, setError] = useState(''), [found, setFound] = useState<Parsed>();
  const input = useRef<HTMLInputElement>(null);
  async function take(f?: File) {
    if (!f) return;
    setBusy(true); setError(''); setFound(undefined);
    try {
      const r = await readResume(f);
      onRead(r, f.name);
      setFound(r);
    } catch (e) { setError((e as Error).message); }
    finally { setBusy(false); if (input.current) input.current.value = ''; }
  }
  return (
    <div>
      <label className={'drop' + (over ? ' over' : '')} onDragOver={e => { e.preventDefault(); setOver(true); }} onDragLeave={() => setOver(false)} onDrop={e => { e.preventDefault(); setOver(false); take(e.dataTransfer.files[0]); }}>
        {file && !busy ? <FileText size={24} /> : <Upload size={24} />}
        <b>{busy ? 'Reading your resume' : file || 'Choose your resume, or drop it here'}</b>
        <small>{file && !busy ? 'Choose another file to replace it' : 'PDF or Word (.docx), up to 5 MB'}</small>
        <input ref={input} type="file" aria-label="Resume" disabled={busy} accept=".pdf,.docx,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document" onChange={e => take(e.target.files?.[0])} />
      </label>
      <div role="status">{found ? <div className="found"><b>Found {plural(found.profile.work.length, 'job')}, {plural(found.profile.skills.length, 'skill')} and {plural(found.profile.education.length, 'course')}</b>
        <span>{found.topSkills.map((k, i) => <i key={k} className={LINES[i % LINES.length]}>{k}</i>)}</span></div> : <p className="soft small top-gap">Your resume is read on this computer and is never sent to our server.</p>}</div>
      {error && <p className="error" role="alert">{error}</p>}
    </div>
  );
}

export function Links({ p, set }: { p: Profile; set: Change }) {
  return <>
    <Field label="LinkedIn"><input value={p.linkedin} placeholder="linkedin.com/in/yourname" inputMode="url" onChange={e => set({ linkedin: e.target.value })} /></Field>
    <Field label="GitHub (if you have one)"><input value={p.github} placeholder="github.com/yourname" inputMode="url" onChange={e => set({ github: e.target.value })} /></Field>
    <Field label="Portfolio or website (if you have one)"><input value={p.portfolio} placeholder="yourname.dev" inputMode="url" onChange={e => set({ portfolio: e.target.value })} /></Field>
  </>;
}

export function Details({ p, set }: { p: Profile; set: Change }) {
  const [text, setText] = useState(p.skills.join(', '));
  const last = useRef(p.skills);
  useEffect(() => { if (p.skills !== last.current) { last.current = p.skills; setText(p.skills.join(', ')); } }, [p.skills]);
  const work = (i: number, w: Partial<Work>) => set({ work: p.work.map((x, k) => k === i ? { ...x, ...w } : x) });
  const study = (i: number, s: Partial<Study>) => set({ education: p.education.map((x, k) => k === i ? { ...x, ...s } : x) });
  return <>
    <div className="two"><Field label="Name"><input value={p.name} autoComplete="name" onChange={e => set({ name: e.target.value })} /></Field><Field label="Email for applications"><input type="email" value={p.email} autoComplete="email" onChange={e => set({ email: e.target.value })} /></Field>
      <Field label="Phone"><input type="tel" value={p.phone} autoComplete="tel" onChange={e => set({ phone: e.target.value })} /></Field><Field label="City"><input value={p.city} onChange={e => set({ city: e.target.value })} /></Field></div>
    <section><h3>Experience</h3>
      {p.work.map((w, i) => <div className="entry" key={i}>
        <Field label="Job title"><input value={w.title} onChange={e => work(i, { title: e.target.value })} /></Field><Field label="Company"><input value={w.company} onChange={e => work(i, { company: e.target.value })} /></Field>
        <Field label="From"><input type="month" value={w.from} onChange={e => work(i, { from: e.target.value })} /></Field><Field label="To (empty if you still work there)"><input type="month" value={w.to} onChange={e => work(i, { to: e.target.value })} /></Field>
        <button type="button" className="icon" aria-label={`Remove ${w.title || w.company || 'this job'}`} onClick={() => set({ work: p.work.filter((_, k) => k !== i) })}><Trash2 size={16} /></button></div>)}
      <button type="button" onClick={() => set({ work: [...p.work, { company: '', title: '', from: '', to: '' }] })}><Plus size={16} /> Add a job</button></section>
    <section><h3>Education</h3>
      {p.education.map((s, i) => <div className="entry study" key={i}>
        <Field label="Degree"><input value={s.degree} onChange={e => study(i, { degree: e.target.value })} /></Field><Field label="School"><input value={s.school} onChange={e => study(i, { school: e.target.value })} /></Field><Field label="Years"><input value={s.years} onChange={e => study(i, { years: e.target.value })} /></Field>
        <button type="button" className="icon" aria-label={`Remove ${s.degree || s.school || 'this course'}`} onClick={() => set({ education: p.education.filter((_, k) => k !== i) })}><Trash2 size={16} /></button></div>)}
      <button type="button" onClick={() => set({ education: [...p.education, { school: '', degree: '', years: '' }] })}><Plus size={16} /> Add education</button></section>
    <Field label="Skills" hint="Separated by commas. Remove anything you would not want to be asked about."><textarea rows={4} value={text} onChange={e => { setText(e.target.value); const s = e.target.value.split(/[\n,]/).map(x => x.trim()).filter(Boolean); last.current = s; set({ skills: s }); }} /></Field>
  </>;
}

export const saveProfile = (p: Profile) => api('PUT', '/profile', p);

export function ProfilePage() {
  const [p, setP] = useState<Profile>();
  const [run, busy] = useAction();
  useEffect(() => { get<{ profile: Profile | null }>('/profile').then(r => setP(r.profile ?? EMPTY), () => {}); }, []);
  if (!p) return null;
  const set: Change = c => setP(o => ({ ...o!, ...c }));
  return (
    <Page title="Profile" sub="Kept on this computer. Upload a new resume to fill it in again, then check it and save.">
      <form className="card stack" onSubmit={e => { e.preventDefault(); run(() => saveProfile(p), 'Profile saved'); }}>
        <ResumeBox file={p.resume} onRead={(r, name) => setP(o => merge(o!, r, name))} />
        <Links p={p} set={set} /><Details p={p} set={set} />
        <div><button className="main" disabled={busy}>Save profile</button></div>
      </form>
    </Page>
  );
}
