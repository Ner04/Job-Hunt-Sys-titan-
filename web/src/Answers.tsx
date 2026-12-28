import { useState } from 'react';
import { Check, FileText, Plus } from 'lucide-react';
import { api, plural, post, type Answer, type Settings } from './api';
import { AnswerBox } from './Chat';
import { Card, CheckBox, Dialog, Empty, Field, Page, useAction, useData, useShell, values } from './ui';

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

type Saved = { id: number; q: string; a: string; used: number; key: string };
export function SavedAnswers() {
  const [list, again] = useData<Saved[]>('/answers');
  const [s, reload] = useData<Settings>('/settings');
  const [adding, setAdding] = useState(false);
  const [run, busy] = useAction();
  if (!list || !s) return null;
  const flip = (k: 'askPay' | 'askPersonal' | 'askLong') => (on: boolean) => run(() => api('PUT', '/settings', { ...s, [k]: on })).then(reload);
  return (
    <Page title="Saved answers" back={['Profile', 'profile']} sub="Used to fill in forms, so you are asked only once." actions={<button className="main" onClick={() => setAdding(true)}><Plus size={16} />Add an answer</button>}>
      {list.length ? <Card><ul className="rows">{list.map(x => <li key={x.id + x.a}><div className="grow"><b>{x.q}</b><div className="soft">{s.askPay && x.key.endsWith(' salary') ? 'Always asks you before it is sent' : x.used ? `Used ${plural(x.used, 'time')}` : 'Not used yet'}</div></div>
        <div className="grow"><textarea aria-label={x.q} rows={1} style={{ minHeight: 48 }} defaultValue={x.a} onBlur={e => { const v = e.target.value.trim(); if (v && v !== x.a) run(() => post('/answers', { q: x.q, a: v }), 'Saved'); }} /></div>
        <button className="quiet" disabled={busy} onClick={() => run(() => api('DELETE', '/answers/' + x.id)).then(again)}>Remove</button></li>)}</ul></Card> : <Empty title="No answers yet">When a form asks something that is not in your profile, your answer is kept here for next time.</Empty>}
      <Card title="Always ask me first"><CheckBox label="Current and expected salary" on={s.askPay} onFlip={flip('askPay')} /><CheckBox label="Gender, disability and other personal questions" hint="These are never saved." on={s.askPersonal} onFlip={flip('askPersonal')} /><CheckBox label="Long written answers" on={s.askLong} onFlip={flip('askLong')} /></Card>
      {adding && <Dialog title="Add an answer" onClose={() => setAdding(false)}><form className="stack" onSubmit={async e => { const v = values(e); if (await run(() => post('/answers', v), 'Saved')) setAdding(false); }}>
        <Field label="Question"><input name="q" required maxLength={1000} autoFocus placeholder="What is your notice period?" /></Field><Field label="Your answer"><textarea name="a" rows={2} required maxLength={5000} /></Field><div><button className="main" disabled={busy}>Save answer</button></div></form></Dialog>}
    </Page>
  );
}
