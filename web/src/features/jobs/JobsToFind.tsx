import { useEffect, useState } from 'react';
import { api } from '../../shared/api';
import { useAction, useData, useShell } from '../../shared/shell';
import { type Settings } from '../../shared/types';
import { Chips, Choice, Field, Page } from '../../shared/ui';
import { FIELDS, type Find, find, num, PLACES, ROLES, tooLow, TYPES } from './rules';

export function JobsToFind({ f, set, suggested }: { f: Find; set: (c: Partial<Find>) => void; suggested?: boolean }) {
  /** The broad choice and the exact ones rule each other out. */
  const broad = (all: string[], had: string[], next: string[]) => next.includes(all[0]) && !had.includes(all[0]) ? [all[0]] : next.filter(x => x !== all[0] || next.length === 1);
  const pay = (k: 'now' | 'low' | 'high', label: string) => <Field label={label}><span className="unit"><input type="number" min={0} max={10000} step="0.1" value={f[k]} onChange={e => set({ [k]: e.target.value })} /><em>LPA</em></span></Field>;
  return <>
    <div className="part"><h2>Your work</h2><Choice legend="Kind of work" hint={suggested ? 'Suggested from your resume.' : undefined} all={ROLES} on={f.roles} onPick={roles => set({ roles })} />
      <div style={{ maxWidth: 220 }}><Field label="Years of experience"><span className="unit"><input type="number" min={0} max={40} step="0.1" required value={f.years} onChange={e => set({ years: e.target.value })} /><em>years</em></span></Field></div></div>
    <div className="part"><h2>Salary</h2><p className="soft">Yearly, in lakhs (LPA). It is only suggested when a form asks. Many listings do not show pay, so those still appear.</p>
      <div className="grid three">{pay('now', 'Current salary (optional)')}{pay('low', 'Expected, from')}{pay('high', 'Expected, up to')}</div>{tooLow(f) && <p className="error" role="alert">The higher amount should be more than the lower one.</p>}</div>
    <div className="part"><h2>Companies</h2><Choice legend="Type of company" all={TYPES} on={f.types} onPick={types => set({ types })} /><Choice legend="Industry" all={FIELDS} on={f.fields} onPick={next => set({ fields: broad(FIELDS, f.fields, next) })} />
      <Chips label="Companies you want most (optional)" hint="Their jobs go to the top of your list." list={f.wanted} onChange={wanted => set({ wanted })} /></div>
    <div className="part"><h2>Places</h2><Choice legend="Where you want to work" all={PLACES} on={f.places} onPick={next => set({ places: broad(PLACES, f.places, next) })} /></div>
  </>;
}

const words = (t: string) => [...new Set(t.split(/[\n,]/).map(x => x.trim()).filter(Boolean))];

/** The same choices again, any time later, with the exact rules underneath for those who want them. */
export function JobsPage() {
  const { go } = useShell();
  const [s] = useData<Settings>('/settings');
  const [f, setF] = useState<Find>(), [exact, setExact] = useState<Record<string, string>>();
  const [run, busy] = useAction();
  useEffect(() => { if (s && !f) setF({ roles: s.roles, places: s.places, types: s.types, fields: s.fields, wanted: s.wanted, years: String(s.myYears), now: String(s.payNow ?? ''), low: String(s.payLow ?? ''), high: String(s.payHigh ?? '') }); }, [s, f]);
  if (!s || !f) return null;
  const save = () => run(async () => {
    // Exact rules win when they were changed by hand; otherwise they follow the simple choices.
    const old = !f.roles.length && exact, next = old ? { ...s, types: f.types, fields: f.fields, wanted: f.wanted, places: f.places, myYears: +f.years, payNow: num(f.now), payLow: num(f.low), payHigh: num(f.high) } : find(s, f);
    if (exact) {
      const keywords: Record<string, number> = {};
      for (const w of words(exact.keywords)) { const m = w.match(/^(.*?)\s*[:=]\s*(\d+)$/); keywords[(m ? m[1] : w).toLowerCase()] = m ? +m[2] : 1; }
      Object.assign(next, { titleAllow: words(exact.titleAllow), titleBlock: words(exact.titleBlock), locations: words(exact.locations), maxYears: +exact.maxYears, keywords });
    }
    await api('PUT', '/settings', next);
    go('settings');
  }, 'Saved. Your matches are up to date.');
  const change = (c: Partial<Find>) => { setF({ ...f, ...c }); if (exact && (c.roles || c.places || c.years)) setExact(undefined); };
  const open = () => { const n = f.roles.length && f.places.length ? find(s, f) : s, same = JSON.stringify([f.roles, f.places, +f.years]) === JSON.stringify([s.roles, s.places, s.myYears]) ? s : n; setExact({ titleAllow: same.titleAllow.join(', '), titleBlock: same.titleBlock.join(', '), locations: same.locations.join(', '), maxYears: String(same.maxYears), keywords: Object.entries(s.keywords).map(([k, n]) => `${k}: ${n}`).join(', ') }); };
  const area = (k: string, label: string, hint?: string) => <Field label={label} hint={hint}><textarea rows={2} value={exact![k]} onChange={e => setExact({ ...exact, [k]: e.target.value })} /></Field>;
  return (
    <Page title="Jobs to find" back={['Settings', 'settings']}>
      <form className="card stack loose" onSubmit={e => { e.preventDefault(); save(); }}>
        <JobsToFind f={f} set={change} />
        <div className="part"><h2>Exact rules</h2>{exact ? <>
          {area('titleAllow', 'A title needs one of these words')}{area('titleBlock', 'Skip titles with these words')}{area('locations', 'Places, as job boards write them')}
          <div style={{ maxWidth: 260 }}><Field label="Skip jobs asking for more than"><span className="unit"><input type="number" min={0} max={40} required value={exact.maxYears} onChange={e => setExact({ ...exact, maxYears: e.target.value })} /><em>years</em></span></Field></div>
          {area('keywords', 'Skills and their weight', 'A higher number moves jobs that mention the skill further up.')}</> : <div><button type="button" onClick={open}>Show the exact rules</button></div>}</div>
        <div className="row"><button className="main" disabled={busy || tooLow(f)}>Save</button><button type="button" onClick={() => go('settings')}>Cancel</button></div>
      </form>
    </Page>
  );
}
