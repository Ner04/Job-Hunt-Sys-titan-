import { useEffect, useState } from 'react';
import { ApiError, get, post } from '../../shared/api';
import { day, plural } from '../../shared/format';
import { useAction, useShell } from '../../shared/shell';
import { type AiUsage, type Used } from '../../shared/types';
import { Card, CheckBox, Empty, Field, Page, Row } from '../../shared/ui';

const count = (n: number) => n.toLocaleString('en-IN');
/** Most uses cost a few paise, so small amounts keep more digits. */
const money = (r: number) => r === 0 ? '₹0' : r < 0.01 ? 'Under ₹0.01' : `₹${r.toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
const MODEL: Record<string, string> = { 'claude-haiku-5-5': 'Claude Haiku 5.5', 'claude-sonnet-5-6': 'Claude Sonnet 5.6' };

type Draft = { answer: string; in: number; out: number; rupees: number };

function Try({ onUsed }: { onUsed: () => void }) {
  const [q, setQ] = useState('Describe a project you are proud of.'), [got, setGot] = useState<Draft>();
  const [run, busy] = useAction();
  return <Card title="Try it"><form className="stack tight" onSubmit={e => { e.preventDefault(); void run(async () => { setGot(undefined); setGot(await post<Draft>('/ai/try', { question: q })); }).then(onUsed); }}>
    <Field label="A question from a form"><textarea rows={2} maxLength={1000} value={q} onChange={e => setQ(e.target.value)} /></Field>
    <div><button className="main" disabled={busy || !q.trim()}>{busy ? 'Writing' : 'Write a draft'}</button></div>
    {got && <div role="status" className="stack tight"><p className="pre">{got.answer || 'Your resume does not say enough to answer this, so jobHunt would ask you.'}</p><p className="soft">{count(got.in + got.out)} tokens, {money(got.rupees)}</p></div>}</form></Card>;
}

export function AiUsagePage() {
  const { version, ask } = useShell();
  const [u, setU] = useState<AiUsage>(), [problem, setProblem] = useState(''), [again, setAgain] = useState(0);
  const [run, busy] = useAction();
  const reload = () => setAgain(n => n + 1);
  useEffect(() => {
    let live = true;
    get<AiUsage>('/ai').then(d => { if (live) { setU(d); setProblem(''); } }, (e: ApiError) => { if (live) setProblem(e.message); });
    return () => { live = false; };
  }, [version, again]);
  if (problem && !u) return <Page title="AI usage"><Empty title="The counter needs a connection" action={<button onClick={reload}>Try again</button>}>{problem}</Empty></Page>;
  if (!u) return <Page title="AI usage" />;
  const turn = async (on: boolean) => {
    if (on && !await ask('For open questions on forms, recruiter posts you paste and referral messages, jobHunt will send that text, the job, and your skills, work, projects and education to Claude, an AI made by Anthropic. Your name, email, phone and links are left out. You still check everything before it goes out.', 'Turn on')) return;
    if (await run(() => post('/ai', { on }))) reload();
  };
  const m = u.month, most = Math.max(1, ...u.days.map(d => d.tokens)), spans: [string, Used][] = [['Today', u.today], ['This month', m], ['All time', u.all]];
  return (
    <Page title="AI usage" sub={u.ready ? MODEL[u.model] ?? u.model : undefined}>
      {!u.ready && <Card warm title="Claude is not connected"><p>Put your API key in the <b>.env</b> file, on the line <b>CLAUDE_API_KEY=</b>, then start jobHunt again.</p><div style={{ marginTop: 16 }}><a className="button" href="https://platform.claude.com/settings/keys" target="_blank" rel="noopener noreferrer">Get an API key</a></div></Card>}
      <div className="two">
        <div className="stack">
          <Card title="Tokens used">
            <div className="scroll"><table className="counts"><thead><tr><th scope="col"><span className="hidden">When</span></th><th scope="col">Drafts</th><th scope="col">Sent</th><th scope="col">Written</th><th scope="col">Total</th><th scope="col">Cost</th></tr></thead>
              <tbody>{spans.map(([name, s]) => <tr key={name}><th scope="row">{name}</th><td>{count(s.uses)}</td><td>{count(s.in)}</td><td>{count(s.out)}</td><td><b>{count(s.in + s.out)}</b></td><td><b>{money(s.rupees)}</b></td></tr>)}</tbody></table></div></Card>
          <Card title="Every use">{!u.recent.length ? <p className="soft">Nothing yet. Each draft will be listed here with its tokens.</p>
            : <ul className="rows">{u.recent.map(r => <li key={r.id}><Row title={r.about || r.what} sub={new Date(r.at * 1000).toLocaleString('en-IN', { day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' })} /><div className="amount"><b>{count(r.in + r.out)} tokens</b><div className="soft">{count(r.in)} sent, {count(r.out)} written, {money(r.rupees)}</div></div></li>)}</ul>}
            {u.all.uses > u.recent.length && <p className="soft">The newest {u.recent.length} of {count(u.all.uses)}.</p>}</Card>
        </div>
        <div className="stack">
          <Card title="AI drafts"><CheckBox label="Let AI write first drafts" hint="Open questions on forms, emails to recruiters and referral messages. You check each one." on={u.on} fixed={busy} onFlip={turn} />
            <div style={{ marginTop: 12 }}><div className="row apart near"><b>This month</b><span className="soft">{count(m.uses)} of {plural(u.limit, 'draft')}</span></div><div className="bar" style={{ marginTop: 6 }}><i style={{ width: `${Math.min(100, 100 * m.uses / Math.max(1, u.limit))}%` }} /></div></div></Card>
          {u.ready && u.on && <Try onUsed={reload} />}
          <Card title="Last 7 days"><div className="stack tight">{u.days.map(d => <div key={d.day}><div className="row apart near"><b>{day(d.day, { weekday: 'short', day: 'numeric', month: 'short' })}</b><span className="soft">{count(d.tokens)} tokens</span></div><div className="bar" style={{ marginTop: 6 }}><i style={{ width: `${100 * d.tokens / most}%` }} /></div></div>)}</div></Card>
        </div>
      </div>
      <p className="soft">Costs are worked out from Claude's price list at ₹{u.dollar} to a dollar, before tax. Your bill in the Claude Console is the final figure.</p>
    </Page>
  );
}
