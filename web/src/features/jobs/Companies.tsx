import { useState } from 'react';
import { Plus } from 'lucide-react';
import { api, get, post } from '../../shared/api';
import { cap, plural } from '../../shared/format';
import { useAction, useData, useShell } from '../../shared/shell';
import { type Settings } from '../../shared/types';
import { Badge, Card, Dialog, Empty, Field, Page, Row, SearchBox, Tabs } from '../../shared/ui';
import { Start } from './parts';

type Board = { source: string; board: string; name?: string; type?: string; field?: string; wanted: boolean; jobs: number; matches: number; error: string | null };

export function Companies() {
  const { ask, state } = useShell();
  const [list, again] = useData<Board[]>('/boards');
  const [names, setNames] = useState(''), [adding, setAdding] = useState(false), [q, setQ] = useState(''), [tab, setTab] = useState(0), [all, setAll] = useState(false);
  const [run, busy] = useAction();
  const called = (b: Board) => b.name ?? cap(b.board.replace(/\..*/, '')), is = [() => true, (b: Board) => b.wanted, (b: Board) => !!b.error][tab];
  const found = list?.filter(b => is(b) && called(b).toLowerCase().includes(q.trim().toLowerCase())) ?? [], shown = all || q ? found : found.slice(0, 30), broken = list?.filter(b => b.error).length ?? 0;
  const want = (b: Board) => run(async () => { const s = await get<Settings>('/settings'), n = called(b); await api('PUT', '/settings', { ...s, wanted: b.wanted ? s.wanted.filter(w => ![n, b.board].some(x => x.toLowerCase().replace(/[^\p{L}\p{N}]/gu, '') === w.toLowerCase().replace(/[^\p{L}\p{N}]/gu, ''))) : [...s.wanted, n] }); }).then(again);
  return (
    <Page title="Companies" sub={`${state.boards} checked every day`} actions={<><SearchBox label="Search companies" value={q} onChange={setQ} /><button className="main" onClick={() => setAdding(true)}><Plus size={16} />Add companies</button></>}>
      {list && !list.length && <Start />}
      {!!list?.length && <Tabs label="Which companies" at={tab} onPick={setTab} names={['All', 'Wanted most', ...broken ? [`Could not be read, ${broken}`] : []]} />}
      {!!list?.length && !found.length && <Empty title="No companies here">{q ? `No company matches "${q}".` : 'Mark the companies you want most, and their jobs go to the top of your list.'}</Empty>}
      {!!shown.length && <Card><ul className="rows">{shown.map(b => (
        <li key={b.source + b.board}><Row mark={<Badge name={called(b)} />} title={called(b)} sub={[b.type, b.field, !b.type && (b.source === 'smartrecruiters' ? 'SmartRecruiters' : cap(b.source))].filter(Boolean).join(', ')}>{b.error && <div className="hot">{b.error}</div>}</Row><span className="soft">{plural(b.jobs ?? 0, 'job')}, {plural(b.matches, 'match', 'matches')}</span>
          <button className={b.wanted ? 'on-gold' : ''} aria-pressed={b.wanted} disabled={busy} onClick={() => want(b)}>{b.wanted ? 'Wanted most' : 'Want most'}</button>
          <button className="quiet" disabled={busy} onClick={async () => { if (await ask(`Remove ${called(b)}? Jobs you saved or applied to stay in Applications.`, 'Remove')) run(() => api('DELETE', `/boards?source=${b.source}&board=${encodeURIComponent(b.board)}`)); }}>Remove</button></li>))}</ul></Card>}
      {found.length > shown.length && <div className="row"><span className="soft">Showing {shown.length} of {found.length}</span><button onClick={() => setAll(true)}>Show all</button></div>}
      {adding && <Dialog title="Add companies" onClose={() => setAdding(false)}><form className="stack" onSubmit={async e => { e.preventDefault(); if (await run(async () => { const r = await post<{ started: boolean }>('/boards', { names: names.split(/[\n,]/) }); if (!r.started) throw new Error('A search is already running. Try again when it finishes.'); }, 'Looking for them now')) { setNames(''); setAdding(false); } }}>
        <Field label="Companies, one on each line" hint="Paste a careers link from Greenhouse, Lever, Ashby, SmartRecruiters or Workday. For all but Workday, the name at the end of the link is enough. Names can clash, so check that each one found is the company you meant."><textarea rows={4} required autoFocus value={names} onChange={e => setNames(e.target.value)} placeholder={'mongodb\nhttps://jobs.lever.co/paytm\nhttps://nvidia.wd5.myworkdayjobs.com/NVIDIAExternalCareerSite'} /></Field>
        <div><button className="main" disabled={busy || state.progress.busy}>Find them</button></div></form></Dialog>}
    </Page>
  );
}
