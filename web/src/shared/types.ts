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

type Gmail = { email: string | null; busy: boolean; error: string; last: string | null };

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
