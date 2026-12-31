import { type ReactNode, useState } from 'react';
import { Play } from 'lucide-react';
import { post } from '../../shared/api';
import { cap, plural, when } from '../../shared/format';
import { useAction, useData, useShell } from '../../shared/shell';
import { type FullJob, type Resume } from '../../shared/types';
import { Card, Fit, Page } from '../../shared/ui';
import { useProfile } from '../profile/ProfilePage';
import { external, Notes, place, SaveButton, StatusPick, useMark } from './parts';

export function JobDetails({ j }: { j: FullJob }) {
  const { start, go, apply } = useShell();
  const [run, busy] = useAction(), mark = useMark(), me = useProfile(), [all, setAll] = useState(false);
  const bullets = [...me?.work ?? [], ...me?.projects ?? []].flatMap(w => (w.about ?? '').split('\n').filter(Boolean).map(t => ({ t, hits: j.haveSkills.filter(k => new RegExp('(?<![\\w])' + k.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + '(?!\\w)', 'i').test(t)) })));
  const best = bullets.filter(b => b.hits.length).sort((a, b) => b.hits.length - a.hits.length).slice(0, 3), unsaid = j.haveSkills.filter(k => !bullets.some(b => b.hits.includes(k)));
  const fact = (k: string, v: string) => <div><div className="soft">{k}</div><b>{v}</b></div>;
  return (
    <Page title={j.title} back={['Matches', 'matches']} sub={[j.company, place(j.location), j.posted && 'posted ' + when(j.posted)].filter(Boolean).join(', ')}
      actions={<>{['new', 'saved'].includes(j.status) && <SaveButton job={j} />}{external(j)}{j.canFill ? <button className="main" disabled={apply.on || !j.is_open} onClick={() => start(j.id)}><Play size={16} />Start Applying</button> : <button className="main" disabled={busy} onClick={() => run(() => mark(j.id, { status: 'applied' }), 'Marked as applied')}>I applied</button>}</>}>
      {j.warning && <p className="news bad">{j.warning}</p>}
      {!j.is_open && <p className="news">This job is no longer listed.</p>}
      {j.status === 'skipped' && <p className="news">Skipped: {j.reason}</p>}
      {j.full && <p className="news">{j.full}</p>}
      {!j.canFill && j.source !== 'manual' && <p className="soft">jobHunt cannot fill in {({ smartrecruiters: 'SmartRecruiters', workday: 'Workday' } as Record<string, string>)[j.source] ?? cap(j.source)} forms. Open the job page, apply there, then press I applied.</p>}
      <div className="two">
        <div className="stack">
          <Card title="Why it fits" side={<Fit job={j} />}><div className="grid three">{fact('Experience', j.min_years == null ? 'Not stated' : `Asks for ${j.min_years}+ years`)}{fact('Place', place(j.location) || 'Not stated')}{fact('Salary', j.pay ?? 'Not shown')}</div>
            {!!j.asked && <><div style={{ margin: '22px 0 10px' }}><b>{j.match != null && `${j.match}% match. `}You have {j.have} of the {plural(j.asked, 'skill')}</b></div><div className="row near">{j.haveSkills.map(k => <span className="chip" key={k}>{k}</span>)}{j.lackSkills.map(k => <span className="chip lack" key={k}>{k}</span>)}</div></>}</Card>
          {!!j.haveSkills.length && !!bullets.length && <Card title="Your resume for this job"><p className="soft">These points from your resume match what they ask for. Put them first.</p>
            <ul className="rows">{best.map(b => <li key={b.t}><div className="grow">{b.t}<div className="row near" style={{ marginTop: 6 }}>{b.hits.map(k => <span className="chip plain" key={k}>{k}</span>)}</div></div></li>)}</ul>
            {!!unsaid.length && <p><b>Not mentioned in your work yet:</b> {unsaid.join(', ')}. If you used {unsaid.length > 1 ? 'them' : 'it'} in a job, say where.</p>}</Card>}
          {j.description && <Card title="About the job"><p className="pre">{all || j.description.length < 900 ? j.description : j.description.slice(0, 800).trim() + '...'}</p>{!all && j.description.length >= 900 && <div style={{ marginTop: 12 }}><button onClick={() => setAll(true)}>Read all of it</button></div>}</Card>}
        </div>
        <div className="stack">
          {j.resume && <ResumeFor j={j} />}
          <Card title="The company"><dl className="pairs">{([['Name', j.company], ['Type', j.type], ['Industry', j.field], ['Open jobs', j.source === 'manual' ? undefined : j.openJobs]] as [string, ReactNode][]).filter(x => x[1]).map(([k, v]) => <div key={k}><dt>{k}</dt><dd>{v}</dd></div>)}</dl></Card>
          <Card title="Recruiter"><p className="soft">See if we have someone who hires at {j.company}.</p><div style={{ marginTop: 14 }}><button onClick={() => go('recruiters')}>Look for a recruiter</button></div></Card>
          {!['new', 'saved', 'skipped'].includes(j.status) && <Card title="Status"><StatusPick j={j} /></Card>}
          <Notes j={j} />
          {j.status !== 'ignored' && <div><button className="quiet" disabled={busy} onClick={() => run(() => mark(j.id, { status: 'ignored' }), 'Hidden').then(ok => ok && go('matches'))}>Not interested</button></div>}
        </div>
      </div>
    </Page>
  );
}

/** Which resume goes with this application, and why. */
function ResumeFor({ j }: { j: FullJob }) {
  const [all] = useData<Resume[]>('/resumes'), [run, busy] = useAction(), own = j.resume!.why.startsWith('you chose');
  if (!all) return null;
  return <Card title="Resume to send" side={<a className="see" href="#profile">All resumes</a>}>
    {all.length < 2 ? <b>{j.resume!.name}</b> : <select aria-label="Resume to send" disabled={busy} value={own ? j.resume!.id : 'auto'} onChange={e => run(() => post('/resumes/for/' + j.id, { resume: e.target.value === 'auto' ? null : +e.target.value }))}>
      <option value="auto">{own ? 'Choose for me' : `${j.resume!.name} (chosen for you)`}</option>{all.map(r => <option key={r.id} value={r.id}>{r.name}</option>)}</select>}
    {!own && j.resume!.why && <p className="soft" style={{ marginTop: 8 }}>{cap(j.resume!.why)}.</p>}</Card>;
}
