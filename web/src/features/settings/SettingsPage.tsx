import { useState } from 'react';
import { api, get, post } from '../../shared/api';
import { cap, plural } from '../../shared/format';
import { useAction, useData, useShell } from '../../shared/shell';
import { type Settings } from '../../shared/types';
import { Card, CheckBox, Dialog, Field, Page, values } from '../../shared/ui';
import { GmailCard } from '../mail/GmailCard';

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
            <div style={{ marginBottom: 10 }}><Field label="Most open applications at one company" hint="One on each line. You are warned before going over."><textarea rows={2} key={JSON.stringify(s.caps)} defaultValue={Object.entries(s.caps).map(([k, n]) => `${k}: ${n}`).join('\n')} placeholder="Amazon: 10" onBlur={e => { const caps = Object.fromEntries(e.target.value.split('\n').filter(x => x.trim()).map(x => { const m = x.match(/^(.*?)[\s:]+(\d+)\s*$/); return m ? [m[1].trim(), +m[2]] : [x.trim(), 0]; })); if (JSON.stringify(caps) !== JSON.stringify(s.caps)) save({ caps }, 'Saved'); }} /></Field></div>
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
