import { useState } from 'react';
import { Plus, Trash2 } from 'lucide-react';
import { api, post } from '../../shared/api';
import { day, iso, time, until, when } from '../../shared/format';
import { useAction, useData } from '../../shared/shell';
import { type Task } from '../../shared/types';
import { Card, Dialog, Empty, Field, Page, Tick, values } from '../../shared/ui';

export const urgent = (t: Task) => !!t.due && new Date(t.due).getTime() - Date.now() < 864e5;

export const dueText = (t: Task) => t.due ? `Due ${when(t.due)}, ${time(t.due)}` : 'No date yet';

export function AddTask({ date, job, title, kind, onClose }: { date: string; job?: number; title?: string; kind?: string; onClose: () => void }) {
  const [run, busy] = useAction();
  return (
    <Dialog title="Add a reminder" onClose={onClose}>
      <form className="stack" onSubmit={async e => { const v = values(e); if (await run(() => post('/tasks', { title: v.title, kind: v.kind, job, due: v.date ? `${v.date}T${v.time || '18:00'}` : null }), 'Reminder added')) onClose(); }}>
        <Field label="What do you need to do?"><input name="title" required maxLength={200} autoFocus defaultValue={title} placeholder="Send Priya the referral" /></Field>
        <Field label="Type"><select name="kind" defaultValue={kind ?? 'promise'}><option value="promise">Something I promised</option><option value="assessment">Assessment</option><option value="interview">Interview</option><option value="followup">Follow up</option><option value="other">Other</option></select></Field>
        <div className="grid"><Field label="Date"><input name="date" type="date" defaultValue={date} /></Field><Field label="Time"><input name="time" type="time" defaultValue="18:00" /></Field></div>
        <div><button className="main" disabled={busy}>Add reminder</button></div>
      </form>
    </Dialog>
  );
}

export function Reminders() {
  const [tasks] = useData<Task[]>('/tasks');
  const [adding, setAdding] = useState(false);
  const [run] = useAction();
  const now = new Date(), end = new Date().setHours(23, 59, 59), open = tasks?.filter(t => !t.done) ?? [], due = (t: Task) => new Date(t.due!).getTime();
  const days = Array.from({ length: 7 }, (_, i) => iso(new Date(now.getFullYear(), now.getMonth(), now.getDate() + i, 12)).slice(0, 10));
  const groups: [string, Task[]][] = [['Past due', open.filter(t => t.due && due(t) < +now)], ['Today', open.filter(t => t.due && due(t) >= +now && due(t) <= end)], ['Later this week', open.filter(t => t.due && due(t) > end && due(t) <= end + 6048e5)],
    ['After that', open.filter(t => t.due && due(t) > end + 6048e5)], ['No date yet', open.filter(t => !t.due)], ['Done', tasks?.filter(t => t.done) ?? []]];
  return (
    <Page title="Reminders" sub={`${open.length} to do`} actions={<button className="main" onClick={() => setAdding(true)}><Plus size={16} />Add a reminder</button>}>
      <Card title="The next seven days"><div className="week">{days.map((d, i) => <div key={d} className={i ? '' : 'now'}><h3>{day(d, { weekday: 'short' })}<b>{+d.slice(8)}</b></h3>{open.filter(t => t.due?.startsWith(d)).map(t => <span key={t.id}>{t.title}</span>)}</div>)}</div></Card>
      {tasks && !tasks.length && <Empty title="Nothing to remember">Deadlines found in your Gmail appear here by themselves. Add anything you promised someone.</Empty>}
      {groups.map(([name, list]) => !!list.length && <Card key={name} title={name}><ul className="rows">{list.map(t => (
        <li key={t.id} className={t.done ? 'finished' : ''}><Tick on={!!t.done} label={`Done: ${t.title}`} onFlip={() => run(() => post('/tasks/' + t.id, { done: !t.done }))} />
          <div className="grow"><b>{t.title}</b>{!t.done && <div className={t.due && !urgent(t) ? 'soft' : 'hot'}>{t.due ? `${dueText(t)}, ${until(t.due)}` : 'No deadline found. Check the email and set one.'}</div>}{t.subject && <div className="soft">From {t.addr}: {t.subject}</div>}</div>
          {!t.done && <input type="datetime-local" style={{ width: 215 }} aria-label={`Due date of ${t.title}`} key={t.due} defaultValue={t.due?.slice(0, 16) ?? ''} onBlur={e => { const v = e.target.value; if (v !== (t.due?.slice(0, 16) ?? '')) run(() => post('/tasks/' + t.id, { due: v || null }), 'Date changed'); }} />}
          <button className="icon" aria-label={`Delete ${t.title}`} onClick={() => run(() => api('DELETE', '/tasks/' + t.id))}><Trash2 size={16} /></button></li>))}</ul></Card>)}
      {adding && <AddTask date={days[0]} onClose={() => setAdding(false)} />}
    </Page>
  );
}
