import { useEffect, useState } from 'react';
import { get } from '../../shared/api';
import { day, plural, safeUrl } from '../../shared/format';
import { useAction, useData, useShell } from '../../shared/shell';
import { type Profile, type Settings } from '../../shared/types';
import { Badge, Card, Page } from '../../shared/ui';
import { Details, EMPTY, merge, ResumeBox, saveProfile } from './Details';
import { Resumes } from './Resumes';

const month = (m: string) => m ? day(m + '-01', { month: 'short', year: 'numeric' }) : '';

export function ProfilePage() {
  const { state, go } = useShell();
  const [data, again] = useData<{ profile: Profile | null }>('/profile');
  const [s] = useData<Settings>('/settings');
  const [p, setP] = useState<Profile>();
  const [run, busy] = useAction();
  if (!data || !s) return null;
  const me = data.profile ?? EMPTY;
  if (p) return (
    <Page title="Edit your details" back={['Profile', 'profile']}>
      <form className="card stack loose" onSubmit={e => { e.preventDefault(); run(() => saveProfile(p), 'Profile saved').then(ok => { if (ok) { setP(undefined); again(); scrollTo(0, 0); } }); }}>
        <ResumeBox small file={p.resume} onRead={(r, name) => setP(o => merge(o!, r, name))} />
        <Details p={p} set={c => setP(o => ({ ...o!, ...c }))} />
        <div className="row"><button className="main" disabled={busy}>Save profile</button><button type="button" onClick={() => setP(undefined)}>Cancel</button></div>
      </form>
    </Page>
  );
  const now = me.work[0], link = (u: string) => safeUrl(u) ? <a href={u} target="_blank" rel="noopener noreferrer">{u.replace(/^https?:\/\/(www\.)?/, '')}</a> : '';
  const facts: [string, React.ReactNode][] = [['Email', me.email], ['Phone', me.phone], ['LinkedIn', link(me.linkedin)], ['GitHub', link(me.github)], ['Portfolio', link(me.portfolio)]];
  return (
    <Page title="Profile" actions={<button className="main" onClick={() => setP(me)}>Edit details</button>}>
      <div className="two">
        <div className="stack">
          <Card><div className="row"><Badge name={me.name || state.user.name} round /><div className="grow"><h2>{me.name || state.user.name}</h2><div className="soft">{[now?.title, me.city, plural(s.myYears, 'year')].filter(Boolean).join(', ')}</div></div></div>
            <dl className="pairs" style={{ marginTop: 16 }}>{facts.filter(f => f[1]).map(([k, v]) => <div key={k}><dt>{k}</dt><dd>{v}</dd></div>)}</dl></Card>
          <Card title="Work">{!me.work.length && <p className="soft">Nothing here yet.</p>}<ul className="rows">{me.work.map((w, i) => <li key={i}><div className="grow"><b>{w.title}</b><div className="soft">{[w.company, w.from && `${month(w.from)} to ${w.to ? month(w.to) : 'now'}`].filter(Boolean).join(', ')}</div>{w.about && <p className="pre" style={{ marginTop: 8 }}>{w.about}</p>}</div></li>)}</ul></Card>
          {!!me.projects.length && <Card title="Projects"><ul className="rows">{me.projects.map((x, i) => <li key={i}><div className="grow"><b>{x.name}</b><div className="soft">{x.tech}</div>{x.link && <div>{link(x.link)}</div>}{x.about && <p className="pre" style={{ marginTop: 8 }}>{x.about}</p>}</div></li>)}</ul></Card>}
          <Card title="Education">{!me.education.length && <p className="soft">Nothing here yet.</p>}<ul className="rows">{me.education.map((e, i) => <li key={i}><div className="grow"><b>{e.degree}</b><div className="soft">{[e.school, e.years, e.grade].filter(Boolean).join(', ')}</div></div></li>)}</ul></Card>
        </div>
        <div className="stack">
          <Resumes main={me.resume} onReplace={() => setP(me)} />
          <Card title="Skills">{me.skills.length ? <div className="row near">{me.skills.map(k => <span className="chip" key={k}>{k}</span>)}</div> : <p className="soft">Nothing here yet.</p>}</Card>
          <Card title="Saved answers"><p className="soft">{plural(state.answers, 'answer')}, used to fill in forms.</p><div style={{ marginTop: 14 }}><button onClick={() => go('answers')}>See my answers</button></div></Card>
        </div>
      </div>
    </Page>
  );
}

/** Loads the profile once, for pages that only read it. */
export function useProfile() {
  const [p, setP] = useState<Profile | null>(null);
  useEffect(() => { get<{ profile: Profile | null }>('/profile').then(r => setP(r.profile), () => {}); }, []);
  return p;
}
