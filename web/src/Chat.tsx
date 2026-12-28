import { useEffect, useRef, useState } from 'react';
import { Bell, BellOff, ChevronDown, Play, Square } from 'lucide-react';
import { plural, type Apply, type Answer } from './api';
import { useShell } from './ui';

let audio: AudioContext | undefined;
/** Browsers allow sound only after a click, so this is called from the Start button. */
export function readySound() { try { audio ??= new AudioContext(); void audio.resume(); } catch { /* the bell still rings on screen */ } }
function beep() {
  if (!audio) return;
  [0, .22].forEach((d, n) => {
    const o = audio!.createOscillator(), g = audio!.createGain(), t = audio!.currentTime + d;
    o.frequency.value = n ? 1175 : 880; g.gain.setValueAtTime(.0001, t); g.gain.exponentialRampToValueAtTime(.18, t + .02); g.gain.exponentialRampToValueAtTime(.0001, t + .18);
    o.connect(g); g.connect(audio!.destination); o.start(t); o.stop(t + .2);
  });
}

/** Rings once each time the run starts waiting for the person. */
export function useBell(a: Apply, sound: boolean) {
  const last = useRef('');
  useEffect(() => { const now = a.wait && a.wait + a.log.length; if (now && now !== last.current && sound) beep(); last.current = now; }, [a.wait, a.log.length, sound]);
}

export function StartButton() {
  const { apply: a, start, act, showChat } = useShell();
  return <>
    <button className={'bell' + (a.wait ? ' ringing' : '')} aria-label={a.wait ? 'jobHunt needs you. Open the Applying window' : 'Open the Applying window'} onClick={showChat}><Bell size={20} />{a.wait && <i aria-hidden>1</i>}</button>
    {a.paused && <button className="start danger" onClick={() => act('stop')}><Square size={16} /> Stop</button>}
    <button className="start main" title={a.on ? a.paused ? 'Carry on applying' : 'Pause applying' : undefined} onClick={() => a.on ? act(a.paused ? 'resume' : 'pause') : start()}>
      {a.on && !a.paused ? <><span className="dot" aria-hidden />Applying</> : a.paused ? <><Play size={17} />Resume</> : <><Play size={17} />Start Applying</>}</button>
  </>;
}

/** The right box for a question: a list, several choices, a long answer or a line. */
export function AnswerBox({ q, value, onChange, id }: { q: Pick<Answer, 'kind' | 'options' | 'label'>; value: string; onChange: (v: string) => void; id?: string }) {
  if (q.kind === 'one' && q.options.length) return <select id={id} aria-label={q.label} value={value} onChange={e => onChange(e.target.value)}><option value="">Choose</option>{q.options.map(o => <option key={o}>{o}</option>)}</select>;
  if (q.kind === 'many') { const on = value ? value.split('\n') : []; return <div>{q.options.map(o => <label className="check" key={o} style={{ padding: '5px 0' }}><input type="checkbox" checked={on.includes(o)} onChange={() => onChange(q.options.filter(x => x === o ? !on.includes(o) : on.includes(x)).join('\n'))} /><span>{o}</span></label>)}</div>; }
  if (q.kind === 'long') return <textarea id={id} aria-label={q.label} rows={4} value={value} onChange={e => onChange(e.target.value)} />;
  return <input id={id} aria-label={q.label} value={value} placeholder="Type your answer" onChange={e => onChange(e.target.value)} />;
}

function Question({ q }: { q: NonNullable<Apply['question']> }) {
  const { act } = useShell();
  const [text, setText] = useState(q.kind === 'one' && !q.options.includes(q.suggestion) ? '' : q.suggestion), [busy, setBusy] = useState(false);
  const send = async (t: string) => { setBusy(true); await act('answer', { text: t, remember: q.remember }); setBusy(false); };
  const quick = q.kind === 'one' && q.options.length <= 6 ? q.options : /notice period/i.test(q.label) && q.kind === 'text' ? ['30 days', '60 days', '90 days'] : [];
  return <footer role="alert"><div className="q">{q.label}</div>
    {!!quick.length && <div className="row near">{quick.map(o => <button key={o} disabled={busy} onClick={() => send(o)}>{o}</button>)}</div>}
    {!(q.kind === 'one' && quick.length) && <form className={q.kind === 'text' || q.kind === 'one' ? 'send' : 'stack tight'} onSubmit={e => { e.preventDefault(); if (text.trim()) send(text); }}><AnswerBox q={q} value={text} onChange={setText} /><button className="main" disabled={busy || !text.trim()}>Answer</button></form>}
    <div className="soft">{q.remember ? 'jobHunt remembers this for the next form.' : 'This is personal, so jobHunt does not save it.'}</div></footer>;
}

/** What the run is doing, line by line, and the only place where an application can be sent. */
export function Chat({ onHide, sound, onSound }: { onHide: () => void; sound: boolean; onSound: () => void }) {
  const { apply: a, act, go } = useShell();
  const box = useRef<HTMLDivElement>(null);
  const filled = a.answers.filter(x => x.value).length, over = !a.on && a.log.length > 0;
  useEffect(() => { box.current?.scrollTo({ top: box.current.scrollHeight }); }, [a.log.length, a.wait, a.paused]);
  const heading = a.paused ? 'Paused' : a.wait ? 'Needs you' : a.on ? 'Applying' : over ? 'Finished' : 'Applying';
  return (
    <section className="chat" aria-label="Applying to jobs">
      <header><div><h2>{heading}</h2><small>{a.total ? `Job ${a.at} of ${a.total}` : 'Nothing is running'}</small></div>
        <button className={'icon' + (a.wait ? ' ringing' : '')} aria-label={sound ? 'Turn the bell sound off' : 'Turn the bell sound on'} onClick={onSound}>{sound ? <Bell size={19} /> : <BellOff size={19} />}</button>
        {a.on && !a.paused && <button className="pause" onClick={() => act('pause')}>Pause</button>}
        <button className="icon" aria-label="Close the window. Applying carries on." onClick={onHide}><ChevronDown size={20} /></button></header>
      <div className="log" role="log" aria-label="What is happening" tabIndex={0} ref={box}>
        {!a.log.length && <p className="soft">Press Start Applying. Each step will show up here, and nothing is sent until you say so.</p>}
        {a.log.map(x => x.kind === 'job' ? <div className="job" key={x.n}><b>{x.text}</b><small>{x.company}</small></div> : x.kind === 'me' ? <div className="me" key={x.n}>{x.text}</div>
          : <div className="say" key={x.n}><time>{x.at}</time><span className={'is-' + x.kind}>{x.text}</span></div>)}
        {a.on && !a.paused && !a.wait && <div className="typing" aria-hidden><i /><i /><i /></div>}
      </div>
      {a.paused ? <footer><div><b>Applying is paused</b><div className="soft">If you stop now, this form is kept as a draft.</div></div><div className="row near"><button className="main" onClick={() => act('resume')}>Resume</button><button className="danger" onClick={() => act('stop')}>Stop applying</button></div></footer>
        : a.wait === 'ask' && a.question ? <Question key={a.question.name + a.log.length} q={a.question} />
        : a.wait === 'review' ? <footer role="alert"><div><b>Ready to send to {a.job?.company}</b><div className="soft">All {plural(filled, 'answer')} are filled in. <button className="link" onClick={() => go('check')}>Check the answers</button></div></div>
          <div className="row near"><button className="main" onClick={() => act('send')}>Send application</button><button onClick={() => act('draft')}>Keep as draft</button></div></footer>
        : a.wait === 'help' ? <footer role="alert"><div className="q">{a.help}</div><div className="row near"><button className="main" onClick={() => act('continue')}>Carry on</button><button onClick={() => act('draft')}>Keep as draft</button></div></footer>
        : over && <footer className="end"><b>{a.sent} sent, {plural(a.kept, 'draft')}</b><button className="main" onClick={onHide}>Done</button></footer>}
    </section>
  );
}
