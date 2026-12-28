import { useEffect, useState } from 'react';
import { Copy } from 'lucide-react';
import { ApiError, post } from '../../shared/api';
import { day, plural } from '../../shared/format';
import { useAction, useData, useShell } from '../../shared/shell';
import { type Job, type Profile } from '../../shared/types';
import { Badge, Card, Empty, Page, Row, SearchBox } from '../../shared/ui';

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
  const [jobs] = useData<Job[]>('/jobs?view=tracker&q=');
  const [mine] = useData<{ profile: Profile }>('/profile');
  const [run, busy] = useAction();
  useEffect(() => {
    let live = true;
    const t = setTimeout(() => post<Found>('/recruiters/search', { q }).then(f => { if (live) { setFound(f); setProblem(''); } }, (e: ApiError) => { if (live) setProblem(e.message); }), q ? 250 : 0);
    return () => { live = false; clearTimeout(t); };
  }, [q, version]);
  const act = (what: string, id?: number, done?: string) => run(() => post('/recruiters/' + what, { id }), done);
  const box = <SearchBox label="Company, role or city" value={q} onChange={setQ} />;
  if (problem && !found) return <Page title="Recruiters"><Empty title="Recruiters need a connection">{problem}</Empty></Page>;
  if (!found) return <Page title="Recruiters" actions={box} />;
  const { plan, people, total, asked } = found, saved = new Set(jobs?.filter(j => ['saved', 'draft', 'applied'].includes(j.status)).map(j => j.company.toLowerCase()));
  const groups: [string, Person[]][] = [['For jobs you saved', people.filter(p => saved.has(p.company.toLowerCase()))], ['All recruiters', people.filter(p => !saved.has(p.company.toLowerCase()))]];
  return (
    <Page title="Recruiters" sub={plan ? `${plural(plan.left, 'contact')} left this month` : 'Work emails of people who hire, so you can ask them directly.'} actions={box}>
      {!people.length && <Empty title={q ? 'No results' : 'No recruiters yet'}>{q ? `No recruiter matches "${q}".` : 'Contacts will appear here once they are added.'}</Empty>}
      {groups.map(([name, list]) => !!list.length && <Card key={name} title={name}><ul className="rows">{list.map(p => (
        <li key={p.id}><Row mark={<Badge name={p.company} />} title={p.name ?? p.company} sub={[p.title, p.name && p.company, p.location].filter(Boolean).join(', ')}>{p.email && <div>{p.email}</div>}<div className="soft">Updated {day(p.updated)}</div></Row>
          {p.email ? <div className="row near">
            {mine?.profile && <a className="button" href={draft(p, mine.profile)}>Write email</a>}
            <button aria-label={'Copy the email of ' + p.name} onClick={() => navigator.clipboard.writeText(p.email!).then(() => toast('Email copied'), () => toast('Could not copy. Select the address instead.'))}><Copy size={16} />Copy</button>
            <button className="quiet" disabled={busy} onClick={async () => { if (await ask(`Report ${p.email} as wrong? Do this if your email bounced or the person has left.`, 'Report')) act('wrong', p.id, 'Thank you. We will check it.'); }}>Wrong address</button>
          </div> : plan && <button disabled={busy || !plan.left} onClick={() => act('show', p.id)}>Show email</button>}</li>))}</ul></Card>)}
      {total > people.length && <p className="soft">Showing {people.length} of {total}. Search to narrow the list.</p>}
      {plan ? <Card title="Your Recruiter plan"><p className="soft">Runs until {day(plan.until, { day: 'numeric', month: 'long', year: 'numeric' })}.</p></Card>
        : <Card title="Recruiter plan" side={asked ? <b role="status">We have noted your interest</b> : <button className="main" disabled={busy} onClick={() => act('interest', undefined, 'Noted')}>I want this plan</button>}><p className="soft">See names and work emails, up to 100 a month, with a first draft written from your profile. You send every email yourself. The plan is not on sale yet.</p></Card>}
    </Page>
  );
}
