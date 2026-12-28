import { useEffect, useState } from 'react';

/** What jobHunt does, one line for each stop. Every line must be true of the app today. */
const SAYS = ['Automate your job search.', 'Get alerts before test deadlines.', 'Spot interview invites in Gmail.', 'Track every job until the offer.'];

/** How far along the line each stop is, in percent of its length. */
const RIDE = [0, 37.86, 72.8, 100];

/** The sign-in picture: a train rides from applying to an offer, and the headline changes at every stop. */
export function Ride() {
  const [at, setAt] = useState(0);
  useEffect(() => { const t = setInterval(() => setAt(n => (n + 1) % SAYS.length), 4500); return () => clearInterval(t); }, []);
  const stop = (i: number) => 'station' + (at === i ? ' at' : '');
  return (
    <div className="ride">
      <p className="claim" aria-hidden><span key={at}>{SAYS[at]}</span></p>
      <p className="about"><b>Job application automation for Mac and Windows.</b> It finds jobs that fit you, fills in the forms and reads the replies. You approve each one before it is sent.</p>
      <svg className="map" viewBox="0 0 600 420" aria-hidden>
        <path d="M-600 150H120L320 350H1400" />
        <path d="M520 -600V260L640 380H1400" />
        <path className="rail" d="M-600 360H110L230 240H330L450 120H1400" />
        <g className="train" style={{ offsetDistance: RIDE[at] + '%' }}><rect x="-50" y="-15" width="100" height="30" rx="13" /><path d="M-42 0h10M32 0h10" /></g>
        <g className={stop(0)}><circle cx="50" cy="360" r="13" /><text x="50" y="405" textAnchor="middle">Applied</text></g>
        <g className={stop(1)}><circle cx="220" cy="250" r="19" /><text x="180" y="257" textAnchor="end">Assessment</text></g>
        <g className={stop(2)}><circle cx="390" cy="180" r="13" /><text x="416" y="212">Interview</text></g>
        <g className={stop(3)}><circle className="end" cx="520" cy="120" r="27" /><path className="done" d="M509 121l8 8 15-17" /><text className="big" x="556" y="92">Offer</text></g>
      </svg>
    </div>
  );
}
