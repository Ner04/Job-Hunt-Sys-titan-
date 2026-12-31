// Shared by the forms that are read from the page itself. Each site adds fields(): what it asks, and where to click for each choice.
const tidy = s => (s ?? '').toLowerCase().replace(/[^\p{L}\p{N}+]+/gu, ' ').trim();
const words = e => (e?.innerText ?? e?.textContent ?? '').replace(/[✱*]\s*$/, '').replace(/\s+/g, ' ').trim();
const shown = e => !!e && (e.checkVisibility ? e.checkVisibility({ visibilityProperty: true, opacityProperty: true }) : e.offsetParent !== null);
const spot = e => { e.scrollIntoView({ block: 'center' }); const r = e.getBoundingClientRect(); return { x: r.x + Math.min(r.width / 2, 60), y: r.y + r.height / 2 }; };
const find = n => fields().find(f => f.name === n);
const value = f => f.kind === 'file' ? f.file() : f.options.length ? f.options.filter(o => o.on()).map(o => o.text).join('\n') : f.box?.value ?? '';
const page = {
  read: () => fields().map(f => ({ name: f.name, label: f.label, required: f.required, kind: f.kind, options: f.options.map(o => o.text), list: !!f.list })),
  value: n => { const f = find(n); return f ? value(f) : null; },
  focus: n => { const e = find(n)?.box; if (!e || e.disabled) return false; e.scrollIntoView({ block: 'center' }); e.focus(); e.select?.(); return true; },
  // A browser's own drop-down opens outside the page, so its choice is set directly.
  choose: (n, want) => {
    const f = find(n), o = f?.options.find(o => tidy(o.text) === tidy(want));
    if (!o) return null;
    if (f.select) { f.select.value = o.value; for (const t of ['input', 'change']) f.select.dispatchEvent(new Event(t, { bubbles: true })); return { done: true }; }
    return o.on() ? { done: true } : spot(o.hit);
  },
  unwanted: (n, want) => { const keep = want.split('\n').map(tidy), o = find(n)?.options.find(o => o.on() && !keep.includes(tidy(o.text))); return o && find(n).kind === 'many' ? spot(o.hit) : null; },
  open: n => { const e = find(n)?.box; return e ? spot(e) : null; },
  suggested: () => suggestions().map(words).filter(Boolean).slice(0, 80),
  suggestion: async (want, loose) => {
    for (let i = 0; i < 40; i++) {
      const all = suggestions(), hit = all.find(e => tidy(words(e)) === tidy(want)) ?? (loose ? all.find(e => tidy(words(e)).startsWith(tidy(want))) : undefined);
      if (hit) { await new Promise(r => setTimeout(r, 60)); return spot(hit); }
      await new Promise(r => setTimeout(r, 100));
    }
    return null;
  },
  missing: () => {
    const all = fields(), out = all.filter(f => f.required && !value(f).trim()).map(f => f.label), known = new Set(all.flatMap(f => [f.box, f.select, ...f.options.map(o => o.input)]).filter(Boolean));
    for (const e of root()?.querySelectorAll('[required]') ?? []) if (!known.has(e) && e.type !== 'file' && e.type !== 'hidden' && !all.some(f => f.kind !== 'file' && f.part?.contains(e)) && (e.type === 'checkbox' || e.type === 'radio' ? !e.checked : !e.value.trim())) out.push(words(e.closest('label') ?? e.parentElement).slice(0, 120) || 'One question');
    return [...new Set(out)];
  },
  submit: () => { const b = button(); return b && !b.disabled ? spot(b) : null; },
  state: () => root() && fields().length ? 'open' : /not found|no longer (open|available|accepting|active)|404/i.test(document.title + ' ' + document.body.innerText.slice(0, 2000)) ? 'closed' : 'loading',
  result: () => {
    const text = document.body.innerText;
    if (done() || (!button() && /thank you for (applying|your (application|interest))|application (has been |was )?(successfully )?(received|submitted)/i.test(text))) return { state: 'sent' };
    if ([...document.querySelectorAll('iframe[src*="recaptcha"][src*="bframe"], iframe[src*="hcaptcha"], iframe[src*="challenges.cloudflare"]')].some(e => shown(e) && e.getBoundingClientRect().height > 40) || document.querySelector('input[autocomplete="one-time-code"]')) return { state: 'person' };
    const bad = complaints().filter(shown).map(words).filter(Boolean);
    return bad.length ? { state: 'wrong', text: bad.slice(0, 3).join(' ') } : { state: 'waiting' };
  },
};
