import { Play } from 'lucide-react';
import { post } from '../../shared/api';
import { day, plural, time, when } from '../../shared/format';
import { useAction, useData, useShell } from '../../shared/shell';
import { type Job, type Mail, type Task } from '../../shared/types';
import { Badge, Card, Fit, Row, Tick } from '../../shared/ui';
import { StartButton } from '../applying/StartButton';
import { SaveButton, Start } from '../jobs/parts';
import { KIND } from '../mail/Inbox';
import { dueText, urgent } from '../notification/Reminders';

export function Today() {
  const { state, go, start, apply } = useShell();
  const [d] = useData<{ activity: Record<string, number>; tasks: Task[]; matches: Job[] }>('/today');
  const [mail] = useData<Mail[]>('/inbox');
  const [run] = useAction();
  if (!d) return null;
  const now = new Date(), hour = now.getHours(), first = state.user.name.split(' ')[0], open = d.tasks.filter(t => !t.done), s = state.status, a = d.activity, p = state.progress;
  const n = [(s.saved ?? 0) + (s.draft ?? 0), s.applied ?? 0, s.assessment ?? 0, s.interview ?? 0, s.offer ?? 0], far = n.reduce((m, x, i) => x ? i : m, -1), fresh = far < 0 && !s.rejected;
  const soon = open.filter(t => t.kind === 'assessment' && urgent(t)).length, talk = open.find(t => t.kind === 'interview' && t.due);
  const under = ['', state.appliedToday ? `${state.appliedToday} today` : '', soon ? `${soon} due soon` : '', talk ? `${day(talk.due, { weekday: 'short' })}, ${time(talk.due!)}` : '', ''];
  const facts: [string, number][] = [['Applied', state.appliedToday], ['Email replies', a.replies], ['LinkedIn messages', a.linkedin], ['Assessments', a.assessments], ['Interviews', a.interviews], ['Rejections', a.rejections]];
  return <>
    <div className="page-top" style={{ alignItems: 'center' }}><div><h1>{fresh ? `Welcome, ${first}` : `Good ${hour < 12 ? 'morning' : hour < 17 ? 'afternoon' : 'evening'}, ${first}`}</h1><div className="sub">{now.toLocaleDateString('en-IN', { weekday: 'long', day: 'numeric', month: 'long' })}</div></div><div className="row"><StartButton /></div></div>
    {p.busy && <Card title={state.lastSearch ? 'Looking for new jobs' : 'Looking for your first jobs'}><p className="soft">{p.total ? `${p.done} of ${p.total} checked.` : 'Starting.'} {plural(s.new ?? 0, 'match', 'matches')} so far.</p><progress style={{ marginTop: 12 }} max={p.total || 1} value={p.done} aria-label={p.doing} /></Card>}
    <Card title="Your applications" side={<a className="see" href="#applications">See all</a>}><ol className="line">{['To apply', 'Applied', 'Assessment', 'Interview', 'Offer'].map((name, i) => <li key={name} className={(n[i] ? 'live' : '') + (i < far ? ' past' : '')}><a href="#applications" aria-label={`${n[i]} at ${name}`}>{n[i]}</a><b>{name}</b><small>{under[i]}</small></li>)}</ol></Card>
    {fresh && <Card title="Start here"><ul className="rows steps3">
      <li><span className="n">1</span><Row title="Save jobs you like" sub="Saved jobs go to To apply" /><button className="main" onClick={() => go('matches')}>See matches</button></li>
      <li><span className="n">2</span><Row title="Connect Gmail" sub="So we can spot replies, tests and interviews" />{state.gmail.email ? <span className="chip good">Done</span> : <button onClick={() => go('settings')}>Connect Gmail</button>}</li>
      <li><span className="n">3</span><Row title="Press Start Applying" sub="We fill in the forms and ask you before sending" /><button disabled={apply.on} onClick={() => start()}><Play size={16} />Start Applying</button></li></ul></Card>}
    <div className="two">
      <div className="stack">
        {state.boards ? <Card title="New jobs for you" side={!!s.new && <a className="see" href="#matches">See all {s.new}</a>}>{d.matches.length ? <ul className="rows">{d.matches.map(j => <li key={j.id}><Row mark={<Badge name={j.company} />} title={j.title} sub={[j.company, j.location?.split(/[;,]/)[0], j.min_years != null && `${j.min_years}+ years`].filter(Boolean).join(', ')} open={() => go('job/' + j.id)} /><Fit job={j} /><SaveButton job={j} /></li>)}</ul> : <p className="soft">{p.busy ? 'They will appear here in a moment.' : 'No open matches. Search again under Matches, or add companies.'}</p>}</Card> : <Start />}
        <Card title="Today so far"><dl className="facts">{facts.map(([k, x]) => <div key={k} className={x ? '' : 'zero'}><dt>{k}</dt><dd>{x}</dd></div>)}</dl></Card>
      </div>
      <div className="stack">
        <Card title="To do" side={<a className="see" href="#reminders">All reminders</a>}>{open.length ? <ul className="rows">{open.slice(0, 4).map(t => <li key={t.id}><Tick on={false} label={`Done: ${t.title}`} onFlip={() => run(() => post('/tasks/' + t.id, { done: true }), 'Done')} /><div className="grow"><b>{t.title}</b><div className={urgent(t) ? 'hot' : 'soft'}>{dueText(t)}</div></div></li>)}</ul> : <p className="soft">Nothing is due.</p>}</Card>
        <Card title="New replies" side={<a className="see" href="#inbox">Open inbox</a>}>{mail?.length ? <ul className="rows">{mail.slice(0, 3).map(m => <li key={m.id}><Row title={KIND[m.kind]} sub={`${m.who}, ${when(m.at)}, ${time(m.at)}`} open={() => go('inbox')} /></li>)}</ul> : <p className="soft">{state.gmail.email ? 'No new job emails.' : <>Replies are found in Gmail. <a href="#settings">Connect Gmail</a></>}</p>}</Card>
      </div>
    </div>
  </>;
}
