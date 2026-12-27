import { useState, type ReactNode } from 'react';
import { Check, CircleHelp, Code2, Hourglass, Mail as MailIcon, MessageCircle, PartyPopper, Plus, Reply, Send, Trash2, Video, X } from 'lucide-react';
import { api, CHANNEL, day, get, iso, plural, post, STATUS, time, until, type Job, type Mail, type Settings, type Task } from './api';
import { Fit, Start } from './Jobs';
import { Badge, Journey } from './Metro';
import { Dialog, Empty, Field, Page, useAction, useData, useShell, values } from './ui';

const urgent = (t: Task) => !!t.due && new Date(t.due).getTime() - Date.now() < 864e5;

// ---------- Today ----------
export function Today() {
  const { state, openJob, go } = useShell();
  const [d] = useData<{ activity: Record<string, number>; tasks: Task[]; matches: Job[] }>('/today');
  const [jobs] = useData<Job[]>('/jobs?view=tracker&q=');
  const [adding, setAdding] = useState<string>();
  if (!d || !jobs) return null;
  const now = new Date(), open = d.tasks.filter(t => !t.done), days = Array.from({ length: 7 }, (_, i) => iso(new Date(now.getFullYear(), now.getMonth(), now.getDate() + i, 12)).slice(0, 10));
  const late = open.filter(t => t.due && new Date(t.due) < now), next = open.find(t => t.due && new Date(t.due) > now);
  const a = d.activity, facts: [string, number][] = [['Applied', a.applied], ['LinkedIn messages', a.linkedin], ['Email replies', a.replies], ['Assessments', a.assessments], ['Interviews', a.interviews], ['Rejections', a.rejections]];
  const hour = now.getHours();
  return <>
    <section className="hero">
      <div className="hero-top">
        <div><h1>Good {hour < 12 ? 'morning' : hour < 17 ? 'afternoon' : 'evening'}, {state.user.name.split(' ')[0]}</h1>
          <p>{jobs.length ? `${plural(state.appliedWeek, 'application')} this week. Here is where everything stands.` : 'Your applications will move along this line, from the first save to the offer.'}</p></div>
        {next ? <button className="ticket" onClick={() => go('reminders')}><span>Next stop</span><b>{next.title}</b><em>{until(next.due!)}</em></button>
          : <button className="ticket calm" onClick={() => go('matches')}><span>Nothing is due</span><b>A good day to apply</b><em>See your matches</em></button>}
      </div>
      <Journey jobs={jobs} onStop={() => go('applications')} onJob={openJob} />
    </section>
    {!!late.length && <button className="late" onClick={() => go('reminders')}>{plural(late.length, 'reminder')} past due: {late.map(t => t.title).slice(0, 2).join('; ')}</button>}
    <div className="section-top"><h2>Next seven days</h2><button onClick={() => setAdding(days[0])}><Plus size={16} /> Add reminder</button></div>
    <section aria-label="Next seven days" className="week">
      {days.map((iso, i) => { const list = open.filter(t => t.due?.startsWith(iso) && new Date(t.due) > now); return (
        <div key={iso} className={i ? '' : 'now'}>
          <h3>{i ? day(iso, { weekday: 'short' }) : 'Today'}<b>{+iso.slice(8)}</b></h3>
          {list.map(t => <button key={t.id} className={'due k-' + t.kind + (urgent(t) ? ' hot' : '')} onClick={() => go('reminders')}><span>{time(t.due!)}</span>{t.title}</button>)}
          {!list.length && <button className="free" aria-label={`Add a reminder on ${day(iso)}`} onClick={() => setAdding(iso)}><Plus size={16} /></button>}
        </div>); })}
    </section>
    <div className="split wide-left">
      <section><div className="section-top"><h2>Worth applying to</h2>{!!d.matches.length && <button onClick={() => go('matches')}>All matches</button>}</div>
        {!!d.matches.length && <div className="picks">{d.matches.map(j => <button key={j.id} onClick={() => openJob(j.id)}><Badge name={j.company} /><span><b>{j.title}</b><small>{[j.company, j.location?.split(/[;,]/)[0]].filter(Boolean).join(', ')}</small></span><Fit job={j} /></button>)}</div>}
        {!d.matches.length && (state.boards ? <p className="soft">No open matches. Run a search, or add companies.</p> : <Start />)}
      </section>
      <section><div className="section-top"><h2>So far today</h2></div>
        <dl className="facts">{facts.map(([k, n]) => <div key={k} className={n ? '' : 'zero'}><dd>{n}</dd><dt>{k}</dt></div>)}</dl>
        {!state.gmail.email && <p className="soft">Replies and invites are counted from Gmail. <button className="link" onClick={() => go('settings')}>Connect Gmail</button></p>}
      </section>
    </div>
    {adding && <AddTask date={adding} onClose={() => setAdding(undefined)} />}
  </>;
}

function AddTask({ date, onClose }: { date: string; onClose: () => void }) {
  const [run, busy] = useAction();
  return (
    <Dialog title="Add a reminder" onClose={onClose}>
      <form className="stack" onSubmit={async e => { const v = values(e); if (await run(() => post('/tasks', { title: v.title, kind: v.kind, due: v.date ? `${v.date}T${v.time || '18:00'}` : null }), 'Reminder added')) onClose(); }}>
        <Field label="What do you need to do?"><input name="title" required maxLength={200} autoFocus placeholder="Send Priya the referral" /></Field>
        <Field label="Type"><select name="kind"><option value="promise">Something I promised</option><option value="assessment">Assessment</option><option value="interview">Interview</option><option value="followup">Follow up</option><option value="other">Other</option></select></Field>
        <div className="two"><Field label="Date"><input name="date" type="date" defaultValue={date} /></Field><Field label="Time"><input name="time" type="time" defaultValue="18:00" /></Field></div>
        <div><button className="main" disabled={busy}>Add reminder</button></div>
      </form>
    </Dialog>
  );
}

export function Reminders() {
  const [tasks] = useData<Task[]>('/tasks');
  const [adding, setAdding] = useState(false);
  const [run] = useAction();
  const now = Date.now(), end = new Date().setHours(23, 59, 59), open = tasks?.filter(t => !t.done) ?? [], due = (t: Task) => new Date(t.due!).getTime();
  const groups: [string, Task[]][] = [['Past due', open.filter(t => t.due && due(t) < now)], ['Today', open.filter(t => t.due && due(t) >= now && due(t) <= end)], ['Next seven days', open.filter(t => t.due && due(t) > end && due(t) <= end + 6048e5)],
    ['Later', open.filter(t => t.due && due(t) > end + 6048e5)], ['No date yet', open.filter(t => !t.due)], ['Done', tasks?.filter(t => t.done) ?? []]];
  return (
    <Page title="Reminders" sub="You get an alert a day before, three hours before, and when something is past due." actions={<button className="main" onClick={() => setAdding(true)}><Plus size={16} /> Add reminder</button>}>
      {tasks && !tasks.length && <Empty title="Nothing to remember">Deadlines found in your Gmail appear here by themselves. Add anything you promised someone.</Empty>}
      {groups.map(([name, list]) => !!list.length && <section key={name}><h2 className="group">{name}</h2><ul className="rows">{list.map(t => (
        <li key={t.id} className={t.done ? 'finished' : ''}>
          <button className={'tick' + (t.done ? ' on' : '')} aria-pressed={!!t.done} aria-label={`Done: ${t.title}`} onClick={() => run(() => post('/tasks/' + t.id, { done: !t.done }))}>{t.done && <Check size={14} />}</button>
          {t.due && !t.done && <span className={'date k-' + t.kind}><b>{+t.due.slice(8, 10)}</b>{day(t.due, { month: 'short' })}</span>}
          <div className="grow"><b>{t.title}</b>{t.subject && <div className="meta">From {t.addr}: {t.subject}</div>}
            {!t.done && (t.due ? <div className={urgent(t) ? 'why' : 'meta'}>{until(t.due)}</div> : <div className="why">No deadline found. Check the email and set one.</div>)}</div>
          {!t.done && <input type="datetime-local" aria-label={`Due date of ${t.title}`} key={t.due} defaultValue={t.due?.slice(0, 16) ?? ''} onBlur={e => { const v = e.target.value; if (v !== (t.due?.slice(0, 16) ?? '')) run(() => post('/tasks/' + t.id, { due: v || null }), 'Date changed'); }} />}
          <button className="icon" aria-label={`Delete ${t.title}`} onClick={() => run(() => api('DELETE', '/tasks/' + t.id))}><Trash2 size={16} /></button>
        </li>))}</ul></section>)}
      {adding && <AddTask date={iso(new Date()).slice(0, 10)} onClose={() => setAdding(false)} />}
    </Page>
  );
}

// ---------- Inbox ----------
const KIND: Record<string, string> = { applied: 'Confirmation', linkedin: 'LinkedIn message', reply: 'Reply', assessment: 'Assessment', interview: 'Interview', offer: 'Offer', rejected: 'Rejection', unfinished: 'Unfinished application', check: 'Invite or marketing?' };

const ICON: Record<string, ReactNode> = { applied: <Send size={18} />, linkedin: <MessageCircle size={18} />, reply: <Reply size={18} />, assessment: <Code2 size={18} />, interview: <Video size={18} />, offer: <PartyPopper size={18} />, rejected: <X size={18} />, unfinished: <Hourglass size={18} />, check: <CircleHelp size={18} /> };

export function Inbox() {
  const { state, go } = useShell();
  const [mail] = useData<Mail[]>('/inbox');
  const [run, busy] = useAction();
  const { toast } = useShell(), g = state.gmail;
  if (!g.email) return <Page title="Inbox"><Empty title="Connect Gmail to see replies" action={<button className="main" onClick={() => go('settings')}>Connect Gmail</button>}>jobHunt picks out confirmations, replies, invites and rejections. It reads only, and what it finds stays on this computer.</Empty></Page>;
  const addable = mail?.filter(m => m.kind === 'applied' && m.channel !== 'naukri' && !m.tracked).length ?? 0;
  const act = (m: Mail, action: string, done: string) => run(() => post('/inbox/' + m.id, { action }), done);
  return (
    <Page title="Inbox" sub={g.busy ? 'Reading Gmail' : g.last ? `Checked ${day(g.last)}, ${time(g.last)}` : 'Not checked yet'} actions={<>
      {addable > 1 && <button disabled={busy} onClick={() => run(async () => { const r = await post<{ added: number }>('/inbox'); toast(`${plural(r.added, 'application')} added`); })}>Add all {addable} applications</button>}
      <button className="main" disabled={g.busy || busy} onClick={() => run(() => post('/gmail/sync'))}>Check now</button></>}>
      {g.error && <p className="late">{g.error}</p>}
      {mail && !mail.length && <Empty title={g.busy ? 'Reading the last two weeks' : 'All caught up'}>{g.busy ? 'This can take a minute the first time.' : 'New job emails will appear here.'}</Empty>}
      {!!mail?.length && <ul className="rows">{mail.map(m => (
        <li key={m.id}>
          <span className={'kind ' + m.kind} aria-hidden>{ICON[m.kind]}</span>
          <div className="grow"><div className="chips"><span className={'fit ' + ({ offer: 'good', interview: 'good', assessment: 'stretch', unfinished: 'stretch', rejected: 'long' }[m.kind] ?? 'unknown')}>{KIND[m.kind]}</span><span className="meta">{day(m.at)}, {time(m.at)}</span></div>
            <b>{m.who}</b><div className="meta">{m.kind === 'linkedin' && !m.title ? plural(m.n, 'new message') : m.title || m.subject}</div></div>
          <div className="acts">
            {m.job && <button disabled={busy} onClick={() => act(m, 'accept', `Marked as ${STATUS[m.kind]}`)}>Mark {m.job.company} as {STATUS[m.kind].toLowerCase()}</button>}
            {m.kind === 'applied' && m.channel !== 'naukri' && (m.tracked ? <span className="meta">Already tracked</span> : <button disabled={busy} onClick={() => act(m, 'accept', 'Added to Applications')}>Add to Applications</button>)}
            <button className="quiet" disabled={busy} onClick={() => act(m, 'dismiss', 'Cleared')}>Clear</button>
          </div>
        </li>))}</ul>}
    </Page>
  );
}

// ---------- Insights ----------
export function Insights() {
  const { openJob } = useShell();
  const [d] = useData<{ channels: { channel: string; sent: number; answered: number; positive: number }[]; weeks: { week: string; n: number }[]; silent: Job[] }>('/insights');
  const [run, busy] = useAction();
  if (!d) return null;
  if (!d.channels.length) return <Page title="What works"><Empty title="Not enough to go on yet">Once you have tracked some applications, you will see which places get you replies.</Empty></Page>;
  const max = Math.max(1, ...d.weeks.map(w => w.n)), tested = d.channels.filter(c => c.sent >= 10), best = tested.length > 1 ? [...tested].sort((a, b) => b.positive / b.sent - a.positive / a.sent)[0] : undefined;
  return (
    <Page title="What works" sub={best?.positive ? <>So far, <b>{CHANNEL[best.channel]}</b> gets you the most invites for each application.</> : 'Too early to compare. Aim for 10 or more applications in at least two places.'}>
      <section className="card"><h2>By where you applied</h2>
        <table><thead><tr><th>Where</th><th>Applied</th><th>Heard back</th><th>Invited</th><th>Invite rate</th></tr></thead>
          <tbody>{d.channels.map(c => <tr key={c.channel}><th>{CHANNEL[c.channel]}</th><td>{c.sent}</td><td>{c.answered}</td><td>{c.positive}</td><td>{c.sent < 10 ? <span className="soft">Under 10 sent</span> : <span className="rate"><i style={{ width: `${100 * c.positive / c.sent}%` }} /><b>{Math.round(100 * c.positive / c.sent)}%</b></span>}</td></tr>)}</tbody></table>
        <p className="soft">Invited means an assessment, interview or offer. Keep statuses up to date for this to be right.</p></section>
      <div className="split">
        <section className="card"><h2>Applications each week</h2>
          <div className="bars">{d.weeks.map(w => <div key={w.week}><b>{w.n}</b><i style={{ height: `${Math.max(2, 100 * w.n / max)}px` }} /><span>{day(w.week)}</span></div>)}</div></section>
        <section className="card"><h2>No reply in 14 days</h2>
          {!d.silent.length && <p className="soft">Nobody has gone quiet.</p>}
          {d.silent.slice(0, 6).map(j => <div className="pick" key={j.id}><button className="title" onClick={() => openJob(j.id)}>{j.title}<small>{j.company}, {day(j.applied_on)}</small></button>
            <button disabled={busy} onClick={() => run(() => post('/tasks', { title: `Follow up with ${j.company}`, kind: 'followup', job: j.id, due: iso(new Date(Date.now() + 864e5)).slice(0, 10) + 'T10:00' }), 'Reminder set for tomorrow, 10 AM')}>Remind me</button></div>)}
          {d.silent.length > 6 && <p className="soft">And {d.silent.length - 6} more.</p>}</section>
      </div>
    </Page>
  );
}

// ---------- Companies ----------
export function Companies() {
  const { ask, state } = useShell();
  const [list] = useData<{ source: string; board: string; jobs: number; matches: number; error: string | null }[]>('/boards');
  const [names, setNames] = useState('');
  const [run, busy] = useAction();
  return (
    <Page title="Companies" sub="Job boards that jobHunt checks every day.">
      <form className="card stack" onSubmit={async e => { e.preventDefault(); if (await run(async () => { const r = await post<{ started: boolean }>('/boards', { names: names.split(/[\n,]/) }); if (!r.started) throw new Error('A search is already running. Try again when it finishes.'); })) setNames(''); }}>
        <Field label="Add companies" hint="One per line: a careers link from Greenhouse, Lever or Ashby, or the name at the end of that link. Names can clash, so check that each one found is the company you meant.">
          <textarea rows={3} required value={names} onChange={e => setNames(e.target.value)} placeholder={'mongodb\nhttps://jobs.lever.co/paytm'} /></Field>
        <div><button className="main" disabled={busy || state.progress.busy}>Find job boards</button></div>
      </form>
      {list && !list.length && <Start />}
      {!!list?.length && <ul className="rows">{list.map(b => (
        <li key={b.source + b.board}><Badge name={b.board} /><div className="grow"><b>{b.board}</b><div className="meta">{b.source[0].toUpperCase() + b.source.slice(1)} · {plural(b.jobs ?? 0, 'open job')} · {plural(b.matches, 'match', 'matches')}</div>{b.error && <div className="error">{b.error}</div>}</div>
          <button className="icon" aria-label={'Remove ' + b.board} onClick={async () => { if (await ask(`Remove ${b.board}? Jobs you saved or applied to stay in Applications.`, 'Remove')) run(() => api('DELETE', `/boards?source=${b.source}&board=${encodeURIComponent(b.board)}`)); }}><Trash2 size={16} /></button></li>))}</ul>}
    </Page>
  );
}

// ---------- Settings ----------
const words = (t: string) => [...new Set(t.split(/[\n,]/).map(x => x.trim()).filter(Boolean))];

export function SettingsPage({ onSignedOut }: { onSignedOut: () => void }) {
  const { state } = useShell();
  const [s] = useData<Settings>('/settings');
  const [run, busy] = useAction();
  const [leaving, setLeaving] = useState(false);
  const [problem, setProblem] = useState(false);
  const exportCsv = async () => {
    const { csv } = await get<{ csv: string }>('/export'), url = URL.createObjectURL(new Blob(['\ufeff' + csv], { type: 'text/csv' }));
    const a = Object.assign(document.createElement('a'), { href: url, download: 'jobhunt-applications.csv' });
    a.click(); setTimeout(() => URL.revokeObjectURL(url), 1000);
  };
  if (!s) return null;
  const on = (name: keyof Settings, text: string) => <label className="check"><input type="checkbox" name={name} defaultChecked={!!s[name]} /> {text}</label>;
  return (
    <Page title="Settings">
      <GmailCard />
      <form key={JSON.stringify(s)} className="card stack" onSubmit={e => {
        const v = values(e), keywords: Record<string, number> = {};
        for (const w of words(v.keywords)) { const m = w.match(/^(.*?)\s*[:=]\s*(\d+)$/); keywords[(m ? m[1] : w).toLowerCase()] = m ? +m[2] : 1; }
        run(() => api('PUT', '/settings', { maxYears: +v.maxYears, myYears: +v.myYears, titleAllow: words(v.titleAllow), titleBlock: words(v.titleBlock), locations: words(v.locations), keywords, dailyTime: v.dailyTime, reportTime: v.reportTime,
          dailySearch: 'dailySearch' in v, reminders: 'reminders' in v, report: 'report' in v, reportEmail: 'reportEmail' in v, ignoreSenders: words(v.ignoreSenders).map(x => x.toLowerCase()) }), 'Saved. Your matches are up to date.');
      }}>
        <h2>Which jobs to show</h2>
        <div className="two"><Field label="Your years of experience"><input name="myYears" type="number" step="0.1" min={0} max={50} required defaultValue={s.myYears} /></Field>
          <Field label="Skip jobs asking for more than"><input name="maxYears" type="number" min={0} max={40} required defaultValue={s.maxYears} /></Field></div>
        <Field label="Titles to look for" hint="A job needs at least one of these words."><textarea name="titleAllow" rows={1} defaultValue={s.titleAllow.join(', ')} /></Field>
        <Field label="Titles to skip"><textarea name="titleBlock" rows={3} defaultValue={s.titleBlock.join(', ')} /></Field>
        <Field label="Locations"><textarea name="locations" rows={2} defaultValue={s.locations.join(', ')} /></Field>
        <Field label="Skills and their weight" hint="A higher number moves jobs that mention the skill further up."><textarea name="keywords" rows={2} defaultValue={Object.entries(s.keywords).map(([k, n]) => `${k}: ${n}`).join(', ')} /></Field>
        <h2>Every day</h2>
        <div className="two"><Field label="Search at"><input name="dailyTime" type="time" required defaultValue={s.dailyTime} /></Field><Field label="Report at"><input name="reportTime" type="time" required defaultValue={s.reportTime} /></Field></div>
        {on('dailySearch', 'Search for new jobs')}{on('reminders', 'Alert me about deadlines')}{on('report', 'Show the daily report as an alert')}{on('reportEmail', 'Also email the report to myself (needs Gmail)')}
        <p className="soft">These run while jobHunt is open. Closing the window keeps it open in the background.</p>
        <Field label="Ignore email from" hint="Addresses or domains that are never job news."><textarea name="ignoreSenders" rows={2} defaultValue={s.ignoreSenders.join(', ')} /></Field>
        <div><button className="main" disabled={busy}>Save settings</button></div>
      </form>
      {!!state.skipReasons.length && <section className="card"><h2>Why jobs are being skipped</h2>{state.skipReasons.map(r => <div key={r.reason} className="meta">{r.n} · {r.reason}</div>)}</section>}
      <section className="card stack"><h2>This computer</h2>
        {state.autostart === null ? <p className="soft">Starting with the computer works once jobHunt is installed from its installer.</p>
          : <label className="check"><input type="checkbox" checked={state.autostart} disabled={busy} onChange={e => { const on = e.target.checked; run(() => post('/autostart', { on }), on ? 'jobHunt will start with your computer' : 'jobHunt will no longer start by itself'); }} /> Start jobHunt when I sign in, so reminders keep coming</label>}
        <div className="acts"><button onClick={() => run(exportCsv)}>Export applications</button><button onClick={() => setProblem(true)}>Report a problem</button></div>
        <p className="soft">Version {state.version}. Your tracker is backed up on this computer every day.</p></section>
      {problem && <ProblemDialog onClose={() => setProblem(false)} />}
      <section className="card stack"><h2>Account</h2><p className="soft">{state.user.name}, {state.user.email}</p>
        <div className="acts"><button onClick={() => run(async () => { await post('/auth/logout'); onSignedOut(); })}>Sign out</button><button onClick={() => post('/quit').then(() => { document.body.textContent = 'jobHunt has quit. You can close this window.'; })}>Quit jobHunt</button><button className="danger" onClick={() => setLeaving(true)}>Delete account</button></div></section>
      {leaving && <Dialog title="Delete your account?" onClose={() => setLeaving(false)}>
        <form className="stack" onSubmit={async e => { const v = values(e); if (await run(async () => { await api('DELETE', '/account', v); onSignedOut(); })) setLeaving(false); }}>
          <p>This permanently deletes your account and everything in the tracker on this computer. It cannot be undone.</p>
          <Field label="Your password"><input name="password" type="password" required autoComplete="current-password" /></Field>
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
  if (g.email) return <section className="card stack"><h2>Gmail</h2><p className="soft">Connected to {g.email}. {g.busy ? 'Reading now.' : g.last ? `Last checked ${day(g.last)}, ${time(g.last)}.` : ''}</p>{g.error && <p className="error">{g.error}</p>}
    <div><button disabled={busy} onClick={async () => { if (await ask('Disconnect Gmail? Emails already found stay in jobHunt.', 'Disconnect')) run(() => api('DELETE', '/gmail'), 'Gmail disconnected'); }}>Disconnect</button></div></section>;
  const google = () => { const tab = window.open('', '_blank'); run(async () => { try { const { url } = await post<{ url: string }>('/gmail/google'); if (tab) { tab.opener = null; tab.location.href = url; } else location.href = url; } catch (e) { tab?.close(); throw e; } }); };
  const form = (
    <form className="stack" onSubmit={e => { const v = values(e); run(() => post('/gmail', v), 'Connected. Reading the last two weeks.'); }}>
      <p className="soft">Make an app password at <a href="https://myaccount.google.com/apppasswords" target="_blank" rel="noopener noreferrer">myaccount.google.com/apppasswords</a> (needs 2-Step Verification). It opens your whole mailbox, so it is kept in this computer's own password store and is never sent to our server.</p>
      <div className="two"><Field label="Gmail address"><input name="email" type="email" required defaultValue={state.user.email} /></Field><Field label="App password"><input name="password" type="password" required autoComplete="off" placeholder="16 letters" /></Field></div>
      <div><button className={state.google ? '' : 'main'} disabled={busy}>{busy ? 'Connecting' : 'Connect Gmail'}</button></div>
    </form>);
  return (
    <section className="card stack"><h2><MailIcon size={18} /> Connect Gmail</h2>
      <p className="soft">jobHunt finds replies, invites and deadlines in your inbox. It only reads, and what it finds stays on this computer.</p>
      {state.google ? <><div><button className="main" disabled={busy} onClick={google}>Continue with Google</button></div><details><summary>Use an app password instead</summary>{form}</details></> : form}
    </section>
  );
}
