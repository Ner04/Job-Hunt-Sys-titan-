import { useState } from 'react';
import { CalendarPlus } from 'lucide-react';
import { post } from '../../shared/api';
import { cap, iso, time, until, when } from '../../shared/format';
import { useAction } from '../../shared/shell';
import { type FullJob } from '../../shared/types';
import { Card, Page, Tick } from '../../shared/ui';
import { AddTask } from '../notification/Reminders';

const READY = ['Read the job description again', 'Test your camera and sound', 'Prepare two questions to ask', 'Keep your resume open'];

function calendar(j: FullJob, due: string) {
  const at = (d: Date) => d.toISOString().replace(/[-:]|\.\d+/g, ''), start = new Date(due), safe = (t: string) => t.replace(/[\\;,]/g, '\\$&').replace(/\n/g, '\\n');
  const text = ['BEGIN:VCALENDAR', 'VERSION:2.0', 'PRODID:-//jobHunt//EN', 'BEGIN:VEVENT', `UID:jobhunt-${j.id}-${at(start)}`, `DTSTAMP:${at(new Date())}`, `DTSTART:${at(start)}`, `DTEND:${at(new Date(+start + 36e5))}`, `SUMMARY:${safe(`Interview with ${j.company}`)}`, `DESCRIPTION:${safe(j.title)}`, 'END:VEVENT', 'END:VCALENDAR'].join('\r\n');
  const url = URL.createObjectURL(new Blob([text], { type: 'text/calendar' }));
  Object.assign(document.createElement('a'), { href: url, download: 'interview.ics' }).click(); setTimeout(() => URL.revokeObjectURL(url), 1000);
}

export function InterviewPage({ j }: { j: FullJob }) {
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
