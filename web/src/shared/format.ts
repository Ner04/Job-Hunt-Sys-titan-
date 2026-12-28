export const STATUS: Record<string, string> = { new: 'Not decided', saved: 'Saved', draft: 'Draft', applied: 'Applied', assessment: 'Assessment', interview: 'Interview', offer: 'Offer', rejected: 'Rejected', ignored: 'Not interested', skipped: 'Skipped' };

export const CHANNEL: Record<string, string> = { company: 'Company site', linkedin: 'LinkedIn', naukri: 'Naukri', email: 'Recruiter email', referral: 'Referral', other: 'Other' };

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
