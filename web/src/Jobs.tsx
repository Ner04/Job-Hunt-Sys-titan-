import { useEffect, useState } from 'react';
import { Columns3, ExternalLink, List, Plus, Search, Upload } from 'lucide-react';
import { api, CHANNEL, day, FIT, get, iso, plural, post, safeUrl, STATUS, type Job } from './api';
import { Badge } from './Metro';
import { Dialog, Empty, Field, Page, useAction, useData, useDuplicateCheck, useShell, values } from './ui';

export const Fit = ({ job }: { job: Job }) => <span className={'fit ' + job.fit}>{FIT[job.fit]}</span>;

function useMark() {
  const check = useDuplicateCheck();
  return (id: number, body: { status: string; notes?: string; channel?: string }) => check(force => post<Job>('/jobs/' + id, { ...body, force }));
}
function useSearch() {
  const [text, setText] = useState(''), [q, setQ] = useState('');
  useEffect(() => { const t = setTimeout(() => setQ(text), 200); return () => clearTimeout(t); }, [text]);
  return [q, <label className="search" key="search"><Search size={16} /><input type="search" aria-label="Search jobs" placeholder="Company, title or city" value={text} onChange={e => setText(e.target.value)} /></label>] as const;
}
function Pick({ value, options, label, onPick }: { value: string; options: [string, string][]; label: string; onPick: (v: string) => void }) {
  return <select aria-label={label} value={value} onChange={e => onPick(e.target.value)}>{options.map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select>;
}

export function Matches() {
  const { state, openJob } = useShell();
  const [skipped, setSkipped] = useState(false);
  const [q, box] = useSearch();
  const [jobs] = useData<Job[]>(`/jobs?view=${skipped ? 'skipped' : 'matches'}&q=${encodeURIComponent(q)}`);
  const [run, busy] = useAction();
  const mark = useMark();
  if (!state.boards) return <Page title="Matches"><Start /></Page>;
  return (
    <Page title="Matches" sub="Best skill match first. Long shots ask for well over your experience." actions={box}>
      <div className="tabs" role="group" aria-label="Which jobs">
        <button aria-pressed={!skipped} onClick={() => setSkipped(false)}>For you <b>{state.status.new ?? 0}</b></button>
        <button aria-pressed={skipped} onClick={() => setSkipped(true)}>Skipped <b>{state.status.skipped ?? 0}</b></button>
      </div>
      {jobs && !jobs.length && <Empty title={q ? 'No results' : skipped ? 'Nothing skipped' : 'No matches right now'}>{q ? `Nothing here matches "${q}".` : skipped ? 'Jobs that fail your rules are listed here with the reason.' : 'Add more companies, or relax your rules in Settings.'}</Empty>}
      {!!jobs?.length && <ul className="rows">{jobs.map(j => (
        <li key={j.id}>
          <Badge name={j.company} />
          <div className="grow">
            <button className="title" onClick={() => openJob(j.id)}>{j.title}</button>
            <div className="meta">{[j.company, j.location, j.min_years != null && `${j.min_years}+ years`, j.posted && 'Posted ' + day(j.posted)].filter(Boolean).join(' · ')}</div>
            {skipped ? <div className="why">{j.reason}</div> : <div className="chips"><Fit job={j} />{!!j.reposted && <span className="fit unknown">Reposted</span>}</div>}
          </div>
          <div className="acts">
            <button disabled={busy} onClick={() => run(() => mark(j.id, { status: 'saved' }), 'Saved to Applications')}>{skipped ? 'Save anyway' : 'Save'}</button>
            {!skipped && <button className="quiet" disabled={busy} onClick={() => run(() => mark(j.id, { status: 'ignored' }), 'Hidden')}>Not interested</button>}
          </div>
        </li>))}</ul>}
      {jobs?.length === 300 && <p className="soft">Showing the first 300. Search to narrow the list.</p>}
    </Page>
  );
}

export function Start() {
  const { state } = useShell();
  const [run, busy] = useAction();
  return <Empty title="Start with some companies" action={<button className="main" disabled={busy || state.progress.busy} onClick={() => run(() => post('/boards', { starter: true }))}>Use the starter list</button>}>
    jobHunt reads the job lists that companies publish themselves. Begin with about 60 tech companies, or add your own under Companies.</Empty>;
}

const STAGES: [string, string[]][] = [['All', []], ['To apply', ['saved', 'draft']], ['Applied', ['applied']], ['In progress', ['assessment', 'interview']], ['Offers', ['offer']], ['Closed', ['rejected', 'ignored']]];

const BOARD: [string, string, string[]][] = [['To apply', 'saved', ['saved', 'draft']], ['Applied', 'applied', ['applied']], ['Assessment', 'assessment', ['assessment']], ['Interview', 'interview', ['interview']], ['Offer', 'offer', ['offer']], ['Closed', 'rejected', ['rejected', 'ignored']]];

/** Drag a card to another stop, or use its menu. */
function Board({ jobs, onMove }: { jobs: Job[]; onMove: (j: Job, status: string) => void }) {
  const { state, openJob } = useShell();
  const [held, setHeld] = useState<Job>(), [over, setOver] = useState('');
  return (
    <div className="board">{BOARD.map(([name, to, has], i) => { const list = jobs.filter(j => has.includes(j.status)); return (
      <section key={name} aria-label={name} className={`col c${i}` + (over === name && held && !has.includes(held.status) ? ' over' : '')}
        onDragOver={e => { if (held) { e.preventDefault(); setOver(name); } }} onDrop={e => { e.preventDefault(); if (held && !has.includes(held.status)) onMove(held, to); setHeld(undefined); setOver(''); }}>
        <h2><i aria-hidden />{name}<b>{list.length}</b></h2>
        {list.slice(0, 40).map(j => (
          <article key={j.id} draggable className={held === j ? 'held' : ''} onDragStart={e => { e.dataTransfer.effectAllowed = 'move'; e.dataTransfer.setData('text/plain', j.title); setHeld(j); }} onDragEnd={() => { setHeld(undefined); setOver(''); }}>
            <div className="who"><Badge name={j.company} small /><span>{j.company}</span></div>
            <button className="title" onClick={() => openJob(j.id)}>{j.title}</button>
            <div className="meta">{[j.applied_on ? day(j.applied_on) : STATUS[j.status], j.channel && CHANNEL[j.channel]].filter(Boolean).join(', ')}</div>
            <Pick label={`Status of ${j.title}`} value={j.status} options={state.statuses.map(s => [s, STATUS[s]])} onPick={s => onMove(j, s)} />
          </article>))}
        {list.length > 40 && <p className="meta">And {list.length - 40} more in the list view</p>}
        {!list.length && <p className="meta none">{i ? 'Drop a card here' : 'Save a match to start'}</p>}
      </section>); })}</div>
  );
}

export function Applications() {
  const [board, setBoard] = useState(() => { try { return localStorage.getItem('view') !== 'list'; } catch { return true; } });
  const view = (b: boolean) => { setBoard(b); try { localStorage.setItem('view', b ? 'board' : 'list'); } catch { /* only a preference */ } };
  const { state, openJob, toast } = useShell();
  const [stage, setStage] = useState(0);
  const [adding, setAdding] = useState(false);
  const [q, box] = useSearch();
  const [jobs] = useData<Job[]>(`/jobs?view=tracker&q=${encodeURIComponent(q)}`);
  const [run] = useAction();
  const mark = useMark();
  const shown = jobs?.filter(j => !stage || STAGES[stage][1].includes(j.status));
  const importCsv = (f?: File) => f && run(async () => {
    const r = await api<{ added: number; already: number; problems: string[] }>('POST', '/import', await f.text());
    toast(`${r.added} added, ${r.already} already there.` + (r.problems.length ? ` Not added: ${r.problems.slice(0, 3).join(' ')}` : ''));
  });
  return (
    <Page title="Applications" sub={`${plural(state.appliedWeek, 'application')} in the last 7 days`} actions={<>{box}
      <label className="button"><Upload size={16} /> Import CSV<input type="file" accept=".csv,text/csv" onChange={e => { importCsv(e.target.files?.[0]); e.target.value = ''; }} /></label>
      <button className="main" onClick={() => setAdding(true)}><Plus size={16} /> Add</button></>}>
      <div className="tabs"><button aria-pressed={board} onClick={() => view(true)}><Columns3 size={16} /> Board</button><button aria-pressed={!board} onClick={() => view(false)}><List size={16} /> List</button></div>
      {board && !!jobs?.length && <Board jobs={jobs} onMove={(j, status) => run(() => mark(j.id, { status }), `${j.company}: ${STATUS[status]}`)} />}
      {!board && <div className="tabs" role="group" aria-label="Stage">{STAGES.map(([name, s], i) => <button key={name} aria-pressed={stage === i} onClick={() => setStage(i)}>{name} <b>{(s.length ? s : state.statuses.filter(x => x !== 'new')).reduce((n, k) => n + (state.status[k] ?? 0), 0)}</b></button>)}</div>}
      {shown && !(board ? jobs : shown)?.length && <Empty title={q ? 'No results' : 'Nothing here yet'}>{q ? `Nothing here matches "${q}".` : 'Save a match, add an application you made elsewhere, or import a CSV with the columns company, title and applied_on.'}</Empty>}
      {!board && !!shown?.length && <ul className="rows">{shown.map(j => (
        <li key={j.id}>
          <Badge name={j.company} />
          <div className="grow"><button className="title" onClick={() => openJob(j.id)}>{j.title}</button>
            <div className="meta">{[j.company, j.applied_on && 'Applied ' + day(j.applied_on), j.channel && CHANNEL[j.channel], !j.is_open && 'Listing closed'].filter(Boolean).join(' · ')}</div></div>
          <Pick label={`Status of ${j.title}`} value={j.status} options={state.statuses.map(s => [s, STATUS[s]])} onPick={status => run(() => mark(j.id, { status }))} />
        </li>))}</ul>}
      {adding && <AddJob onClose={() => setAdding(false)} />}
    </Page>
  );
}

function AddJob({ onClose }: { onClose: () => void }) {
  const { state } = useShell();
  const [run, busy] = useAction();
  const check = useDuplicateCheck();
  const today = iso(new Date()).slice(0, 10);
  return (
    <Dialog title="Add an application" onClose={onClose}>
      <form className="stack" onSubmit={async e => { const v = values(e); let added: unknown = null; if (await run(async () => added = await check(force => post('/jobs', { ...v, force: String(force) })), 'Added') && added) onClose(); }}>
        <div className="two"><Field label="Company"><input name="company" required autoFocus /></Field><Field label="Job title"><input name="title" required /></Field></div>
        <div className="two">
          <Field label="Where you applied"><select name="channel" defaultValue="linkedin">{state.channels.map(c => <option key={c} value={c}>{CHANNEL[c]}</option>)}</select></Field>
          <Field label="Date applied"><input name="applied_on" type="date" defaultValue={today} max={today} /></Field>
        </div>
        <Field label="Status"><select name="status" defaultValue="applied">{state.statuses.filter(s => s !== 'new').map(s => <option key={s} value={s}>{STATUS[s]}</option>)}</select></Field>
        <Field label="Link (optional)"><input name="url" type="url" placeholder="https://" /></Field>
        <Field label="Notes (optional)"><textarea name="notes" rows={2} /></Field>
        <div><button className="main" disabled={busy}>Add application</button></div>
      </form>
    </Dialog>
  );
}

export function JobDialog({ id, onClose }: { id: number; onClose: () => void }) {
  const { state, version, toast } = useShell();
  const [job, setJob] = useState<Job>();
  const [notes, setNotes] = useState('');
  const [run, busy] = useAction();
  const mark = useMark();
  useEffect(() => { get<Job>('/jobs/' + id).then(setJob, e => { toast(e.message); onClose(); }); }, [id, version]);
  useEffect(() => setNotes(job?.notes ?? ''), [job?.id, job?.notes]);
  if (!job) return null;
  const tracked = job.status !== 'skipped', status = tracked ? job.status : 'saved', open = ['new', 'skipped', 'saved', 'draft'].includes(job.status);
  return (
    <Dialog side title={job.title} onClose={onClose}>
      <div className="who big"><Badge name={job.company} /><b>{job.company}</b></div>
      <p className="meta">{[job.location, job.min_years != null && `${job.min_years}+ years`, job.posted && 'Posted ' + day(job.posted)].filter(Boolean).join(' · ')}</p>
      {job.source !== 'manual' && <div className="chips"><Fit job={job} /></div>}
      {job.reason && <p className="why">Skipped: {job.reason}</p>}
      <div className="acts top-gap">
        {safeUrl(job.url) && <a className="button" href={safeUrl(job.url)} target="_blank" rel="noopener noreferrer"><ExternalLink size={16} /> Open job page</a>}
        {open && <button className="main" disabled={busy} onClick={() => run(() => mark(id, { status: 'applied', notes }), 'Marked as applied')}>I applied</button>}
      </div>
      {tracked && <div className="two top-gap">
        <Field label="Status"><Pick label="Status" value={job.status} options={state.statuses.map(s => [s, STATUS[s]])} onPick={s => run(() => mark(id, { status: s }))} /></Field>
        <Field label="Where you applied"><Pick label="Where you applied" value={job.channel ?? 'company'} options={state.channels.map(c => [c, CHANNEL[c]])} onPick={channel => run(() => mark(id, { status, channel }))} /></Field>
      </div>}
      <div className="top-gap"><Field label="Notes"><textarea rows={3} value={notes} placeholder="Referral, salary, who you spoke to" onChange={e => setNotes(e.target.value)} /></Field>
        {notes !== (job.notes ?? '') && <button className="top-gap" disabled={busy} onClick={() => run(() => mark(id, { status, notes }), 'Notes saved')}>Save notes</button>}</div>
      {!!job.history?.length && <><h3>History</h3>{job.history.map((h, i) => <div className="meta" key={i}>{day(h.at)}: {STATUS[h.status]}</div>)}</>}
      {job.description && <><h3>Description</h3><div className="desc">{job.description}</div></>}
    </Dialog>
  );
}
