import { useEffect, useRef } from 'react';
import { type Apply } from '../../shared/types';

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
