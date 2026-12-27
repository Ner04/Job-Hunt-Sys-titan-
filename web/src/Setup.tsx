import { useState, type FormEvent } from 'react';
import { api, get, post, type Parsed, type Profile, type Settings } from './api';
import { Logo, Steps } from './Metro';
import { Details, EMPTY, Links, merge, ResumeBox, saveProfile } from './Profile';
import { Field, useAction, useShell, values } from './ui';

type Role = { name: string; allow: string[]; block: string[]; skills: string };
const SENIOR = ['intern', 'internship', 'staff', 'principal', 'director', 'manager', 'architect'], AWAY = ['sales', 'support', 'solutions', 'customer', 'hardware', 'mechanical', 'electrical', 'network'];
const FRONT = ['frontend', 'front-end', 'front end'], MOBILE = ['android', 'ios', 'mobile'], TEST = ['qa', 'test', 'sdet'], DATA = ['data scientist', 'data engineer', 'data analyst'], DEV = ['engineer', 'developer', 'sde', 'swe'];
const ROLES: Role[] = [
  { name: 'Backend', allow: DEV, block: [...FRONT, ...MOBILE, ...TEST, ...DATA, 'designer', 'security'], skills: 'java, spring boot, microservices, sql, kafka, docker, aws' },
  { name: 'Frontend', allow: ['frontend', 'front-end', 'front end', 'ui', 'web', 'software engineer', 'sde'], block: ['backend', 'back-end', ...MOBILE, ...TEST, ...DATA], skills: 'react, typescript, javascript, css, next.js' },
  { name: 'Full stack', allow: DEV, block: [...MOBILE, ...TEST, ...DATA, 'security'], skills: 'react, node, typescript, java, sql, aws' },
  { name: 'Mobile', allow: ['android', 'ios', 'mobile', 'flutter', 'react native'], block: TEST, skills: 'kotlin, swift, flutter, react native' },
  { name: 'Data', allow: ['data', 'analytics', 'machine learning', 'ml'], block: ['data center', 'data centre', 'data entry'], skills: 'python, sql, spark, airflow, machine learning' },
  { name: 'DevOps', allow: ['devops', 'sre', 'site reliability', 'platform', 'infrastructure', 'cloud'], block: [], skills: 'kubernetes, terraform, aws, linux, ci/cd' },
  { name: 'Testing', allow: ['qa', 'test', 'sdet', 'quality'], block: [], skills: 'selenium, java, playwright, api testing' },
];
const CITIES = ['India', 'Bengaluru', 'Hyderabad', 'Pune', 'Delhi NCR', 'Mumbai', 'Chennai', 'Kolkata'];
/** Job boards spell the same city in several ways. */
const SPELLINGS: Record<string, string[]> = { India: ['india'], Bengaluru: ['bengaluru', 'bangalore'], 'Delhi NCR': ['delhi', 'ncr', 'noida', 'gurgaon', 'gurugram', 'ghaziabad', 'faridabad'] };
const split = (t: string) => t.split(/[\n,]/).map(x => x.trim()).filter(Boolean);

const citiesOf = (city: string) => CITIES.filter(c => c !== 'India' && (SPELLINGS[c] ?? [c.toLowerCase()]).some(x => city.toLowerCase().includes(x)));

/** First sign-in: the resume and links, a check of what was found, then which jobs to look for. */
export function Setup() {
  const { state } = useShell();
  const [step, setStep] = useState(1);
  const [p, setP] = useState<Profile>({ ...EMPTY, name: state.user.name, email: state.user.email });
  const [role, setRole] = useState(ROLES[0]);
  const [years, setYears] = useState('');
  const [skills, setSkills] = useState(ROLES[0].skills);
  const [cities, setCities] = useState(['India']);
  const [run, busy] = useAction();
  const steps = state.setup ? 3 : 2; // people who had already chosen their jobs only add their profile
  const set = (c: Partial<Profile>) => setP(o => ({ ...o, ...c }));
  const move = (n: number) => { setStep(n); scrollTo(0, 0); };

  function read(r: Parsed, name: string) {
    setP(o => merge(o, r, name));
    if (r.years) setYears(String(r.years));
    const found = ROLES.find(x => x.name === r.role);
    if (found) setRole(found);
    if (r.topSkills.length) setSkills(r.topSkills.join(', '));
    else if (found) setSkills(found.skills);
    const near = citiesOf(r.profile.city);
    if (near.length) setCities(['India', ...near]);
  }
  const finish = (e: FormEvent<HTMLFormElement>) => {
    const v = values(e), n = +years;
    run(async () => {
      const s = await get<Settings>('/settings');
      // Many listings give only the city, so India also means its larger cities.
      const places = [...(cities.includes('India') ? CITIES : cities).flatMap(c => SPELLINGS[c] ?? [c.toLowerCase()]), ...split(v.other).map(x => x.toLowerCase())];
      if (!places.length) throw new Error('Choose at least one location.');
      await saveProfile(p);
      await api('PUT', '/settings', { ...s, myYears: n, maxYears: Math.floor(n) + 1, titleAllow: role.allow, titleBlock: n < 1 ? [...role.block, ...AWAY, ...SENIOR.slice(2)] : [...role.block, ...AWAY, ...SENIOR],
        locations: [...new Set(places)], keywords: Object.fromEntries(split(skills).map((k, i) => [k.toLowerCase(), i < 3 ? 3 : 1])) });
      if (v.autostart) await post('/autostart', { on: true });
      if (v.starter) await post('/boards', { starter: true });
      location.hash = 'today';
    });
  };
  const top = (title: string, text: string) => <div><h1>{title}</h1><p className="soft">{text}</p></div>;
  const back = <button type="button" onClick={() => move(step - 1)}>Back</button>;

  return (
    <div className="setup">
      <aside><Logo /><Steps at={step} names={['About you', 'Check your details', 'Jobs to find'].slice(0, steps)} />
        <p>{['Your resume stays on this computer. We never see it.', 'Correct details now mean better matches and less typing later.', 'You can change all of this whenever you like.'][step - 1]}</p></aside>
      <main>
      {step === 1 && <form className="stack" onSubmit={e => { e.preventDefault(); run(() => api('POST', '/profile/check', p)).then(ok => ok && move(2)); }}>
        {top(`Tell us about you, ${state.user.name.split(' ')[0]}`, 'Add your resume and links. jobHunt fills in your details and suggests jobs to match, so there is little left to type.')}
        <ResumeBox file={p.resume} onRead={read} />
        <Links p={p} set={set} />
        <div className="acts"><button className="main" disabled={busy}>{p.resume ? 'Check my details' : 'Continue without a resume'}</button></div>
      </form>}
      {step === 2 && <form className="stack" onSubmit={e => { e.preventDefault(); run(() => steps === 2 ? saveProfile(p) : api('POST', '/profile/check', p)).then(ok => ok && steps === 3 && move(3)); }}>
        {top(p.resume ? 'Is this right?' : 'Your details', p.resume ? 'This came from your resume. Fix anything that was read wrongly.' : 'Fill in what you like now. You can add the rest later under Profile.')}
        <Details p={p} set={set} />
        <div className="acts">{back}<button className="main" disabled={busy}>{steps === 2 ? 'Save profile' : 'Looks right'}</button></div>
      </form>}
      {step === 3 && <form className="stack" onSubmit={finish}>
        {top('Which jobs should we find?', p.resume ? 'Suggested from your resume. You can change it any time in Settings.' : 'You can change this any time in Settings.')}
        <fieldset><legend>Kind of work</legend><div className="choices">{ROLES.map(r => <label key={r.name}><input type="radio" name="role" checked={role === r} onChange={() => { setRole(r); if (!p.resume) setSkills(r.skills); }} /><span>{r.name}</span></label>)}</div></fieldset>
        <Field label="Your years of experience" hint={(p.resume && years ? 'Counted from the dates on your resume, without internships. ' : '') + 'Jobs asking for about two years more than this are skipped.'}><input type="number" min={0} max={40} step="0.1" required value={years} onChange={e => setYears(e.target.value)} /></Field>
        <Field label="Your main skills" hint="Most important first. Jobs that mention the first three rank highest."><input required value={skills} onChange={e => setSkills(e.target.value)} /></Field>
        <fieldset><legend>Where</legend><div className="choices">{CITIES.map(c => <label key={c}><input type="checkbox" checked={cities.includes(c)} onChange={e => setCities(e.target.checked ? [...cities, c] : cities.filter(x => x !== c))} /><span>{c}</span></label>)}</div></fieldset>
        <Field label="Other places (optional)"><input name="other" placeholder="Remote, Singapore" /></Field>
        <label className="check"><input type="checkbox" name="starter" defaultChecked /> Start with about 60 tech companies</label>
        {state.autostart !== null && <label className="check"><input type="checkbox" name="autostart" defaultChecked /> Start jobHunt when I sign in to this computer, so reminders keep coming</label>}
        <div className="acts">{back}<button className="main" disabled={busy}>Show me jobs</button></div>
      </form>}
      </main>
    </div>
  );
}
