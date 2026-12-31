import { useEffect, useRef, useState } from 'react';
import { Bell, BellOff, ChevronDown } from 'lucide-react';
import { plural } from '../../shared/format';
import { useShell } from '../../shared/shell';
import { type Apply } from '../../shared/types';
import { AnswerBox } from './AnswerBox';

function Question({ q }: { q: NonNullable<Apply['question']> }) {
  const { act } = useShell();
  const [text, setText] = useState(q.kind === 'one' && !q.options.includes(q.suggestion) ? '' : q.suggestion), [busy, setBusy] = useState(false);
  const send = async (t: string) => { setBusy(true); await act('answer', { text: t, remember: q.remember }); setBusy(false); };
  const quick = q.kind === 'one' && q.options.length <= 6 ? q.options : /notice period/i.test(q.label) && q.kind === 'text' ? ['30 days', '60 days', '90 days'] : [];
  return <footer role="alert"><div className="q">{q.label}</div>
    {q.drafted && <div className="soft">AI wrote this draft from your resume. Check that every word is true.</div>}
    {!!quick.length && <div className="row near">{quick.map(o => <button key={o} disabled={busy} onClick={() => send(o)}>{o}</button>)}</div>}
    {!(q.kind === 'one' && quick.length) && <form className={!q.drafted && (q.kind === 'text' || q.kind === 'one') ? 'send' : 'stack tight'} onSubmit={e => { e.preventDefault(); if (text.trim()) send(text); }}><AnswerBox q={q.drafted ? { ...q, kind: 'long' } : q} value={text} onChange={setText} /><button className="main" disabled={busy || !text.trim()}>Answer</button></form>}
    <div className="soft">{q.remember ? 'jobHunt remembers this for the next form.' : q.consent ? 'jobHunt asks this every time, because each company has its own terms.' : 'This is personal, so jobHunt does not save it.'}</div></footer>;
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
