import { useEffect, useState } from 'react';
import { Copy, Search } from 'lucide-react';
import { ApiError, day, plural, post, type Profile } from './api';
import { Badge } from './Metro';
import { Empty, Page, useAction, useData, useShell } from './ui';

type Person = { id: number; company: string; title: string; location: string; updated: string; name: string | null; email: string | null };
type Found = { plan: { until: string; left: number } | null; asked: boolean; total: number; people: Person[] };

/** A first draft in the person's own mail app. They read it, change it and send it themselves. */
function draft(p: Person, me: Profile) {
  const skills = me.skills.slice(0, 3), role = me.work[0]?.title;
  const text = [
    `Hi ${p.name!.split(' ')[0]},`,
    `I'm ${me.name}${role ? `, working as ${/^[aeiou]/i.test(role) ? 'an' : 'a'} ${role}` : ''}${skills.length ? `, mostly with ${new Intl.ListFormat('en').format(skills)}` : ''}. I'd like to join ${p.company}. Is there an open role that could suit me, or someone else I should ask?`,
    [me.linkedin, me.github, me.portfolio].filter(Boolean).join('\n'),
    `Thank you,\n${[me.name, me.phone].filter(Boolean).join('\n')}`,
  ].filter(Boolean).join('\n\n');
  return `mailto:${encodeURIComponent(p.email!)}?subject=${encodeURIComponent(`${role || 'Open roles'} at ${p.company}`)}&body=${encodeURIComponent(text.replace(/\n/g, '\r\n'))}`;
}

export function Recruiters() {
  const { toast, ask, version } = useShell();
  const [q, setQ] = useState(''), [found, setFound] = useState<Found>(), [problem, setProblem] = useState('');
  const [mine] = useData<{ profile: Profile }>('/profile');
  const [run, busy] = useAction();
  useEffect(() => {
    let live = true;
    const t = setTimeout(() => post<Found>('/recruiters/search', { q }).then(f => { if (live) { setFound(f); setProblem(''); } }, (e: ApiError) => { if (live) setProblem(e.message); }), q ? 250 : 0);
    return () => { live = false; clearTimeout(t); };
  }, [q, version]);
  const act = (what: string, id?: number, done?: string) => run(() => post('/recruiters/' + what, { id }), done);
  if (problem && !found) return <Page title="Recruiters"><Empty title="Recruiters need a connection">{problem}</Empty></Page>;
  if (!found) return <Page title="Recruiters">{null}</Page>;
  const { plan, people, total, asked } = found;
  return (
    <Page title="Recruiters" sub={plan ? `${plural(plan.left, 'contact')} left this month. Your plan runs until ${day(plan.until, { day: 'numeric', month: 'long', year: 'numeric' })}.` : 'Work emails of people who hire, so you can ask them directly.'}
      actions={<label className="search"><Search size={16} /><input type="search" aria-label="Search recruiters" placeholder="Company, role or city" value={q} onChange={e => setQ(e.target.value)} /></label>}>
      {!plan && <section className="card offer">
        <div><h2>Recruiter plan</h2><p className="soft">See names and work emails, up to 100 a month, with a first draft written from your profile. You send every email yourself. The plan is not on sale yet.</p></div>
        {asked ? <b role="status">We have noted your interest</b> : <button className="main" disabled={busy} onClick={() => act('interest', undefined, 'Noted')}>I want this plan</button>}
      </section>}
      {!people.length && <Empty title={q ? 'No results' : 'No recruiters yet'}>{q ? `No recruiter matches "${q}".` : 'Contacts will appear here once they are added.'}</Empty>}
      {!!people.length && <ul className="rows">{people.map(p => (
        <li key={p.id}><Badge name={p.company} />
          <div className="grow"><b>{p.name ?? p.company}</b>
            <div className="meta">{[p.title, p.name && p.company, p.location, 'Updated ' + day(p.updated)].filter(Boolean).join(' · ')}</div>
            {p.email && <div>{p.email}</div>}</div>
          {p.email ? <div className="acts">
            {mine?.profile && <a className="button" href={draft(p, mine.profile)}>Write email</a>}
            <button className="icon" aria-label={'Copy the email of ' + p.name} title="Copy email" onClick={() => navigator.clipboard.writeText(p.email!).then(() => toast('Email copied'), () => toast('Could not copy. Select the address instead.'))}><Copy size={16} /></button>
            <button className="quiet" disabled={busy} onClick={async () => { if (await ask(`Report ${p.email} as wrong? Do this if your email bounced or the person has left.`, 'Report')) act('wrong', p.id, 'Thank you. We will check it.'); }}>Wrong address</button>
          </div> : plan && <button disabled={busy || !plan.left} onClick={() => act('show', p.id)}>Show email</button>}
        </li>))}</ul>}
      {total > people.length && <p className="soft">Showing {people.length} of {total}. Search to narrow the list.</p>}
    </Page>
  );
}
