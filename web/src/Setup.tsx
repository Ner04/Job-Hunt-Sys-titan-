import { useEffect, useState } from 'react';
import { api, get, post, type Parsed, type Profile, type Settings } from './api';
import { Details, EMPTY, merge, ResumeBox, saveProfile } from './Profile';
import { CheckBox, Chips, Choice, Field, Logo, Page, useAction, useData, useShell } from './ui';

const DEV = ['engineer', 'developer', 'sde', 'swe'];
/** Words in a job title that belong to one kind of work. Titles without any of them are ordinary software jobs. */
const OWN: Record<string, string[]> = {
  Backend: ['backend', 'back-end', 'back end'], Frontend: ['frontend', 'front-end', 'front end'], 'Full stack': ['full stack', 'full-stack', 'fullstack'], Mobile: ['android', 'ios', 'mobile', 'flutter', 'react native'],
  Data: ['data engineer', 'data scientist', 'data analyst', 'analytics'], 'AI and machine learning': ['machine learning', 'ml', 'ai', 'deep learning'], 'DevOps and cloud': ['devops', 'sre', 'site reliability', 'infrastructure', 'cloud'],
  Testing: ['qa', 'test', 'sdet', 'quality'], Security: ['security'],
};
const ROLES = Object.keys(OWN), SENIOR = ['intern', 'internship', 'staff', 'principal', 'director', 'manager', 'architect'], AWAY = ['sales', 'support', 'solutions', 'customer', 'hardware', 'mechanical', 'electrical', 'network', 'designer'];
const TYPES = ['Big tech (MAANG level)', 'Product-based', 'Mid-size product', 'Startups', 'Service-based'];
const FIELDS = ['Any industry', 'Banking', 'Fintech', 'Insurance', 'Media and entertainment', 'E-commerce', 'Software and cloud', 'Healthcare', 'Education', 'Travel', 'Gaming', 'Telecom'];
const PLACES = ['Anywhere in India', 'Bengaluru', 'Hyderabad', 'Pune', 'Delhi NCR', 'Mumbai', 'Chennai', 'Kolkata', 'Remote'];
/** Job boards spell the same city in several ways. */
const SPELLINGS: Record<string, string[]> = { Bengaluru: ['bengaluru', 'bangalore'], 'Delhi NCR': ['delhi', 'ncr', 'noida', 'gurgaon', 'gurugram', 'ghaziabad', 'faridabad'] };
const spelled = (p: string): string[] => p === PLACES[0] ? ['india', ...PLACES.slice(1, -1).flatMap(spelled)] : SPELLINGS[p] ?? [p.toLowerCase()];
const FROM_RESUME: Record<string, string> = { DevOps: 'DevOps and cloud' };

/** What the simple choices mean for the search: words a title needs, and words that rule it out. */
function rules(roles: string[], years: number) {
  const general = roles.some(r => ['Backend', 'Full stack'].includes(r)), web = roles.includes('Full stack');
  const allow = [...general ? DEV : [], ...roles.flatMap(r => OWN[r]), ...roles.includes('Frontend') && !general ? ['ui', 'web', 'software engineer', 'sde'] : []];
  const skip = ['Mobile', 'Testing', 'Security', 'Data', ...web ? [] : ['Frontend'], ...general ? [] : ['Backend', 'Full stack']].filter(r => !roles.includes(r));
  return { titleAllow: [...new Set(allow)], titleBlock: [...skip.flatMap(r => OWN[r]), ...AWAY, ...years < 1 ? SENIOR.slice(2) : SENIOR] };
}

type Find = Pick<Settings, 'roles' | 'places' | 'types' | 'fields' | 'wanted'> & { years: string; now: string; low: string; high: string };
const num = (s: string) => s.trim() === '' ? null : +s;
const tooLow = (f: Find) => f.low !== '' && f.high !== '' && +f.high <= +f.low;

function find(s: Settings, f: Find): Settings {
  if (!f.roles.length) throw new Error('Choose at least one kind of work.');
  if (!f.places.length) throw new Error('Choose at least one place.');
  const years = +f.years;
  return { ...s, ...rules(f.roles, years), roles: f.roles, places: f.places, types: f.types, fields: f.fields, wanted: f.wanted, myYears: years, maxYears: Math.floor(years) + 1, locations: [...new Set(f.places.flatMap(spelled))], payNow: num(f.now), payLow: num(f.low), payHigh: num(f.high) };
}

function JobsToFind({ f, set, suggested }: { f: Find; set: (c: Partial<Find>) => void; suggested?: boolean }) {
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

/** First sign-in: the resume, a check of what was found, then which jobs to look for. */
export function Setup() {
  const { state, go } = useShell();
  const [step, setStep] = useState(1), [byHand, setByHand] = useState(false);
  const [p, setP] = useState<Profile>({ ...EMPTY, name: state.user.name, email: state.user.email });
  const [f, setF] = useState<Find>({ roles: [], places: [PLACES[0]], types: [], fields: [FIELDS[0]], wanted: [], years: '', now: '', low: '', high: '' });
  const [starter, setStarter] = useState(true), [auto, setAuto] = useState(true);
  const [run, busy] = useAction();
  const steps = state.setup ? 3 : 2; // people who had already chosen their jobs only add their profile
  const move = (n: number) => { setStep(n); scrollTo(0, 0); };
  function read(r: Parsed, name: string) {
    setP(o => merge(o, r, name)); setByHand(false);
    const role = FROM_RESUME[r.role] ?? r.role, city = r.profile.city.toLowerCase(), near = PLACES.slice(1).filter(c => spelled(c).some(x => city.includes(x)));
    setF(o => ({ ...o, years: r.years ? String(r.years) : o.years, roles: ROLES.includes(role) ? [role] : o.roles, places: near.length ? [PLACES[0]] : o.places }));
  }
  const finish = () => run(async () => {
    const s = await get<Settings>('/settings'), next = find(s, f);
    next.keywords = Object.fromEntries(p.skills.slice(0, 15).map((k, i) => [k.toLowerCase(), i < 3 ? 3 : 1]));
    await saveProfile(p);
    await api('PUT', '/settings', next);
    if (auto && state.autostart !== null) await post('/autostart', { on: true });
    if (starter) await post('/boards', { starter: true });
    go('today');
  });
  const top = (title: string, text?: string) => <div><h1>{title}</h1>{text && <p>{text}</p>}</div>, back = <button type="button" onClick={() => move(step - 1)}>Back</button>;
  return (
    <div className="setup">
      <aside><Logo /><ol className="steps">{['Your resume', 'Your details', 'Jobs to find'].slice(0, steps).map((n, i) => <li key={n} className={i + 1 < step ? 'past' : i + 1 === step ? 'here' : ''} aria-current={i + 1 === step ? 'step' : undefined}>{n}</li>)}</ol></aside>
      <main>
        {step === 1 && <form className="stack loose" onSubmit={e => { e.preventDefault(); move(2); }}>
          {top('Start with your resume', 'jobHunt reads it and fills in your details, so there is little left to type.')}
          <ResumeBox file={p.resume} onRead={read} />
          {p.resume ? <div><button className="main start">Check my details</button></div> : <><p className="or">no resume right now?</p>
            <div className="row apart"><div className="grow"><b>Fill in your details yourself</b><div className="soft">It takes a few minutes. You can add a resume later.</div></div><button type="button" onClick={() => { setByHand(true); move(2); }}>Fill in my details</button></div></>}
        </form>}
        {step === 2 && <form className="stack loose" onSubmit={e => { e.preventDefault(); run(() => steps === 2 ? saveProfile(p) : api('POST', '/profile/check', p)).then(ok => ok && steps === 3 && move(3)); }}>
          {byHand ? top('Your details', 'Fill in what you can now. You can add the rest later under Profile.') : top('Is this right?', 'This came from your resume. Fix anything that was read wrongly.')}
          <Details p={p} set={c => setP(o => ({ ...o, ...c }))} />
          <div className="row">{back}<button className="main start" disabled={busy}>{steps === 2 ? 'Save profile' : byHand ? 'Continue' : 'Looks right'}</button></div>
        </form>}
        {step === 3 && <form className="stack loose" onSubmit={e => { e.preventDefault(); finish(); }}>
          {top('Which jobs should we find?')}
          <JobsToFind f={f} set={c => setF(o => ({ ...o, ...c }))} suggested={!!p.resume && !!f.roles.length} />
          <div className="part"><CheckBox label="Start with about 60 tech companies" on={starter} onFlip={setStarter} />{state.autostart !== null && <CheckBox label="Start jobHunt when I sign in to this computer" on={auto} onFlip={setAuto} />}</div>
          <div className="row">{back}<button className="main start" disabled={busy || tooLow(f)}>Show me jobs</button></div>
        </form>}
      </main>
    </div>
  );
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
