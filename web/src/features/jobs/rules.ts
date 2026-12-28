import { type Settings } from '../../shared/types';

const DEV = ['engineer', 'developer', 'sde', 'swe'];

/** Words in a job title that belong to one kind of work. Titles without any of them are ordinary software jobs. */
const OWN: Record<string, string[]> = {
  Backend: ['backend', 'back-end', 'back end'], Frontend: ['frontend', 'front-end', 'front end'], 'Full stack': ['full stack', 'full-stack', 'fullstack'], Mobile: ['android', 'ios', 'mobile', 'flutter', 'react native'],
  Data: ['data engineer', 'data scientist', 'data analyst', 'analytics'], 'AI and machine learning': ['machine learning', 'ml', 'ai', 'deep learning'], 'DevOps and cloud': ['devops', 'sre', 'site reliability', 'infrastructure', 'cloud'],
  Testing: ['qa', 'test', 'sdet', 'quality'], Security: ['security'],
};

export const ROLES = Object.keys(OWN), SENIOR = ['intern', 'internship', 'staff', 'principal', 'director', 'manager', 'architect'], AWAY = ['sales', 'support', 'solutions', 'customer', 'hardware', 'mechanical', 'electrical', 'network', 'designer'];

export const TYPES = ['Big tech (MAANG level)', 'Product-based', 'Mid-size product', 'Startups', 'Service-based'];

export const FIELDS = ['Any industry', 'Banking', 'Fintech', 'Insurance', 'Media and entertainment', 'E-commerce', 'Software and cloud', 'Healthcare', 'Education', 'Travel', 'Gaming', 'Telecom'];

export const PLACES = ['Anywhere in India', 'Bengaluru', 'Hyderabad', 'Pune', 'Delhi NCR', 'Mumbai', 'Chennai', 'Kolkata', 'Remote'];

/** Job boards spell the same city in several ways. */
const SPELLINGS: Record<string, string[]> = { Bengaluru: ['bengaluru', 'bangalore'], 'Delhi NCR': ['delhi', 'ncr', 'noida', 'gurgaon', 'gurugram', 'ghaziabad', 'faridabad'] };

export const spelled = (p: string): string[] => p === PLACES[0] ? ['india', ...PLACES.slice(1, -1).flatMap(spelled)] : SPELLINGS[p] ?? [p.toLowerCase()];

/** What the simple choices mean for the search: words a title needs, and words that rule it out. */
export function rules(roles: string[], years: number) {
  const general = roles.some(r => ['Backend', 'Full stack'].includes(r)), web = roles.includes('Full stack');
  const allow = [...general ? DEV : [], ...roles.flatMap(r => OWN[r]), ...roles.includes('Frontend') && !general ? ['ui', 'web', 'software engineer', 'sde'] : []];
  const skip = ['Mobile', 'Testing', 'Security', 'Data', ...web ? [] : ['Frontend'], ...general ? [] : ['Backend', 'Full stack']].filter(r => !roles.includes(r));
  return { titleAllow: [...new Set(allow)], titleBlock: [...skip.flatMap(r => OWN[r]), ...AWAY, ...years < 1 ? SENIOR.slice(2) : SENIOR] };
}

export type Find = Pick<Settings, 'roles' | 'places' | 'types' | 'fields' | 'wanted'> & { years: string; now: string; low: string; high: string };

export const num = (s: string) => s.trim() === '' ? null : +s;

export const tooLow = (f: Find) => f.low !== '' && f.high !== '' && +f.high <= +f.low;

export function find(s: Settings, f: Find): Settings {
  if (!f.roles.length) throw new Error('Choose at least one kind of work.');
  if (!f.places.length) throw new Error('Choose at least one place.');
  const years = +f.years;
  return { ...s, ...rules(f.roles, years), roles: f.roles, places: f.places, types: f.types, fields: f.fields, wanted: f.wanted, myYears: years, maxYears: Math.floor(years) + 1, locations: [...new Set(f.places.flatMap(spelled))], payNow: num(f.now), payLow: num(f.low), payHigh: num(f.high) };
}
