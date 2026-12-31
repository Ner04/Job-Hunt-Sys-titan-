import { useState } from 'react';
import { Copy, Send, TriangleAlert } from 'lucide-react';
import { post } from '../../shared/api';
import { cap, day, plural, safeUrl } from '../../shared/format';
import { useAction, useData, useDuplicateCheck, useShell } from '../../shared/shell';
import { type Choice, type Job, type Resume, type Sent } from '../../shared/types';
import { Card, CheckBox, Empty, Field, Page, Row, Tabs, values } from '../../shared/ui';

type Draft = { kind: 'post' | 'referral'; to: string; who: string; company: string; title: string; subject: string; body: string; resume: number | null; job: number | null; length: 'email' | 'message' | 'note' };
type Post = { emails: string[]; links: string[]; ai: boolean; note: string; company: string; role: string; person: string; place: string; years: number | null; concerns: string[]; subject: string; body: string; resume: Choice | null };
type Referral = { subject: string; body: string; ai: boolean; note: string; resume: Partial<Choice> };

const BLANK = { to: '', who: '', company: '', title: '', job: null };

/** The draft, to change and then send. Nothing leaves without the button at the end. */
function Editor({ d, set, emails, onDone }: { d: Draft; set: (c: Partial<Draft>) => void; emails: string[]; onDone: () => void }) {
  const { state, toast } = useShell(), check = useDuplicateCheck();
  const [resumes] = useData<Resume[]>('/resumes'), [run, busy] = useAction(), [follow, setFollow] = useState(true);
  const mail = d.length === 'email', text = (k: 'to' | 'company' | 'title' | 'subject', label: string, hint?: string) => <Field label={label} hint={hint}><input value={d[k]} type={k === 'to' ? 'email' : 'text'} maxLength={254} onChange={e => set({ [k]: e.target.value })} /></Field>;
  const send = () => run(async () => {
    const r = await check(force => post<{ problem: string }>('/outreach/send', { ...d, to: mail ? d.to : '', resume: mail ? d.resume : null, follow: follow ? 4 : 0, force }));
    if (r) { toast(r.problem || (mail ? `Sent to ${d.to}` : 'Noted')); onDone(); }
    return null;
  });
  return <form className="stack" onSubmit={e => { e.preventDefault(); void send(); }}>
    {mail && <>{text('to', 'To')}{emails.length > 1 && <div className="row near">{emails.map(x => <button type="button" key={x} className={x === d.to ? 'on-gold' : ''} onClick={() => set({ to: x })}>{x}</button>)}</div>}</>}
    {d.kind === 'post' && <div className="grid">{text('company', 'Company')}{text('title', 'Role')}</div>}
    {mail && text('subject', 'Subject')}
    <Field label="Message" hint={d.length === 'note' ? `${d.body.length} of 300 letters` : undefined}><textarea rows={d.length === 'note' ? 4 : 12} value={d.body} maxLength={d.length === 'note' ? 300 : 10000} onChange={e => set({ body: e.target.value })} /></Field>
    {mail && !!resumes?.length && <Field label="Resume to attach"><select value={d.resume ?? ''} onChange={e => set({ resume: e.target.value === '' ? null : +e.target.value })}>{resumes.map(r => <option key={r.id} value={r.id}>{r.name}</option>)}<option value="">No resume</option></select></Field>}
    <CheckBox label="Remind me to follow up in 4 days" on={follow} onFlip={setFollow} />
    {mail ? state.gmail.email ? <div className="row"><button className="main" disabled={busy || !d.to.trim()}><Send size={16} />{busy ? 'Sending' : 'Send email'}</button><span className="soft">From {state.gmail.email}</span></div>
      : <p><a href="#settings">Connect Gmail</a> to send this from your own address.</p>
      : <div className="row"><button type="button" className="main" onClick={() => navigator.clipboard.writeText(d.body).then(() => toast('Copied. Paste it in LinkedIn.'), () => toast('Could not copy. Select the text instead.'))}><Copy size={16} />Copy</button><button disabled={busy}>I sent it</button></div>}
  </form>;
}

function FromPost({ onDone }: { onDone: () => void }) {
  const [text, setText] = useState(''), [p, setP] = useState<Post>(), [d, setD] = useState<Draft>(), [run, busy] = useAction();
  const read = () => run(async () => {
    const r = await post<Post>('/outreach/post', { text });
    setP(r); setD({ ...BLANK, kind: 'post', length: 'email', to: r.emails[0] ?? '', who: r.person, company: r.company, title: r.role, subject: r.subject, body: r.body, resume: r.resume?.id ?? null });
  });
  if (!p || !d) return <Card title="Paste a hiring post"><form className="stack tight" onSubmit={e => { e.preventDefault(); void read(); }}><textarea aria-label="Hiring post" rows={9} required value={text} placeholder="Copy the whole post from LinkedIn or anywhere else, with the recruiter's email address" onChange={e => setText(e.target.value)} />
    <div><button className="main" disabled={busy || text.trim().length < 20}>{busy ? 'Reading' : 'Write the email'}</button></div></form></Card>;
  const facts = [p.role, p.company, p.place, p.years != null && `asks for ${p.years}+ years`].filter(Boolean).join(', ');
  return <div className="two">
    <Card title={p.emails.length ? 'Your email' : 'No email address in this post'} side={<button className="link see" onClick={() => { setP(undefined); setD(undefined); }}>Paste another</button>}>
      {!p.emails.length && <p className="soft" style={{ marginBottom: 16 }}>{p.links.length ? 'It asks people to apply through a link instead.' : 'Add the address yourself if you have it.'}</p>}
      <Editor d={d} set={c => setD({ ...d, ...c })} emails={p.emails} onDone={() => { setP(undefined); setD(undefined); setText(''); onDone(); }} /></Card>
    <div className="stack">
      {!!p.concerns.length && <Card title="Check this first"><ul className="stack tight">{p.concerns.map(c => <li key={c} className="row near" style={{ flexWrap: 'nowrap', alignItems: 'flex-start' }}><TriangleAlert size={18} className="hot" style={{ marginTop: 2 }} /><span>{cap(c)}</span></li>)}</ul></Card>}
      <Card title="The post">{facts && <b>{cap(facts)}</b>}{p.note && <p className="soft">{p.note}</p>}<p className="pre soft" style={{ marginTop: 10, maxHeight: 320, overflowY: 'auto' }}>{text}</p>
        {p.links.filter(l => safeUrl(l)).slice(0, 5).map(l => <div key={l} style={{ marginTop: 8, overflowWrap: 'anywhere' }}><a href={l} target="_blank" rel="noopener noreferrer">{l}</a></div>)}</Card>
    </div></div>;
}

function Ask({ onDone }: { onDone: () => void }) {
  const [jobs] = useData<Job[]>('/jobs?view=tracker&q='), [length, setLength] = useState<Draft['length']>('email'), [d, setD] = useState<Draft>(), [note, setNote] = useState(''), [job, setJob] = useState(''), [run, busy] = useAction();
  const mine = jobs?.filter(j => ['saved', 'draft', 'applied'].includes(j.status)) ?? [], picked = mine.find(j => String(j.id) === job);
  const write = (v: Record<string, string>) => run(async () => {
    const company = picked?.company ?? v.company, title = picked?.title ?? v.title, r = await post<Referral>('/outreach/referral', { ...v, company, title, link: picked?.url ?? v.link, length });
    setNote(r.note); setD({ kind: 'referral', length, to: v.to ?? '', who: v.person, company, title, subject: r.subject, body: r.body, resume: r.resume.id ?? null, job: picked?.id ?? null });
  });
  return <div className="two">
    <Card title="Who are you asking?"><form className="stack" onSubmit={e => { void write(values(e)); }}>
      <Tabs label="How you will send it" names={['Email', 'LinkedIn message', 'LinkedIn note']} at={['email', 'message', 'note'].indexOf(length)} onPick={i => { setLength((['email', 'message', 'note'] as const)[i]); setD(undefined); }} />
      <div className="grid"><Field label="Their name"><input name="person" required maxLength={200} /></Field>{length === 'email' && <Field label="Their email"><input name="to" type="email" required /></Field>}</div>
      <Field label="How do you know them? (optional)"><input name="known" maxLength={500} placeholder="Worked together at Acme" /></Field>
      <Field label="Which job?"><select value={job} onChange={e => setJob(e.target.value)}><option value="">Another job</option>{mine.map(j => <option key={j.id} value={j.id}>{j.title}, {j.company}</option>)}</select></Field>
      {!picked && <><div className="grid"><Field label="Company"><input name="company" required maxLength={200} /></Field><Field label="Role or job ID"><input name="title" maxLength={200} /></Field></div><Field label="Job link (optional)"><input name="link" type="url" /></Field></>}
      <div><button className="main" disabled={busy}>{busy ? 'Writing' : 'Write it'}</button></div></form></Card>
    {d ? <Card title="Your message">{note && <p className="soft" style={{ marginBottom: 12 }}>{note}</p>}<Editor d={d} set={c => setD({ ...d, ...c })} emails={[]} onDone={() => { setD(undefined); onDone(); }} /></Card> : <Card title="Your message"><p className="soft">It appears here for you to change.</p></Card>}
  </div>;
}

export function Emails() {
  const { go } = useShell(), [tab, setTab] = useState(0), [open, setOpen] = useState(0);
  const [d, again] = useData<{ sent: Sent[]; today: number; limit: number }>('/outreach');
  const done = () => { again(); setTab(2); };
  return <Page title="Emails" sub={d && `${plural(d.today, 'email')} sent today`}>
    <Tabs label="What to write" names={['From a post', 'Ask for a referral', `Sent${d ? `, ${d.sent.length}` : ''}`]} at={tab} onPick={setTab} />
    {tab === 0 ? <FromPost onDone={done} /> : tab === 1 ? <Ask onDone={done} /> : d && (!d.sent.length ? <Empty title="Nothing sent yet">Every email and referral message you send is listed here.</Empty>
      : <Card><ul className="rows">{d.sent.map(s => <li key={s.id}><Row title={s.subject || `Message to ${s.who}`} sub={[s.who, s.addr, s.company, day(s.at)].filter(Boolean).join(', ')} open={() => setOpen(open === s.id ? 0 : s.id)}>{open === s.id && <p className="pre" style={{ marginTop: 10 }}>{s.body}{s.resume && `\n\nAttached: ${s.resume}`}</p>}</Row>
        {s.replied ? <span className="chip good">Replied</span> : <span className="chip plain">{s.kind === 'post' ? 'Recruiter' : 'Referral'}</span>}{s.job_id && <button className="quiet" onClick={() => go('job/' + s.job_id)}>Open job</button>}</li>)}</ul></Card>)}
  </Page>;
}
