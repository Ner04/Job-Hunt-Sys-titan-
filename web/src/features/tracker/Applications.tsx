import { useState } from 'react';
import { Plus, Upload } from 'lucide-react';
import { api, post } from '../../shared/api';
import { cap, CHANNEL, iso, STATUS, when } from '../../shared/format';
import { useAction, useData, useDuplicateCheck, useShell } from '../../shared/shell';
import { type Job } from '../../shared/types';
import { Badge, Card, Dialog, Field, Page, Row, values } from '../../shared/ui';
import { StatusPick, useMark, useSearch } from '../jobs/parts';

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
      <Likely />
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

type Chance = { id: number; company: string; title: string; status: string; chance: 'Strong' | 'Fair' | 'Low'; why: string };

function Likely() {
  const { go } = useShell(), [all] = useData<Chance[]>('/likely');
  if (!all || all.length < 2) return null;
  return <Card title="Most likely to call you"><ul className="rows">{all.slice(0, 5).map(j => <li key={j.id}><Row mark={<Badge name={j.company} />} title={j.title} sub={j.company} open={() => go('job/' + j.id)}><div style={{ fontSize: 14.5, marginTop: 2 }}>{cap(j.why)}</div></Row><span className={'chip' + (j.chance === 'Strong' ? ' good' : j.chance === 'Fair' ? '' : ' plain')}>{j.chance}</span></li>)}</ul>
    <p className="soft" style={{ marginTop: 12 }}>A rough order from your match, how you applied and how long ago. Not a promise.</p></Card>;
}
