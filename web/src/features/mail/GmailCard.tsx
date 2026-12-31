import { api, post } from '../../shared/api';
import { time, when } from '../../shared/format';
import { useAction, useShell } from '../../shared/shell';
import { Card, Field, values } from '../../shared/ui';

export function GmailCard() {
  const { state, ask } = useShell(), g = state.gmail;
  const [run, busy] = useAction();
  if (g.email) return <Card title="Gmail"><p className="soft">Connected to {g.email}. {g.busy ? 'Reading now.' : g.last ? `Last checked ${when(g.last)}, ${time(g.last)}.` : ''}</p>{g.error && <p className="error">{g.error}</p>}
    <div style={{ marginTop: 14 }}><button disabled={busy} onClick={async () => { if (await ask('Disconnect Gmail? Emails already found stay in jobHunt.', 'Disconnect')) run(() => api('DELETE', '/gmail'), 'Gmail disconnected'); }}>Disconnect</button></div></Card>;
  const google = () => { const tab = window.open('', '_blank'); run(async () => { try { const { url } = await post<{ url: string }>('/gmail/google'); if (tab) { tab.opener = null; tab.location.href = url; } else location.href = url; } catch (e) { tab?.close(); throw e; } }); };
  const form = (
    <form className="stack tight" style={{ marginTop: 12 }} onSubmit={e => { const v = values(e); run(() => post('/gmail', v), 'Connected. Reading the last two weeks.'); }}>
      <p className="soft">Make an app password at <a href="https://myaccount.google.com/apppasswords" target="_blank" rel="noopener noreferrer">myaccount.google.com/apppasswords</a> (needs 2-Step Verification). It opens your whole mailbox, so it is kept in this computer's own password store and is never sent to our server.</p>
      <Field label="Gmail address"><input name="email" type="email" required defaultValue={state.user.email} /></Field><Field label="App password"><input name="password" type="password" required autoComplete="off" placeholder="16 letters" /></Field>
      <div><button className={state.google ? '' : 'main'} disabled={busy}>{busy ? 'Connecting' : 'Connect Gmail'}</button></div>
    </form>);
  return <Card title="Gmail"><p className="soft">jobHunt finds replies, invites and deadlines in your inbox. What it finds stays on this computer. It sends an email only when you press Send.</p>
    {state.google ? <><div style={{ margin: '14px 0' }}><button className="main" disabled={busy} onClick={google}>Continue with Google</button></div><details><summary>Use an app password instead</summary>{form}</details></> : form}</Card>;
}
