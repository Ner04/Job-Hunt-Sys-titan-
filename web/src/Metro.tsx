import { useEffect, useState, type CSSProperties, type KeyboardEvent } from 'react';
import type { Job } from './api';

export const LINES = ['blue', 'pink', 'sun', 'green', 'violet'] as const;
const PAIRS: Record<string, string[]> = { new: [], 'To apply': ['saved', 'draft'], Applied: ['applied'], Assessment: ['assessment'], Interview: ['interview'], Offer: ['offer'] };
export const STOPS = Object.entries(PAIRS).slice(1);

/** The same company always gets the same colour, so it can be spotted anywhere in the app. */
export function Badge({ name, small }: { name: string; small?: boolean }) {
  const clean = name.replace(/\(.*?\)/g, '').trim() || '?', n = [...clean.toLowerCase()].reduce((a, c) => (a * 31 + c.charCodeAt(0)) >>> 0, 7);
  const words = clean.split(/[\s.-]+/).filter(Boolean);
  return <span aria-hidden className={`badge ${LINES[n % LINES.length]}${small ? ' small' : ''}`}>{(words.length > 1 ? words[0][0] + words[1][0] : clean.slice(0, 2)).toUpperCase()}</span>;
}

/** A "j" drawn as a line on the map, with a station for its dot. */
export function Logo() {
  return (
    <div className="brand" role="img" aria-label="jobHunt by sys titan">
      <svg viewBox="0 0 64 64" aria-hidden><rect width="64" height="64" rx="17" fill="var(--tile)" /><path d="M41 30.5V40Q41 50.5 30.5 50.5H22" fill="none" stroke="var(--rail)" strokeWidth="9.5" strokeLinecap="round" /><circle cx="41" cy="14" r="5.2" fill="var(--tile)" stroke="var(--stop)" strokeWidth="4.4" /></svg>
      <span aria-hidden><strong>jobHunt</strong><small>by sys titan</small></span>
    </div>
  );
}

/** Only proverbs and lines whose source is certain: famous quotes are very often pinned on the wrong person. */
const QUOTES: [string, string][][] = [
  [['Drop by drop, the pitcher fills.', 'Hindi proverb'], ['Little strokes fell great oaks.', 'Benjamin Franklin']],
  [['Chance favours only the prepared mind.', 'Louis Pasteur'], ['Well begun is half done.', 'Greek proverb']],
  [['Fall seven times, stand up eight.', 'Japanese proverb'], ['A smooth sea never made a skilled sailor.', 'English proverb']],
  [['Little by little, the bird builds its nest.', 'French proverb'], ['All\u2019s well that ends well.', 'William Shakespeare']],
];
/** How far along the line each stop is, in percent of its length. */
const RIDE = [0, 37.86, 72.8, 100];
const NAMES = ['Applied', 'Assessment', 'Interview', 'Offer'];

/** The sign-in picture: a train rides from applying to an offer, with a quote for every stop. */
export function Ride() {
  const [trip, setTrip] = useState(0); // counts every move, so a second round brings the second set of quotes
  const [paused, setPaused] = useState(false), [chosen, setChosen] = useState(false);
  const at = trip % 4, [text, by] = QUOTES[at][Math.floor(trip / 4) % 2];
  useEffect(() => {
    if (paused || chosen || matchMedia('(prefers-reduced-motion: reduce)').matches) return;
    const t = setTimeout(() => setTrip(n => n + 1), 6500);
    return () => clearTimeout(t);
  }, [trip, paused, chosen]);
  const go = (i: number) => { setChosen(true); setTrip(n => { const round = Math.floor(n / 4) % 2; return i === n % 4 ? ((round + 1) % 2) * 4 + i : round * 4 + i; }); };
  const stop = (i: number) => ({ role: 'button', tabIndex: 0, 'aria-label': `${NAMES[i]}: show a quote`, 'aria-pressed': at === i, className: 'station' + (at === i ? ' at' : ''), onClick: () => go(i),
    onKeyDown: (e: KeyboardEvent) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); go(i); } } });
  return (
    <div className="ride" onMouseEnter={() => setPaused(true)} onMouseLeave={() => setPaused(false)} onFocus={() => setPaused(true)} onBlur={() => setPaused(false)}>
      <button type="button" className="quote" onClick={() => go((at + 1) % 4)} aria-live={chosen ? 'polite' : 'off'} title="Next quote">
        <span key={trip}><q>{text}</q><small>{by}</small></span>
      </button>
      <svg className="map" viewBox="0 0 600 420" role="group" aria-label="A metro line from applied to offer. Choose a stop to read its quote.">
        <path className="track" style={{ stroke: 'var(--pink)' }} d="M-600 150H120L320 350H1400" pathLength={1} />
        <path className="track" style={{ stroke: 'var(--mint)' }} d="M520 -600V260L640 380H1400" pathLength={1} />
        <path className="track main" d="M-600 360H110L230 240H330L450 120H1400" pathLength={1} />
        <g className="train" style={{ offsetDistance: RIDE[at] + '%' }}><rect x="-50" y="-15" width="100" height="30" rx="13" /><path d="M-42 0h10M32 0h10" /></g>
        <g {...stop(0)}><rect className="hit" x="0" y="330" width="100" height="85" /><circle cx="50" cy="360" r="13" /><text x="50" y="405" textAnchor="middle">Applied</text></g>
        <g {...stop(1)}><rect className="hit" x="66" y="222" width="180" height="56" /><circle cx="220" cy="250" r="19" /><text x="180" y="257" textAnchor="end">Assessment</text></g>
        <g {...stop(2)}><rect className="hit" x="366" y="156" width="138" height="62" /><circle cx="390" cy="180" r="13" /><text x="416" y="212">Interview</text></g>
        <g {...stop(3)}><rect className="hit" x="488" y="66" width="150" height="88" /><circle className="end" cx="520" cy="120" r="27" /><path className="done" d="M509 121l8 8 15-17" /><text className="big" x="556" y="92">Offer</text></g>
      </svg>
    </div>
  );
}

/** Where every live application stands, drawn as one line. */
export function Journey({ jobs, onStop, onJob }: { jobs: Job[]; onStop: () => void; onJob: (id: number) => void }) {
  const at = STOPS.map(([, s]) => jobs.filter(j => s.includes(j.status)));
  const far = at.reduce((n, l, i) => l.length ? i : n, 0);
  return (
    <ol className="journey" aria-label="Your applications by stage" style={{ '--far': far / (STOPS.length - 1) } as CSSProperties}>
      {STOPS.map(([name], i) => (
        <li key={name} className={at[i].length ? 'live' : ''}>
          <button className="stop" onClick={onStop} aria-label={`${at[i].length} at ${name}`}>{at[i].length}</button>
          <b>{name}</b>
          <span className="riders">{at[i].slice(0, 3).map(j => <button key={j.id} title={`${j.title}, ${j.company}`} aria-label={`${j.title}, ${j.company}`} onClick={() => onJob(j.id)}><Badge name={j.company} small /></button>)}{at[i].length > 3 && <em>+{at[i].length - 3}</em>}</span>
        </li>))}
    </ol>
  );
}

/** Setup progress. These really are steps in order, so they get stops too. */
export function Steps({ names, at }: { names: string[]; at: number }) {
  return <ol className="steps">{names.map((n, i) => <li key={n} className={i + 1 < at ? 'past' : i + 1 === at ? 'here' : ''} aria-current={i + 1 === at ? 'step' : undefined}>{n}</li>)}</ol>;
}
