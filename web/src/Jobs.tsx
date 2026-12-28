import { useEffect, useState, type ReactNode } from 'react';
import { CalendarPlus, ExternalLink, FileText, Play, Plus, Search, TriangleAlert, Upload } from 'lucide-react';
import { api, cap, CHANNEL, day, iso, plural, post, safeUrl, STATUS, time, until, when, type FullJob, type Job } from './api';
import { AddTask } from './Pages';
import { useProfile } from './Profile';
import { Badge, Card, Dialog, Empty, Field, Fit, Page, Row, SearchBox, Tabs, Tick, useAction, useData, useDuplicateCheck, useShell, values } from './ui';

function useMark() {
  const check = useDuplicateCheck();
  return (id: number, body: { status: string; notes?: string; channel?: string }) => check(force => post<Job>('/jobs/' + id, { ...body, force }));
}
function useSearch() {
  const [text, setText] = useState(''), [q, setQ] = useState('');
  useEffect(() => { const t = setTimeout(() => setQ(text), 200); return () => clearTimeout(t); }, [text]);
  return [q, <SearchBox key="search" label="Search these jobs" value={text} onChange={setText} />] as const;
}
const place = (l?: string | null) => l?.split(/;/).slice(0, 2).join(' or ') ?? '';
const about = (j: Job) => [j.company, place(j.location), j.pay ?? 'salary not shown'].filter(Boolean).join(', ');
const why = (j: Job) => [j.asked ? `${j.have} of ${plural(j.asked, 'skill')}` : '', j.min_years != null && `asks for ${j.min_years}+ years`, j.wanted && 'a company you want', !!j.reposted && 'posted again'].filter(Boolean).join(', ');

export function SaveButton({ job }: { job: Job }) {
  const [run, busy] = useAction(), mark = useMark(), saved = job.status === 'saved';
  return <button className={saved ? 'on-gold' : ''} disabled={busy} onClick={() => run(() => mark(job.id, { status: saved ? 'new' : 'saved' }), saved ? undefined : 'Saved. It waits under To apply.')}>{saved ? 'Saved' : 'Save'}</button>;
}

export function Start() {
  const { state } = useShell();
  const [run, busy] = useAction();
  return <Empty title="Start with some companies" action={<button className="main" disabled={busy || state.progress.busy} onClick={() => run(() => post('/boards', { starter: true }))}>Use the starter list</button>}>jobHunt reads the job lists that companies publish themselves. Begin with about 60 tech companies, or add your own under Companies.</Empty>;
}

export function Matches() {
  const { state, go, toast, refresh } = useShell();
  const [tab, setTab] = useState(0);
  const [q, box] = useSearch();
  const [all] = useData<Job[]>(`/jobs?view=${tab === 2 ? 'skipped' : 'matches'}&q=${encodeURIComponent(q)}`);
  const [run, busy] = useAction();
  const mark = useMark(), p = state.progress;
  const hard = (j: Job) => j.fit === 'stretch' || j.fit === 'long';
  const jobs = all?.filter(j => tab === 2 || hard(j) === (tab === 1)), n = (t: number) => tab === 2 || !all ? '' : `, ${all.filter(j => hard(j) === (t === 1)).length}`;
  if (!state.boards) return <Page title="Matches"><Start /></Page>;
  return (
    <Page title="Matches" sub={p.busy ? `Looking for new jobs, ${p.done} of ${p.total}` : state.lastSearch ? `Last search ${when(state.lastSearch)}, ${time(state.lastSearch)}` : 'Not searched yet'} actions={<>{box}<button className="main" disabled={p.busy} onClick={() => post('/search').then(refresh, e => toast(e.message))}><Search size={16} />{p.busy ? 'Searching' : 'Find new jobs'}</button></>}>
      <Tabs label="Which jobs" at={tab} onPick={setTab} names={['For you' + n(0), 'Stretch' + n(1), `Skipped, ${state.status.skipped ?? 0}`]} />
      {jobs && !jobs.length && <Empty title={q ? 'No results' : ['No matches right now', 'No stretch jobs', 'Nothing skipped'][tab]}>{q ? `Nothing here matches "${q}".` : ['Add more companies, or widen your choices under Settings.', 'Jobs that ask for more experience than you have appear here.', 'Jobs outside your choices are listed here with the reason.'][tab]}</Empty>}
      {!!jobs?.length && <Card><ul className="rows">{jobs.map(j => j.warning && tab !== 2 ? (
        <li key={j.id} className="risky"><TriangleAlert size={24} className="hot" style={{ width: 44 }} /><Row title={j.title} sub={[j.company, place(j.location)].filter(Boolean).join(', ')} open={() => go('job/' + j.id)}><div className="hot">{j.warning}</div></Row><button disabled={busy} onClick={() => run(() => mark(j.id, { status: 'ignored' }), 'Hidden')}>Hide this job</button></li>
      ) : (
        <li key={j.id}><Row mark={<Badge name={j.company} />} title={j.title} sub={tab === 2 ? [j.company, place(j.location)].filter(Boolean).join(', ') : about(j)} open={() => go('job/' + j.id)}>{tab !== 2 && <div style={{ fontSize: 14.5, marginTop: 2 }}>{cap(why(j))}</div>}</Row>
          {tab === 2 ? <><span className="soft">{j.reason}</span><button disabled={busy} onClick={() => run(() => mark(j.id, { status: 'saved' }), 'Saved. It waits under To apply.')}>Bring back</button></> : <><Fit job={j} /><SaveButton job={j} /></>}</li>))}</ul></Card>}
      {all?.length === 300 && <p className="soft">Showing the first 300. Search to narrow the list.</p>}
    </Page>
  );
}

// ---------- One job ----------
const EARLY = ['new', 'skipped', 'ignored', 'saved', 'draft'];

/** The same address shows a job, an application or an interview, whichever it is now. */
export function JobPage({ id, part }: { id: number; part?: string }) {
  const [j] = useData<FullJob>('/jobs/' + id);
  if (!j || j.id !== id) return null;
  return part === 'interview' ? <InterviewPage j={j} /> : EARLY.includes(j.status) ? <JobDetails j={j} /> : <ApplicationPage j={j} />;
}
const external = (j: FullJob) => safeUrl(j.url) && <a className="button" href={safeUrl(j.url)} target="_blank" rel="noopener noreferrer"><ExternalLink size={16} />Open job page</a>;

function JobDetails({ j }: { j: FullJob }) {
  const { start, go, apply } = useShell();
  const [run, busy] = useAction(), mark = useMark(), me = useProfile(), [all, setAll] = useState(false);
  const bullets = (me?.work ?? []).flatMap(w => (w.about ?? '').split('\n').filter(Boolean).map(t => ({ t, hits: j.haveSkills.filter(k => new RegExp('(?<![\\w])' + k.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + '(?!\\w)', 'i').test(t)) })));
  const best = bullets.filter(b => b.hits.length).sort((a, b) => b.hits.length - a.hits.length).slice(0, 3), unsaid = j.haveSkills.filter(k => !bullets.some(b => b.hits.includes(k)));
  const fact = (k: string, v: string) => <div><div className="soft">{k}</div><b>{v}</b></div>;
  return (
    <Page title={j.title} back={['Matches', 'matches']} sub={[j.company, place(j.location), j.posted && 'posted ' + when(j.posted)].filter(Boolean).join(', ')}
      actions={<>{['new', 'saved'].includes(j.status) && <SaveButton job={j} />}{external(j)}{j.canFill ? <button className="main" disabled={apply.on || !j.is_open} onClick={() => start(j.id)}><Play size={16} />Start Applying</button> : <button className="main" disabled={busy} onClick={() => run(() => mark(j.id, { status: 'applied' }), 'Marked as applied')}>I applied</button>}</>}>
      {j.warning && <p className="news bad">{j.warning}</p>}
      {!j.is_open && <p className="news">This job is no longer listed.</p>}
      {j.status === 'skipped' && <p className="news">Skipped: {j.reason}</p>}
      {!j.canFill && j.source !== 'manual' && <p className="soft">jobHunt cannot fill in {cap(j.source)} forms yet. Open the job page, apply there, then press I applied.</p>}
      <div className="two">
        <div className="stack">
          <Card title="Why it fits" side={<Fit job={j} />}><div className="grid three">{fact('Experience', j.min_years == null ? 'Not stated' : `Asks for ${j.min_years}+ years`)}{fact('Place', place(j.location) || 'Not stated')}{fact('Salary', j.pay ?? 'Not shown')}</div>
            {!!j.asked && <><div style={{ margin: '22px 0 10px' }}><b>You have {j.have} of the {plural(j.asked, 'skill')}</b></div><div className="row near">{j.haveSkills.map(k => <span className="chip" key={k}>{k}</span>)}{j.lackSkills.map(k => <span className="chip lack" key={k}>{k}</span>)}</div></>}</Card>
          {!!j.haveSkills.length && !!bullets.length && <Card title="Your resume for this job"><p className="soft">These points from your resume match what they ask for. Put them first.</p>
            <ul className="rows">{best.map(b => <li key={b.t}><div className="grow">{b.t}<div className="row near" style={{ marginTop: 6 }}>{b.hits.map(k => <span className="chip plain" key={k}>{k}</span>)}</div></div></li>)}</ul>
            {!!unsaid.length && <p><b>Not mentioned in your work yet:</b> {unsaid.join(', ')}. If you used {unsaid.length > 1 ? 'them' : 'it'} in a job, say where.</p>}</Card>}
          {j.description && <Card title="About the job"><p className="pre">{all || j.description.length < 900 ? j.description : j.description.slice(0, 800).trim() + '...'}</p>{!all && j.description.length >= 900 && <div style={{ marginTop: 12 }}><button onClick={() => setAll(true)}>Read all of it</button></div>}</Card>}
        </div>
        <div className="stack">
          <Card title="The company"><dl className="pairs">{([['Name', j.company], ['Type', j.type], ['Industry', j.field], ['Open jobs', j.source === 'manual' ? undefined : j.openJobs]] as [string, ReactNode][]).filter(x => x[1]).map(([k, v]) => <div key={k}><dt>{k}</dt><dd>{v}</dd></div>)}</dl></Card>
          <Card title="Recruiter"><p className="soft">See if we have someone who hires at {j.company}.</p><div style={{ marginTop: 14 }}><button onClick={() => go('recruiters')}>Look for a recruiter</button></div></Card>
          {!['new', 'saved', 'skipped'].includes(j.status) && <Card title="Status"><StatusPick j={j} /></Card>}
          <Notes j={j} />
          {j.status !== 'ignored' && <div><button className="quiet" disabled={busy} onClick={() => run(() => mark(j.id, { status: 'ignored' }), 'Hidden').then(ok => ok && go('matches'))}>Not interested</button></div>}
        </div>
      </div>
    </Page>
  );
}

function StatusPick({ j }: { j: Job }) {
  const { state } = useShell(), [run] = useAction(), mark = useMark();
  return <select aria-label={`Status of ${j.title}`} value={j.status} onChange={e => { const status = e.target.value; run(() => mark(j.id, { status }), `${j.company}: ${STATUS[status]}`); }}>{state.statuses.map(s => <option key={s} value={s}>{STATUS[s]}</option>)}</select>;
}
function Notes({ j }: { j: Job }) {
  const [text, setText] = useState(j.notes ?? ''), [run, busy] = useAction(), mark = useMark();
  return <Card title="Notes"><textarea aria-label="Notes" rows={4} value={text} placeholder="Referral, salary, who you spoke to" onChange={e => setText(e.target.value)} />{text !== (j.notes ?? '') && <div style={{ marginTop: 10 }}><button disabled={busy} onClick={() => run(() => mark(j.id, { status: j.status === 'skipped' ? 'saved' : j.status, notes: text }), 'Notes saved')}>Save notes</button></div>}</Card>;
}

const NEXT: Record<string, string> = { applied: 'assessment', assessment: 'interview', interview: 'offer' };

function ApplicationPage({ j }: { j: FullJob }) {
  const { go, state } = useShell();
  const [run, busy] = useAction(), mark = useMark(), me = useProfile(), [all, setAll] = useState(false), [text, setText] = useState<string>();
  const quiet = j.applied_on ? Math.floor((Date.now() - new Date(j.applied_on + 'T12:00').getTime()) / 864e5) : 0, sent = Object.entries(j.sentAnswers ?? {}), next = NEXT[j.status];
  const letter = text ?? `Hello,\n\nI applied for the ${j.title} role on ${day(j.applied_on, { day: 'numeric', month: 'long' })}, and I am still very interested. Is there any news, or anything else you need from me?\n\nThank you,\n${me?.name || state.user.name}`;
  return (
    <Page title={j.title} back={['Applications', 'applications']} sub={[j.company, place(j.location)].filter(Boolean).join(', ')} actions={<>{external(j)}{j.status !== 'rejected' && <button disabled={busy} onClick={() => run(() => mark(j.id, { status: 'rejected' }), 'Marked as rejected')}>Mark as rejected</button>}
      {j.status === 'interview' ? <button className="main" onClick={() => go(`job/${j.id}/interview`)}>Prepare</button> : next && <button className="main" disabled={busy} onClick={() => run(() => mark(j.id, { status: next }), `Moved to ${STATUS[next]}`)}>Move to {STATUS[next]}</button>}</>}>
      <div className="two">
        <div className="stack">
          {j.status === 'applied' && quiet >= 7 && <Card warm title={`No reply for ${quiet} days`}><p className="soft">A short, polite message is reasonable now. You read it and send it from your own email.</p>
            <div className="stack tight" style={{ marginTop: 12 }}><textarea aria-label="Your message" rows={8} value={letter} onChange={e => setText(e.target.value)} />
              <div className="row near"><a className="button main" href={`mailto:?subject=${encodeURIComponent(`My application for ${j.title}`)}&body=${encodeURIComponent(letter.replace(/\n/g, '\r\n'))}`}>Open in my email</a>
                <button disabled={busy} onClick={() => run(() => post('/tasks', { title: `Follow up with ${j.company}`, kind: 'followup', job: j.id, due: iso(new Date(Date.now() + 6048e5)).slice(0, 10) + 'T10:00' }), 'Reminder set for next week')}>Remind me in a week</button></div></div></Card>}
          <Card title="What you sent" side={sent.length > 4 && !all && <button className="link see" onClick={() => setAll(true)}>See all {sent.length} answers</button>}>{sent.length ? <ul className="rows">{(all ? sent : [...sent.filter(([, v]) => /\.(pdf|docx)$/i.test(v)), ...sent.filter(([, v]) => !/\.(pdf|docx)$/i.test(v)).slice(-3)]).map(([k, v]) => <li key={k}>{/\.(pdf|docx)$/i.test(v) && <FileText size={24} className="gold" />}<div className="grow"><div className="soft">{k}</div><b className="pre">{v}</b></div></li>)}</ul> : <p className="soft">You applied outside jobHunt, so the answers are not kept here.</p>}</Card>
        </div>
        <div className="stack">
          <Card title="Progress"><ol className="history">{[...j.history].reverse().map((h, i) => <li key={i}><b>{STATUS[h.status]}{h.status === 'applied' && j.channel ? `, ${CHANNEL[j.channel].toLowerCase().replace('linkedin', 'LinkedIn').replace('naukri', 'Naukri')}` : ''}</b><div className="soft">{day(h.at)}, {time(h.at)}{h.note && `. ${h.note}`}</div></li>)}</ol>
            <div className="stack tight"><Field label="Status"><StatusPick j={j} /></Field><Field label="Where you applied"><select value={j.channel ?? 'company'} onChange={e => { const channel = e.target.value; run(() => mark(j.id, { status: j.status, channel })); }}>{state.channels.map(c => <option key={c} value={c}>{CHANNEL[c]}</option>)}</select></Field></div></Card>
          <Notes key={j.id} j={j} />
        </div>
      </div>
    </Page>
  );
}

const READY = ['Read the job description again', 'Test your camera and sound', 'Prepare two questions to ask', 'Keep your resume open'];
function calendar(j: FullJob, due: string) {
  const at = (d: Date) => d.toISOString().replace(/[-:]|\.\d+/g, ''), start = new Date(due), safe = (t: string) => t.replace(/[\\;,]/g, '\\$&').replace(/\n/g, '\\n');
  const text = ['BEGIN:VCALENDAR', 'VERSION:2.0', 'PRODID:-//jobHunt//EN', 'BEGIN:VEVENT', `UID:jobhunt-${j.id}-${at(start)}`, `DTSTAMP:${at(new Date())}`, `DTSTART:${at(start)}`, `DTEND:${at(new Date(+start + 36e5))}`, `SUMMARY:${safe(`Interview with ${j.company}`)}`, `DESCRIPTION:${safe(j.title)}`, 'END:VEVENT', 'END:VCALENDAR'].join('\r\n');
  const url = URL.createObjectURL(new Blob([text], { type: 'text/calendar' }));
  Object.assign(document.createElement('a'), { href: url, download: 'interview.ics' }).click(); setTimeout(() => URL.revokeObjectURL(url), 1000);
}

function InterviewPage({ j }: { j: FullJob }) {
  const [run, busy] = useAction(), [adding, setAdding] = useState(false), [examples, setExamples] = useState(j.prepare?.examples ?? '');
  const task = j.tasks.find(t => t.kind === 'interview'), due = task?.due, done = j.prepare?.done ?? [], sent = Object.entries(j.sentAnswers ?? {}).filter(([k]) => /notice|salary|ctc|compensation/i.test(k));
  const keep = (next: { examples?: string; done?: string[] }, say?: string) => run(() => post('/prepare/' + j.id, { examples: j.prepare?.examples ?? '', done, ...next }), say);
  const fact = (k: string, v: string) => <div><div className="soft">{k}</div><b>{v}</b></div>;
  return (
    <Page title={`Interview with ${j.company}`} back={['Applications', 'job/' + j.id]} sub={j.title} actions={due ? <button onClick={() => calendar(j, due)}><CalendarPlus size={16} />Add to calendar</button> : <button className="main" onClick={() => setAdding(true)}>Set the date</button>}>
      {due && <Card warm><div className="grid three">{fact('When', `${cap(when(due))}, ${time(due)}`)}{fact('Starts in', until(due).replace(' left', ''))}{fact('Reminder', task!.title)}</div></Card>}
      <div className="two">
        <div className="stack">
          <Card title="Likely topics"><p className="soft">Taken from the job description.</p><ul className="rows">{!j.asked && <li className="soft">The listing names no skills we know.</li>}{j.haveSkills.map(k => <li key={k}><div className="grow"><b>{k}</b></div><span className="chip good">You have this</span></li>)}{j.lackSkills.map(k => <li key={k}><div className="grow"><b>{k}</b><div className="soft">Not in your profile, so read up on the basics</div></div><span className="chip plain">Prepare</span></li>)}</ul></Card>
          <Card title="Your own examples"><p className="soft">Pick two or three stories you can tell well.</p><div className="stack tight" style={{ marginTop: 12 }}><textarea aria-label="Your own examples" rows={6} value={examples} onChange={e => setExamples(e.target.value)} />{examples !== (j.prepare?.examples ?? '') && <div><button disabled={busy} onClick={() => keep({ examples }, 'Saved')}>Save</button></div>}</div></Card>
        </div>
        <div className="stack">
          <Card title="Get ready"><ul className="rows">{READY.map(r => { const on = done.includes(r); return <li key={r} className={on ? 'finished' : ''}><Tick on={on} label={r} onFlip={() => keep({ done: on ? done.filter(x => x !== r) : [...done, r] })} /><b className="grow">{r}</b></li>; })}</ul></Card>
          {!!sent.length && <Card title="What you told them"><ul className="rows">{sent.map(([k, v]) => <li key={k}><div className="grow"><div className="soft">{k}</div><b>{v}</b></div></li>)}</ul></Card>}
        </div>
      </div>
      {adding && <AddTask date={iso(new Date()).slice(0, 10)} job={j.id} title={`Interview with ${j.company}`} kind="interview" onClose={() => setAdding(false)} />}
    </Page>
  );
}

// ---------- Applications ----------
const BOARD: [string, string, string[], string][] = [['To apply', 'saved', ['saved', 'draft'], 'Save a match to start.'], ['Applied', 'applied', ['applied'], 'Nothing sent yet.'], ['Assessment', 'assessment', ['assessment'], 'Tests will be here.'], ['Interview', 'interview', ['interview'], 'Interviews will be here.'], ['Offer', 'offer', ['offer'], 'Your first offer will be here.']];

export function Applications() {
  const { state, go, toast } = useShell();
  const [adding, setAdding] = useState(false), [closed, setClosed] = useState(false), [held, setHeld] = useState<Job>(), [over, setOver] = useState(''), [more, setMore] = useState<string[]>([]);
  const [q, box] = useSearch();
  const [jobs] = useData<Job[]>(`/jobs?view=tracker&q=${encodeURIComponent(q)}`);
  const [run] = useAction(), mark = useMark();
  const move = (j: Job, status: string) => run(() => mark(j.id, { status }), `${j.company}: ${STATUS[status]}`);
  const importCsv = (f?: File) => f && run(async () => {
    const r = await api<{ added: number; already: number; problems: string[] }>('POST', '/import', await f.text());
    toast(`${r.added} added, ${r.already} already there.` + (r.problems.length ? ` Not added: ${r.problems.slice(0, 3).join(' ')}` : ''));
  });
  const done = jobs?.filter(j => ['rejected', 'ignored'].includes(j.status)) ?? [];
  const said = (j: Job) => { const d = j.applied_on ? Math.round((Date.now() - new Date(j.applied_on + 'T12:00').getTime()) / 864e5) : 0; return j.status === 'draft' ? 'Draft' : j.status === 'saved' ? j.is_open ? 'Saved' : 'Listing closed' : j.status === 'applied' && d >= 14 ? `No reply for ${d} days` : j.applied_on ? `Sent ${when(j.applied_on)}` : STATUS[j.status]; };
  const total = state.statuses.filter(s => !['new', 'ignored'].includes(s)).reduce((n, s) => n + (state.status[s] ?? 0), 0);
  return (
    <Page title="Applications" sub={`${total} in all, ${state.appliedToday} sent today`} actions={<>{box}<label className="button" style={{ position: 'relative' }}><Upload size={16} />Import CSV<input type="file" accept=".csv,text/csv" style={{ position: 'absolute', inset: 0, opacity: 0, cursor: 'pointer' }} onChange={e => { importCsv(e.target.files?.[0]); e.target.value = ''; }} /></label><button className="main" onClick={() => setAdding(true)}><Plus size={16} />Add one</button></>}>
      {jobs && <div className="board">{BOARD.map(([name, to, has, none]) => { const list = jobs.filter(j => has.includes(j.status)), show = more.includes(name) ? list : list.slice(0, 6); return (
        <section key={name} aria-label={name} className={'col' + (over === name && held && !has.includes(held.status) ? ' over' : '')} onDragOver={e => { if (held) { e.preventDefault(); setOver(name); } }} onDrop={e => { e.preventDefault(); if (held && !has.includes(held.status)) move(held, to); setHeld(undefined); setOver(''); }}>
          <h2>{name}<b>{list.length}</b></h2>
          {show.map(j => <article key={j.id} draggable onDragStart={e => { e.dataTransfer.effectAllowed = 'move'; e.dataTransfer.setData('text/plain', j.title); setHeld(j); }} onDragEnd={() => { setHeld(undefined); setOver(''); }}>
            <button className="link title" onClick={() => go('job/' + j.id)}>{j.title}</button><div className="soft">{j.company}</div><div className={/^No reply/.test(said(j)) ? 'hot' : 'soft'}>{said(j)}</div><StatusPick j={j} /></article>)}
          {list.length > show.length && <button className="quiet" onClick={() => setMore([...more, name])}>Show {list.length - show.length} more</button>}
          {!list.length && <p className="soft">{none}</p>}
        </section>); })}</div>}
      {!!done.length && <Card title={`Closed, ${done.length}`} side={<button className="link see" onClick={() => setClosed(!closed)}>{closed ? 'Hide' : 'Show'}</button>}>{closed && <ul className="rows">{done.map(j => <li key={j.id}><Row mark={<Badge name={j.company} />} title={j.title} sub={`${j.company}, ${STATUS[j.status].toLowerCase()}`} open={() => go('job/' + j.id)} /></li>)}</ul>}</Card>}
      {adding && <AddJob onClose={() => setAdding(false)} />}
    </Page>
  );
}

function AddJob({ onClose }: { onClose: () => void }) {
  const { state } = useShell();
  const [run, busy] = useAction(), check = useDuplicateCheck(), today = iso(new Date()).slice(0, 10);
  return (
    <Dialog title="Add an application" onClose={onClose}>
      <form className="stack" onSubmit={async e => { const v = values(e); let added: unknown = null; if (await run(async () => added = await check(force => post('/jobs', { ...v, force: String(force) })), 'Added') && added) onClose(); }}>
        <div className="grid"><Field label="Company"><input name="company" required autoFocus /></Field><Field label="Job title"><input name="title" required /></Field>
          <Field label="Where you applied"><select name="channel" defaultValue="linkedin">{state.channels.map(c => <option key={c} value={c}>{CHANNEL[c]}</option>)}</select></Field><Field label="Date applied"><input name="applied_on" type="date" defaultValue={today} max={today} /></Field></div>
        <Field label="Status"><select name="status" defaultValue="applied">{state.statuses.filter(s => s !== 'new').map(s => <option key={s} value={s}>{STATUS[s]}</option>)}</select></Field>
        <Field label="Link (optional)"><input name="url" type="url" placeholder="https://" /></Field><Field label="Notes (optional)"><textarea name="notes" rows={2} /></Field>
        <div><button className="main" disabled={busy}>Add application</button></div>
      </form>
    </Dialog>
  );
}
