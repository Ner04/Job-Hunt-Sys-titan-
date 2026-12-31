import { useRef, useState } from 'react';
import { FileText, Plus, Trash2, Upload } from 'lucide-react';
import { api, ApiError } from '../../shared/api';
import { plural } from '../../shared/format';
import { type Parsed, type Profile, type Project, type Study, type Work } from '../../shared/types';
import { CheckBox, Chips, Field } from '../../shared/ui';

/** Sends the file as it is; the app on this computer reads it. */
async function readResume(file: File): Promise<Parsed> {
  if (file.size > 5_000_000) throw new ApiError('That file is larger than 5 MB.', 400);
  return api<Parsed>('POST', '/resume', file);
}

export const EMPTY: Profile = { name: '', email: '', phone: '', city: '', linkedin: '', github: '', portfolio: '', skills: [], work: [], projects: [], education: [], resume: '' };

const JOB: Work = { company: '', title: '', from: '', to: '', now: false, about: '' };

type Change = (p: Partial<Profile>) => void;

export const saveProfile = (p: Profile) => api('PUT', '/profile', p);

/** Takes what the resume says, and keeps what the person had typed wherever the resume says nothing. */
export function merge(old: Profile, r: Parsed, file: string): Profile {
  const n = r.profile, links = { linkedin: n.linkedin || old.linkedin, github: n.github || old.github, portfolio: n.portfolio || old.portfolio };
  return { name: n.name || old.name, email: n.email || old.email, phone: n.phone || old.phone, city: n.city || old.city, ...links, skills: n.skills.length ? n.skills : old.skills, work: n.work.length ? n.work : old.work, projects: n.projects.length ? n.projects : old.projects, education: n.education.length ? n.education : old.education, resume: file };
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
      <div role="status">{found && <div className="card warm stack tight"><b>Found {plural(found.profile.work.length, 'job')}, {plural(found.profile.projects.length, 'project')}, {plural(found.profile.skills.length, 'skill')} and {plural(found.profile.education.length, 'degree')}</b>
        {!!found.topSkills.length && <div className="row near">{found.topSkills.slice(0, 6).map(k => <span className="chip" key={k}>{k}</span>)}</div>}</div>}</div>
      {error && <p className="error" role="alert">{error}</p>}
      <p className="soft">Your resume is read on this computer. It is never sent to our server.</p>
    </div>
  );
}

export function Details({ p, set }: { p: Profile; set: Change }) {
  const work = (i: number, w: Partial<Work>) => set({ work: p.work.map((x, k) => k === i ? { ...x, ...w } : x) });
  const project = (i: number, c: Partial<Project>) => set({ projects: p.projects.map((x, k) => k === i ? { ...x, ...c } : x) });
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
    <div className="part"><h2>Projects</h2>
      {p.projects.map((x, i) => <div className="entry" key={i}>
        <Field label="Project name"><input value={x.name} onChange={e => project(i, { name: e.target.value })} /></Field>
        <div className="grid"><Field label="Built with"><input value={x.tech} placeholder="Java, Kafka, PostgreSQL" onChange={e => project(i, { tech: e.target.value })} /></Field><Field label="Link (optional)"><input value={x.link} placeholder="github.com/you/project" inputMode="url" onChange={e => project(i, { link: e.target.value })} /></Field></div>
        <Field label="What it does"><textarea rows={3} value={x.about} maxLength={5000} onChange={e => project(i, { about: e.target.value })} /></Field>
        <div><button type="button" className="quiet" aria-label={`Remove ${x.name || 'this project'}`} onClick={() => set({ projects: p.projects.filter((_, k) => k !== i) })}><Trash2 size={16} />Remove</button></div></div>)}
      <div><button type="button" onClick={() => set({ projects: [...p.projects, { name: '', tech: '', link: '', about: '' }] })}><Plus size={16} />{p.projects.length ? 'Add another project' : 'Add a project'}</button></div></div>
    <div className="part"><h2>Education</h2>
      {p.education.map((s, i) => <div className="entry" key={i}><div className="grid">
        <Field label="Degree"><input value={s.degree} onChange={e => study(i, { degree: e.target.value })} /></Field><Field label="School"><input value={s.school} onChange={e => study(i, { school: e.target.value })} /></Field><Field label="Years"><input value={s.years} placeholder="2017 to 2021" onChange={e => study(i, { years: e.target.value })} /></Field><Field label="CGPA or marks"><input value={s.grade} placeholder="9.1 / 10" onChange={e => study(i, { grade: e.target.value })} /></Field></div>
        <div><button type="button" className="quiet" aria-label={`Remove ${s.degree || s.school || 'this course'}`} onClick={() => set({ education: p.education.filter((_, k) => k !== i) })}><Trash2 size={16} />Remove</button></div></div>)}
      <div><button type="button" onClick={() => set({ education: [...p.education, { school: '', degree: '', years: '', grade: '' }] })}><Plus size={16} />{p.education.length ? 'Add more education' : 'Add education'}</button></div></div>
    <div className="part"><h2>Skills</h2><p className="soft">Add anything that is missing, and remove what you would not want to be asked about.</p><Chips label="Add a skill" list={p.skills} onChange={skills => set({ skills })} /></div>
  </>;
}
