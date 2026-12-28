import { useEffect, useState } from 'react';
import { ExternalLink } from 'lucide-react';
import { post } from '../../shared/api';
import { safeUrl, STATUS } from '../../shared/format';
import { useAction, useDuplicateCheck, useShell } from '../../shared/shell';
import { type FullJob, type Job } from '../../shared/types';
import { Card, Empty, SearchBox } from '../../shared/ui';

export function useMark() {
  const check = useDuplicateCheck();
  return (id: number, body: { status: string; notes?: string; channel?: string }) => check(force => post<Job>('/jobs/' + id, { ...body, force }));
}

export function useSearch() {
  const [text, setText] = useState(''), [q, setQ] = useState('');
  useEffect(() => { const t = setTimeout(() => setQ(text), 200); return () => clearTimeout(t); }, [text]);
  return [q, <SearchBox key="search" label="Search these jobs" value={text} onChange={setText} />] as const;
}

export const place = (l?: string | null) => l?.split(/;/).slice(0, 2).join(' or ') ?? '';

export function SaveButton({ job }: { job: Job }) {
  const [run, busy] = useAction(), mark = useMark(), saved = job.status === 'saved';
  return <button className={saved ? 'on-gold' : ''} disabled={busy} onClick={() => run(() => mark(job.id, { status: saved ? 'new' : 'saved' }), saved ? undefined : 'Saved. It waits under To apply.')}>{saved ? 'Saved' : 'Save'}</button>;
}

export function Start() {
  const { state } = useShell();
  const [run, busy] = useAction();
  return <Empty title="Start with some companies" action={<button className="main" disabled={busy || state.progress.busy} onClick={() => run(() => post('/boards', { starter: true }))}>Use the starter list</button>}>jobHunt reads the job lists that companies publish themselves. Begin with about 60 tech companies, or add your own under Companies.</Empty>;
}

export const external = (j: FullJob) => safeUrl(j.url) && <a className="button" href={safeUrl(j.url)} target="_blank" rel="noopener noreferrer"><ExternalLink size={16} />Open job page</a>;

export function StatusPick({ j }: { j: Job }) {
  const { state } = useShell(), [run] = useAction(), mark = useMark();
  return <select aria-label={`Status of ${j.title}`} value={j.status} onChange={e => { const status = e.target.value; run(() => mark(j.id, { status }), `${j.company}: ${STATUS[status]}`); }}>{state.statuses.map(s => <option key={s} value={s}>{STATUS[s]}</option>)}</select>;
}

export function Notes({ j }: { j: Job }) {
  const [text, setText] = useState(j.notes ?? ''), [run, busy] = useAction(), mark = useMark();
  return <Card title="Notes"><textarea aria-label="Notes" rows={4} value={text} placeholder="Referral, salary, who you spoke to" onChange={e => setText(e.target.value)} />{text !== (j.notes ?? '') && <div style={{ marginTop: 10 }}><button disabled={busy} onClick={() => run(() => mark(j.id, { status: j.status === 'skipped' ? 'saved' : j.status, notes: text }), 'Notes saved')}>Save notes</button></div>}</Card>;
}
