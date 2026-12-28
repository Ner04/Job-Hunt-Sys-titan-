import { Bell, Play, Square } from 'lucide-react';
import { useShell } from '../../shared/shell';

export function StartButton() {
  const { apply: a, start, act, showChat } = useShell();
  return <>
    <button className={'bell' + (a.wait ? ' ringing' : '')} aria-label={a.wait ? 'jobHunt needs you. Open the Applying window' : 'Open the Applying window'} onClick={showChat}><Bell size={20} />{a.wait && <i aria-hidden>1</i>}</button>
    {a.paused && <button className="start danger" onClick={() => act('stop')}><Square size={16} /> Stop</button>}
    <button className="start main" title={a.on ? a.paused ? 'Carry on applying' : 'Pause applying' : undefined} onClick={() => a.on ? act(a.paused ? 'resume' : 'pause') : start()}>
      {a.on && !a.paused ? <><span className="dot" aria-hidden />Applying</> : a.paused ? <><Play size={17} />Resume</> : <><Play size={17} />Start Applying</>}</button>
  </>;
}
