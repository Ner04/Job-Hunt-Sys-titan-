import { useState } from 'react';
import { Check, FileText } from 'lucide-react';
import { plural } from '../../shared/format';
import { useShell } from '../../shared/shell';
import { type Answer } from '../../shared/types';
import { Card, Empty, Page } from '../../shared/ui';
import { AnswerBox } from './AnswerBox';

function Line({ a }: { a: Answer }) {
  const { act } = useShell();
  const [text, setText] = useState<string>(), [busy, setBusy] = useState(false);
  const save = async () => { setBusy(true); if (await act('edit', { name: a.name, text })) setText(undefined); setBusy(false); };
  return <li><div className="grow"><div className="soft">{a.label}</div>{text === undefined ? <b className="pre">{a.value || 'Left empty'}</b> : <div style={{ marginTop: 6 }}><AnswerBox q={a} value={text} onChange={setText} /></div>}</div>
    {a.from === 'Saved' && <span className="soft">Used {plural(a.used, 'time')}</span>}
    {a.kind !== 'file' && (text === undefined ? <button className="quiet" onClick={() => setText(a.value)}>Edit</button> : <button disabled={busy} onClick={save}>{busy ? 'Saving' : 'Done'}</button>)}</li>;
}

/** Everything that would be sent, before it is sent. */
export function CheckAnswers() {
  const { apply: a, act, go, showChat } = useShell();
  const [more, setMore] = useState(false);
  if (a.wait !== 'review' || !a.job) return <Page title="Check the answers" back={['Today', 'today']}><Empty title="Nothing is waiting to be sent" action={<button onClick={() => { showChat(); go('today'); }}>See what jobHunt is doing</button>}>When a form is filled in, every answer appears here before it goes out.</Empty></Page>;
  const of = (from: string) => a.answers.filter(x => x.from === from && x.kind !== 'file'), resume = a.answers.find(x => x.name === 'resume'), mine = of('Profile');
  const decide = async (step: string) => { if (await act(step)) { showChat(); go('today'); } };
  const part = (title: string, list: Answer[]) => !!list.length && <Card title={title}><ul className="rows">{list.map(x => <Line key={x.name} a={x} />)}</ul></Card>;
  return (
    <Page title="Check the answers" back={['Back to applying', 'today']} sub={`${a.job.title} at ${a.job.company}`}>
      <div className="two">
        <div className="stack">
          {part('New this time', of('You'))}
          {!!mine.length && <Card title="From your profile" side={<a className="see" href="#profile">Open profile</a>}><ul className="rows">{(more ? mine : mine.slice(0, 5)).map(x => <Line key={x.name} a={x} />)}</ul>{!more && mine.length > 5 && <button className="quiet" onClick={() => setMore(true)}>Show {mine.length - 5} more</button>}</Card>}
          {part('From your saved answers', of('Saved'))}
          {part('Left empty, because they are optional', of('Empty'))}
        </div>
        <Card title="Ready to send"><div className="stack tight">
          {resume && <div className="row"><FileText size={24} className="gold" /><b className="grow">{resume.value}</b></div>}
          <div className="row"><Check size={24} className="good" /><b className="grow">You have not applied here before</b></div>
          <button className="main start" onClick={() => decide('send')}>Send application</button><button onClick={() => decide('draft')}>Keep as draft</button><p className="soft">Once sent, it cannot be taken back.</p></div></Card>
      </div>
    </Page>
  );
}
