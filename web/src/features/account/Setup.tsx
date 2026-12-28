import { useState } from 'react';
import { api, get, post } from '../../shared/api';
import { useAction, useShell } from '../../shared/shell';
import { type Parsed, type Profile, type Settings } from '../../shared/types';
import { CheckBox, Logo } from '../../shared/ui';
import { JobsToFind } from '../jobs/JobsToFind';
import { FIELDS, type Find, find, PLACES, ROLES, spelled, tooLow } from '../jobs/rules';
import { Details, merge, ResumeBox, saveProfile, EMPTY } from '../profile/Details';

const FROM_RESUME: Record<string, string> = { DevOps: 'DevOps and cloud' };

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
