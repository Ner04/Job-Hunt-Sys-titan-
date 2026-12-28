import { useState } from 'react';
import { FileText } from 'lucide-react';
import { post } from '../../shared/api';
import { CHANNEL, day, iso, STATUS, time } from '../../shared/format';
import { useAction, useShell } from '../../shared/shell';
import { type FullJob } from '../../shared/types';
import { Card, Field, Page } from '../../shared/ui';
import { external, Notes, place, StatusPick, useMark } from '../jobs/parts';
import { useProfile } from '../profile/ProfilePage';

const NEXT: Record<string, string> = { applied: 'assessment', assessment: 'interview', interview: 'offer' };

export function ApplicationPage({ j }: { j: FullJob }) {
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
