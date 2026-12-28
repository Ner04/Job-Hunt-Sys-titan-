import { post } from '../../shared/api';
import { CHANNEL, day, iso, plural } from '../../shared/format';
import { useAction, useData, useShell } from '../../shared/shell';
import { type Job } from '../../shared/types';
import { Card, Empty, Page, Row } from '../../shared/ui';

export function Insights() {
  const { go } = useShell();
  const [d] = useData<{ channels: { channel: string; sent: number; answered: number; positive: number }[]; weeks: { week: string; n: number }[]; silent: Job[]; far: Record<string, number> }>('/insights');
  const [run, busy] = useAction();
  if (!d) return null;
  const total = d.far.Applied, by = [...d.channels].sort((a, b) => b.answered / b.sent - a.answered / a.sent), top = by[0], low = by[by.length - 1];
  if (!total) return <Page title="What works"><Empty title="Not enough to go on yet">Once you have tracked some applications, you will see which places get you replies.</Empty></Page>;
  const bar = (label: string, n: number, of: number, side: string) => <div key={label}><div className="row apart near"><b>{label}</b><span className="soft">{side}</span></div><div className="bar" style={{ marginTop: 6 }}><i style={{ width: `${100 * n / Math.max(1, of)}%` }} /></div></div>;
  const max = Math.max(1, ...d.weeks.map(w => w.n));
  return (
    <Page title="What works" sub={`From ${plural(total, 'application')}`}>
      {by.length > 1 && top.answered > 0 && <Card warm><h2>{CHANNEL[top.channel]} got you a reply {top.answered} {top.answered === 1 ? 'time' : 'times'} out of {top.sent}. {CHANNEL[low.channel]} got you {low.answered} out of {low.sent}.</h2>{total < 100 && <p className="soft" style={{ marginTop: 6 }}>These are small numbers, so treat them as a hint.</p>}</Card>}
      <div className="two">
        <div className="stack"><Card title="Replies by where you applied"><div className="stack tight">{by.map(c => bar(CHANNEL[c.channel], c.answered, c.sent, `${c.answered} of ${c.sent}, ${Math.round(100 * c.answered / c.sent)}%`))}</div></Card>
          <Card title="Applications each week"><div className="stack tight">{d.weeks.map(w => bar(day(w.week), w.n, max, String(w.n)))}</div></Card></div>
        <div className="stack"><Card title="How far they got"><div className="stack tight">{Object.entries(d.far).map(([k, n]) => bar(k, n, total, String(n)))}</div></Card>
          <Card title="No reply in 14 days">{!d.silent.length && <p className="soft">Nobody has gone quiet.</p>}<ul className="rows">{d.silent.slice(0, 5).map(j => <li key={j.id}><Row title={j.title} sub={`${j.company}, ${day(j.applied_on)}`} open={() => go('job/' + j.id)} />
            <button disabled={busy} onClick={() => run(() => post('/tasks', { title: `Follow up with ${j.company}`, kind: 'followup', job: j.id, due: iso(new Date(Date.now() + 864e5)).slice(0, 10) + 'T10:00' }), 'Reminder set for tomorrow, 10 am')}>Remind me</button></li>)}</ul>{d.silent.length > 5 && <p className="soft">And {d.silent.length - 5} more.</p>}</Card></div>
      </div>
    </Page>
  );
}
