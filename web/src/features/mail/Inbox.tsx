import { useState } from 'react';
import { post } from '../../shared/api';
import { plural, STATUS, time, when } from '../../shared/format';
import { useAction, useData, useShell } from '../../shared/shell';
import { type Mail } from '../../shared/types';
import { Badge, Card, Empty, Page, Row, Tabs } from '../../shared/ui';

export const KIND: Record<string, string> = { applied: 'Application received', linkedin: 'LinkedIn message', reply: 'Reply', assessment: 'Test link', interview: 'Interview invitation', offer: 'Offer', rejected: 'Rejection', unfinished: 'Unfinished application', check: 'Invite or marketing?' };

const LOOK: Record<string, string> = { interview: ' good', offer: ' good', assessment: '', rejected: ' hot' };

const GROUPS: [string, (m: Mail) => boolean][] = [['All', () => true], ['Interviews', m => ['interview', 'offer'].includes(m.kind)], ['Tests', m => ['assessment', 'unfinished'].includes(m.kind)], ['Messages', m => ['reply', 'linkedin', 'check'].includes(m.kind)], ['Received', m => m.kind === 'applied'], ['Rejections', m => m.kind === 'rejected']];

export function Inbox() {
  const { state, go, toast } = useShell(), g = state.gmail;
  const [mail] = useData<Mail[]>('/inbox');
  const [tab, setTab] = useState(0);
  const [run, busy] = useAction();
  if (!g.email) return <Page title="Inbox"><Empty title="Connect Gmail to see replies" action={<button className="main" onClick={() => go('settings')}>Connect Gmail</button>}>jobHunt picks out confirmations, replies, invites and rejections. It reads only, and what it finds stays on this computer.</Empty></Page>;
  const addable = mail?.filter(m => m.kind === 'applied' && m.channel !== 'naukri' && !m.tracked).length ?? 0, groups = GROUPS.map(([name, is]) => [name, mail?.filter(is) ?? []] as const), shown = groups[tab][1];
  const act = (m: Mail, action: string, done: string) => run(() => post('/inbox/' + m.id, { action }), done);
  return (
    <Page title="Inbox" sub={g.busy ? 'Reading Gmail' : g.last ? `Job emails from Gmail, checked ${when(g.last)}, ${time(g.last)}` : 'Not checked yet'} actions={<>
      {addable > 1 && <button disabled={busy} onClick={() => run(async () => { const r = await post<{ added: number }>('/inbox'); toast(`${plural(r.added, 'application')} added`); })}>Add all {addable} applications</button>}<button className="main" disabled={g.busy || busy} onClick={() => run(() => post('/gmail/sync'))}>Check now</button></>}>
      {g.error && <p className="news bad">{g.error}</p>}
      {!!mail?.length && <Tabs label="Which emails" at={tab} onPick={setTab} names={groups.map(([n, l]) => l.length && n !== 'All' ? `${n}, ${l.length}` : n)} />}
      {mail && !shown.length && <Empty title={g.busy ? 'Reading the last two weeks' : 'All caught up'}>{g.busy ? 'This can take a minute the first time.' : 'New job emails will appear here.'}</Empty>}
      {!!shown.length && <Card><ul className="rows">{shown.map(m => (
        <li key={m.id}><Row mark={<Badge name={m.who} />} title={m.kind === 'linkedin' && !m.title ? plural(m.n, 'new message') : m.title || m.subject} sub={`${m.who}, ${when(m.at)}, ${time(m.at)}`} /><span className={'chip' + (LOOK[m.kind] ?? ' plain')}>{KIND[m.kind]}</span>
          <div className="row near">{m.job && <button disabled={busy} onClick={() => act(m, 'accept', `Marked as ${STATUS[m.kind]}`).then(ok => { if (ok && m.kind === 'interview') go(`job/${m.job!.id}/interview`); })}>{m.kind === 'interview' ? 'Prepare' : `Mark ${m.job.company} as ${STATUS[m.kind].toLowerCase()}`}</button>}
            {m.kind === 'applied' && m.channel !== 'naukri' && (m.tracked ? <span className="soft">Already tracked</span> : <button disabled={busy} onClick={() => act(m, 'accept', 'Added to Applications')}>Add to Applications</button>)}
            <button className="quiet" disabled={busy} onClick={() => act(m, 'dismiss', 'Cleared')}>Clear</button></div></li>))}</ul></Card>}
      <p className="soft">jobHunt only reads your email. It never deletes or answers anything.</p>
    </Page>
  );
}
