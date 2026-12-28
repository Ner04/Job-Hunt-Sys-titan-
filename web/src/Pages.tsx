import { useState } from 'react';
import { Play, Plus, Trash2 } from 'lucide-react';
import { api, cap, CHANNEL, day, get, iso, plural, post, STATUS, time, until, when, type Job, type Mail, type Settings, type Task } from './api';
import { StartButton } from './Chat';
import { SaveButton, Start } from './Jobs';
import { Badge, Card, CheckBox, Dialog, Empty, Field, Fit, Page, Row, SearchBox, Tabs, Tick, useAction, useData, useShell, values } from './ui';

const urgent = (t: Task) => !!t.due && new Date(t.due).getTime() - Date.now() < 864e5;
const dueText = (t: Task) => t.due ? `Due ${when(t.due)}, ${time(t.due)}` : 'No date yet';

// ---------- Today ----------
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

// ---------- Inbox ----------
const KIND: Record<string, string> = { applied: 'Application received', linkedin: 'LinkedIn message', reply: 'Reply', assessment: 'Test link', interview: 'Interview invitation', offer: 'Offer', rejected: 'Rejection', unfinished: 'Unfinished application', check: 'Invite or marketing?' };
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

// ---------- What works ----------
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

// ---------- Companies ----------
type Board = { source: string; board: string; name?: string; type?: string; field?: string; wanted: boolean; jobs: number; matches: number; error: string | null };
export function Companies() {
  const { ask, state } = useShell();
  const [list, again] = useData<Board[]>('/boards');
  const [names, setNames] = useState(''), [adding, setAdding] = useState(false), [q, setQ] = useState(''), [tab, setTab] = useState(0), [all, setAll] = useState(false);
  const [run, busy] = useAction();
  const called = (b: Board) => b.name ?? cap(b.board), is = [() => true, (b: Board) => b.wanted, (b: Board) => !!b.error][tab];
  const found = list?.filter(b => is(b) && called(b).toLowerCase().includes(q.trim().toLowerCase())) ?? [], shown = all || q ? found : found.slice(0, 30), broken = list?.filter(b => b.error).length ?? 0;
  const want = (b: Board) => run(async () => { const s = await get<Settings>('/settings'), n = called(b); await api('PUT', '/settings', { ...s, wanted: b.wanted ? s.wanted.filter(w => ![n, b.board].some(x => x.toLowerCase().replace(/[^\p{L}\p{N}]/gu, '') === w.toLowerCase().replace(/[^\p{L}\p{N}]/gu, ''))) : [...s.wanted, n] }); }).then(again);
  return (
    <Page title="Companies" sub={`${state.boards} checked every day`} actions={<><SearchBox label="Search companies" value={q} onChange={setQ} /><button className="main" onClick={() => setAdding(true)}><Plus size={16} />Add companies</button></>}>
      {list && !list.length && <Start />}
      {!!list?.length && <Tabs label="Which companies" at={tab} onPick={setTab} names={['All', 'Wanted most', ...broken ? [`Could not be read, ${broken}`] : []]} />}
      {!!list?.length && !found.length && <Empty title="No companies here">{q ? `No company matches "${q}".` : 'Mark the companies you want most, and their jobs go to the top of your list.'}</Empty>}
      {!!shown.length && <Card><ul className="rows">{shown.map(b => (
        <li key={b.source + b.board}><Row mark={<Badge name={called(b)} />} title={called(b)} sub={[b.type, b.field, !b.type && cap(b.source)].filter(Boolean).join(', ')}>{b.error && <div className="hot">{b.error}</div>}</Row><span className="soft">{plural(b.jobs ?? 0, 'job')}, {plural(b.matches, 'match', 'matches')}</span>
          <button className={b.wanted ? 'on-gold' : ''} aria-pressed={b.wanted} disabled={busy} onClick={() => want(b)}>{b.wanted ? 'Wanted most' : 'Want most'}</button>
          <button className="quiet" disabled={busy} onClick={async () => { if (await ask(`Remove ${called(b)}? Jobs you saved or applied to stay in Applications.`, 'Remove')) run(() => api('DELETE', `/boards?source=${b.source}&board=${encodeURIComponent(b.board)}`)); }}>Remove</button></li>))}</ul></Card>}
      {found.length > shown.length && <div className="row"><span className="soft">Showing {shown.length} of {found.length}</span><button onClick={() => setAll(true)}>Show all</button></div>}
      {adding && <Dialog title="Add companies" onClose={() => setAdding(false)}><form className="stack" onSubmit={async e => { e.preventDefault(); if (await run(async () => { const r = await post<{ started: boolean }>('/boards', { names: names.split(/[\n,]/) }); if (!r.started) throw new Error('A search is already running. Try again when it finishes.'); }, 'Looking for them now')) { setNames(''); setAdding(false); } }}>
        <Field label="Companies, one on each line" hint="Paste a careers link from Greenhouse, Lever or Ashby, or the name at the end of that link. Names can clash, so check that each one found is the company you meant."><textarea rows={4} required autoFocus value={names} onChange={e => setNames(e.target.value)} placeholder={'mongodb\nhttps://jobs.lever.co/paytm'} /></Field>
        <div><button className="main" disabled={busy || state.progress.busy}>Find them</button></div></form></Dialog>}
    </Page>
  );
}

// ---------- Settings ----------
export function SettingsPage({ onSignedOut }: { onSignedOut: () => void }) {
  const { state, go } = useShell();
  const [s, again] = useData<Settings>('/settings');
  const [run, busy] = useAction();
  const [leaving, setLeaving] = useState(false), [problem, setProblem] = useState(false);
  if (!s) return null;
  const save = (c: Partial<Settings>, done?: string) => run(() => api('PUT', '/settings', { ...s, ...c }), done).then(again);
  const box = (k: 'bell' | 'warn' | 'dailySearch' | 'reminders' | 'report' | 'reportEmail', label: string, hint?: string) => <CheckBox label={label} hint={hint} on={s[k]} onFlip={on => save({ [k]: on })} />;
  const clock = (k: 'dailyTime' | 'reportTime', label: string) => <Field label={label}><input type="time" required key={s[k]} defaultValue={s[k]} onBlur={e => { if (e.target.value && e.target.value !== s[k]) save({ [k]: e.target.value }, 'Saved'); }} /></Field>;
  const exportCsv = async () => {
    const { csv } = await get<{ csv: string }>('/export'), url = URL.createObjectURL(new Blob(['\ufeff' + csv], { type: 'text/csv' }));
    Object.assign(document.createElement('a'), { href: url, download: 'jobhunt-applications.csv' }).click(); setTimeout(() => URL.revokeObjectURL(url), 1000);
  };
  const facts: [string, string][] = [['Work', s.roles.join(', ') || s.titleAllow.join(', ')], ['Experience', plural(s.myYears, 'year')], ['Salary', s.payLow ? `${s.payLow}${s.payHigh ? ` to ${s.payHigh}` : '+'} LPA` : ''], ['Companies', s.types.join(', ')], ['Industry', s.fields.join(', ')], ['Wanted most', s.wanted.join(', ')], ['Places', s.places.join(', ') || s.locations.map(cap).join(', ')]];
  return (
    <Page title="Settings">
      <div className="two">
        <div className="stack">
          <Card title="Jobs to find" side={<a className="see" href="#jobs">Change</a>}><dl className="pairs">{facts.filter(f => f[1]).map(([k, v]) => <div key={k}><dt>{k}</dt><dd>{v}</dd></div>)}</dl>
            {!!state.skipReasons.length && <details style={{ marginTop: 14 }}><summary>Why jobs are being skipped</summary>{state.skipReasons.map(r => <div key={r.reason} className="soft">{r.n}: {r.reason}</div>)}</details>}</Card>
          <Card title="Applying"><div style={{ maxWidth: 300, marginBottom: 10 }}><Field label="Stop after this many a day" hint="A few good applications beat many quick ones."><span className="unit"><input type="number" min={1} max={50} key={s.dailyCap} defaultValue={s.dailyCap} onBlur={e => { if (+e.target.value !== s.dailyCap) save({ dailyCap: +e.target.value }, 'Saved'); }} /><em>a day</em></span></Field></div>
            <CheckBox fixed on label="Ask me before sending each one" hint="Always on. Nothing is sent without you." />{box('bell', 'Ring the bell when there is a question')}{box('warn', 'Warn me about suspicious jobs')}<div style={{ marginTop: 10 }}><button onClick={() => go('answers')}>Saved answers</button></div></Card>
          <Card title="Every day"><div className="grid">{clock('dailyTime', 'Look for new jobs at')}{clock('reportTime', 'Send my report at')}</div><div style={{ marginTop: 10 }}>{box('dailySearch', 'Look for new jobs')}{box('reminders', 'Alert me about deadlines')}{box('report', 'Show the daily report as an alert')}{box('reportEmail', 'Email the report to me too', state.gmail.email ? undefined : 'Needs Gmail')}</div><p className="soft">These run while jobHunt is open. Closing the window keeps it open in the background.</p>
            <div style={{ marginTop: 16 }}><Field label="Ignore email from" hint="Addresses or domains that are never job news."><textarea rows={2} key={s.ignoreSenders.join()} defaultValue={s.ignoreSenders.join(', ')} onBlur={e => { const l = [...new Set(e.target.value.split(/[\n,]/).map(x => x.trim().toLowerCase()).filter(Boolean))]; if (l.join() !== s.ignoreSenders.join()) save({ ignoreSenders: l }, 'Saved'); }} /></Field></div></Card>
        </div>
        <div className="stack">
          <GmailCard />
          <Card title="This computer">{state.autostart === null ? <p className="soft">Starting with the computer works once jobHunt is installed from its installer.</p> : <CheckBox label="Start jobHunt when I sign in" on={state.autostart} onFlip={on => run(() => post('/autostart', { on }))} />}
            <div className="stack tight" style={{ marginTop: 14 }}><button onClick={() => run(exportCsv)}>Export my applications</button><button onClick={() => setProblem(true)}>Report a problem</button><button onClick={() => post('/quit').then(() => { document.body.textContent = 'jobHunt has quit. You can close this window.'; })}>Quit jobHunt</button></div><p className="soft" style={{ marginTop: 12 }}>Version {state.version}. Your tracker is backed up on this computer every day.</p></Card>
          <Card title="Account"><p className="soft">{state.user.name}, {state.user.email}</p><div className="row near" style={{ marginTop: 14 }}><button onClick={() => run(async () => { await post('/auth/logout'); onSignedOut(); })}>Sign out</button><button className="danger" onClick={() => setLeaving(true)}>Delete account</button></div></Card>
        </div>
      </div>
      {problem && <ProblemDialog onClose={() => setProblem(false)} />}
      {leaving && <Dialog title="Delete your account?" onClose={() => setLeaving(false)}>
        <form className="stack" onSubmit={async e => { const v = values(e); if (await run(async () => { await api('DELETE', '/account', v); onSignedOut(); })) setLeaving(false); }}>
          <p>This permanently deletes your account and everything in the tracker on this computer. It cannot be undone.</p>
          {state.user.password ? <Field label="Your password"><input name="password" type="password" required autoComplete="current-password" /></Field> : <Field label="Type your email address to confirm" hint={state.user.email}><input name="password" type="email" required autoComplete="off" /></Field>}
          <div><button className="danger" disabled={busy}>Delete everything</button></div></form></Dialog>}
    </Page>
  );
}

function ProblemDialog({ onClose }: { onClose: () => void }) {
  const [d] = useData<{ details: string }>('/problem');
  const [run, busy] = useAction();
  return (
    <Dialog title="Report a problem" onClose={onClose}>
      <form className="stack" onSubmit={async e => { const v = values(e); if (await run(() => post('/problem', { message: v.message, details: v.include ? d?.details ?? '' : '' }), 'Sent. Thank you.')) onClose(); }}>
        <Field label="What went wrong?"><textarea name="message" rows={4} required maxLength={5000} autoFocus placeholder="What you did, and what happened instead" /></Field>
        <label className="check"><input type="checkbox" name="include" defaultChecked /> Include these technical details</label>
        <pre className="details">{d?.details}</pre>
        <p className="soft">Email addresses are removed from the details. Read them before you send.</p>
        <div><button className="main" disabled={busy}>Send report</button></div>
      </form>
    </Dialog>
  );
}

function GmailCard() {
  const { state, ask } = useShell(), g = state.gmail;
  const [run, busy] = useAction();
  if (g.email) return <Card title="Gmail"><p className="soft">Connected to {g.email}. It only reads. {g.busy ? 'Reading now.' : g.last ? `Last checked ${when(g.last)}, ${time(g.last)}.` : ''}</p>{g.error && <p className="error">{g.error}</p>}
    <div style={{ marginTop: 14 }}><button disabled={busy} onClick={async () => { if (await ask('Disconnect Gmail? Emails already found stay in jobHunt.', 'Disconnect')) run(() => api('DELETE', '/gmail'), 'Gmail disconnected'); }}>Disconnect</button></div></Card>;
  const google = () => { const tab = window.open('', '_blank'); run(async () => { try { const { url } = await post<{ url: string }>('/gmail/google'); if (tab) { tab.opener = null; tab.location.href = url; } else location.href = url; } catch (e) { tab?.close(); throw e; } }); };
  const form = (
    <form className="stack tight" style={{ marginTop: 12 }} onSubmit={e => { const v = values(e); run(() => post('/gmail', v), 'Connected. Reading the last two weeks.'); }}>
      <p className="soft">Make an app password at <a href="https://myaccount.google.com/apppasswords" target="_blank" rel="noopener noreferrer">myaccount.google.com/apppasswords</a> (needs 2-Step Verification). It opens your whole mailbox, so it is kept in this computer's own password store and is never sent to our server.</p>
      <Field label="Gmail address"><input name="email" type="email" required defaultValue={state.user.email} /></Field><Field label="App password"><input name="password" type="password" required autoComplete="off" placeholder="16 letters" /></Field>
      <div><button className={state.google ? '' : 'main'} disabled={busy}>{busy ? 'Connecting' : 'Connect Gmail'}</button></div>
    </form>);
  return <Card title="Gmail"><p className="soft">jobHunt finds replies, invites and deadlines in your inbox. It only reads, and what it finds stays on this computer.</p>
    {state.google ? <><div style={{ margin: '14px 0' }}><button className="main" disabled={busy} onClick={google}>Continue with Google</button></div><details><summary>Use an app password instead</summary>{form}</details></> : form}</Card>;
}
