export class ApiError extends Error {
  constructor(message: string, readonly status: number, readonly code = '') { super(message); }
}
export const signedOut = new EventTarget();

export async function api<T>(method: string, path: string, body?: unknown): Promise<T> {
  let r: Response;
  try {
    r = await fetch('/api' + path, {
      method, headers: method === 'GET' ? {} : { 'X-JobHunt': '1' },
      body: body === undefined ? undefined : typeof body === 'string' || body instanceof Blob ? body : JSON.stringify(body),
    });
  } catch { throw new ApiError('jobHunt is not running. Open the app again.', 0); }
  const data = await r.json().catch(() => ({}));
  if (!r.ok) {
    if (r.status === 401 && data.code === 'signed_out') signedOut.dispatchEvent(new Event('out'));
    throw new ApiError(data.error ?? 'Something went wrong.', r.status, data.code);
  }
  return data;
}
/** Sends the file as it is; the app on this computer reads it. */
export async function readResume(file: File): Promise<Parsed> {
  if (file.size > 5_000_000) throw new ApiError('That file is larger than 5 MB.', 400);
  return api<Parsed>('POST', '/resume', file);
}
export const get = <T,>(path: string) => api<T>('GET', path);
export const post = <T,>(path: string, body: unknown = {}) => api<T>('POST', path, body);

export type User = { id: string; email: string; name: string; password: boolean };
export type Job = {
  id: number; source: string; company: string; title: string; location: string | null; url: string | null; posted: string; min_years: number | null; score: number;
  status: string; reason: string | null; is_open: number; applied_on: string | null; notes: string | null; channel: string | null; fit: 'good' | 'stretch' | 'long' | 'unknown';
  reposted?: number; asked?: number; have?: number; pay?: string | null; warning?: string | null; wanted?: boolean; type?: string; field?: string; first_seen?: string;
};
/** One job, with everything its own page shows. */
export type FullJob = Job & {
  description: string; history: { at: string; status: string; note: string }[]; haveSkills: string[]; lackSkills: string[]; openJobs: number; canFill: boolean; tasks: Task[];
  sentAt?: string; sentAnswers?: Record<string, string>; prepare?: { examples?: string; done?: string[] };
};
export type Task = { id: number; title: string; kind: string; due: string | null; done: string | null; subject: string | null; addr: string | null; job_id?: number | null };
export type Mail = { id: number; at: string; addr: string; subject: string; kind: string; who: string; title: string; channel: string; n: number; tracked?: boolean; job?: Job };
export type Gmail = { email: string | null; busy: boolean; error: string; last: string | null };
export type State = {
  status: Record<string, number>; boards: number; appliedWeek: number; appliedToday: number; answers: number; tasks: number; inbox: number; skipReasons: { reason: string; n: number }[]; applying: boolean;
  progress: { busy: boolean; doing: string; done: number; total: number; result: string }; lastSearch: string | null; statuses: string[]; channels: string[]; gmail: Gmail; user: User;
  setup: boolean; profile: boolean; version: string; update: { version: string; url: string; notes: string } | null; autostart: boolean | null; google: boolean;
};
export type Settings = {
  maxYears: number; myYears: number; titleAllow: string[]; titleBlock: string[]; locations: string[]; keywords: Record<string, number>; dailySearch: boolean; dailyTime: string;
  reminders: boolean; report: boolean; reportTime: string; reportEmail: boolean; ignoreSenders: string[];
  roles: string[]; places: string[]; payNow: number | null; payLow: number | null; payHigh: number | null; types: string[]; fields: string[]; wanted: string[];
  dailyCap: number; bell: boolean; warn: boolean; askPay: boolean; askPersonal: boolean; askLong: boolean;
};
export type Work = { company: string; title: string; from: string; to: string; now: boolean; about: string };
export type Study = { school: string; degree: string; years: string };
export type Profile = { name: string; email: string; phone: string; city: string; linkedin: string; github: string; portfolio: string; skills: string[]; work: Work[]; education: Study[]; resume: string };
export type Parsed = { profile: Profile; years: number; role: string; topSkills: string[] };
export type Answer = { name: string; label: string; kind: 'text' | 'long' | 'one' | 'many' | 'file'; options: string[]; required: boolean; value: string; from: 'Profile' | 'Saved' | 'You' | 'Empty'; used: number };
export type Apply = {
  on: boolean; paused: boolean; wait: '' | 'ask' | 'review' | 'help'; at: number; total: number; sent: number; kept: number; version: number; help: string;
  log: { n: number; kind: 'job' | 'log' | 'ask' | 'me' | 'good'; at: string; text: string; company?: string }[]; job?: { id: number; title: string; company: string };
  question?: { name: string; label: string; kind: Answer['kind']; options: string[]; suggestion: string; remember: boolean }; answers: Answer[];
};

export const STATUS: Record<string, string> = { new: 'Not decided', saved: 'Saved', draft: 'Draft', applied: 'Applied', assessment: 'Assessment', interview: 'Interview', offer: 'Offer', rejected: 'Rejected', ignored: 'Not interested', skipped: 'Skipped' };
export const CHANNEL: Record<string, string> = { company: 'Company site', linkedin: 'LinkedIn', naukri: 'Naukri', email: 'Recruiter email', referral: 'Referral', other: 'Other' };
export const FIT = { good: 'Good fit', stretch: 'Stretch', long: 'Long shot', unknown: 'Years not stated' };
export const day = (d?: string | null, o: Intl.DateTimeFormatOptions = { day: 'numeric', month: 'short' }) => d ? new Date(d.slice(0, 10) + 'T12:00').toLocaleDateString('en-IN', o) : '';
export const time = (d: string) => new Date(d).toLocaleTimeString('en-IN', { hour: 'numeric', minute: '2-digit' });
export const when = (d: string) => { const n = Math.round((new Date(d.slice(0, 10) + 'T12:00').getTime() - new Date().setHours(12, 0, 0, 0)) / 864e5); return n === 0 ? 'today' : n === -1 ? 'yesterday' : n === 1 ? 'tomorrow' : n > 1 && n < 7 ? day(d, { weekday: 'long' }) : day(d); };
export const cap = (s: string) => s.charAt(0).toUpperCase() + s.slice(1);
export const iso = (d: Date) => new Date(d.getTime() - d.getTimezoneOffset() * 6e4).toISOString();
export const plural = (n: number, one: string, many = one + 's') => `${n} ${n === 1 ? one : many}`;
export const safeUrl = (u?: string | null) => /^https?:\/\//i.test(u ?? '') ? u! : undefined;
export function until(due: string) {
  const m = Math.round((new Date(due).getTime() - Date.now()) / 6e4), a = Math.abs(m);
  const t = a < 60 ? plural(a, 'minute') : a < 2880 ? plural(Math.round(a / 60), 'hour') : plural(Math.round(a / 1440), 'day');
  return m < 0 ? `${t} late` : `${t} left`;
}
