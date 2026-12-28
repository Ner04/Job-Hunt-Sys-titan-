import { useData } from '../../shared/shell';
import { type FullJob } from '../../shared/types';
import { ApplicationPage } from '../tracker/ApplicationPage';
import { InterviewPage } from '../tracker/InterviewPage';
import { JobDetails } from './JobDetails';

const EARLY = ['new', 'skipped', 'ignored', 'saved', 'draft'];

/** The same address shows a job, an application or an interview, whichever it is now. */
export function JobPage({ id, part }: { id: number; part?: string }) {
  const [j] = useData<FullJob>('/jobs/' + id);
  if (!j || j.id !== id) return null;
  return part === 'interview' ? <InterviewPage j={j} /> : EARLY.includes(j.status) ? <JobDetails j={j} /> : <ApplicationPage j={j} />;
}
