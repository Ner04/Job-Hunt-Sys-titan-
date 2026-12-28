import { useState } from 'react';
import { Plus } from 'lucide-react';
import { api, post } from '../../shared/api';
import { plural } from '../../shared/format';
import { useAction, useData } from '../../shared/shell';
import { type Settings } from '../../shared/types';
import { Card, CheckBox, Dialog, Empty, Field, Page, values } from '../../shared/ui';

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
