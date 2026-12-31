import { useState } from 'react';
import { Search, TriangleAlert } from 'lucide-react';
import { post } from '../../shared/api';
import { cap, plural, time, when } from '../../shared/format';
import { useAction, useData, useShell } from '../../shared/shell';
import { type Job } from '../../shared/types';
import { Badge, Card, Empty, Fit, Page, Row, Tabs } from '../../shared/ui';
import { place, SaveButton, Start, useMark, useSearch } from './parts';

const about = (j: Job) => [j.company, place(j.location), j.pay ?? 'salary not shown'].filter(Boolean).join(', ');

const why = (j: Job) => [j.match != null && `${j.match}% match`, j.asked ? `${j.have} of ${plural(j.asked, 'skill')}` : '', j.min_years != null && `asks for ${j.min_years}+ years`, j.wanted && 'a company you want', !!j.reposted && 'posted again'].filter(Boolean).join(', ');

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
