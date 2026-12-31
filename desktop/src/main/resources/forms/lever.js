const root = () => document.querySelector('#application-form');
const button = () => document.querySelector('#btn-submit');
const done = () => /\/thanks\b/.test(location.pathname);
const complaints = () => [...document.querySelectorAll('.application-error-message, .error-message, [role="alert"]')];
const suggestions = () => [...document.querySelectorAll('.dropdown-results > *')];
const fields = () => [...root()?.querySelectorAll('.application-question') ?? []].map(part => {
  const e = part.querySelector('input:not([type=hidden]), textarea, select');
  if (!e || !(e.name || e.dataset.qa)) return null;
  const head = part.querySelector('.application-label'), kind = e.type === 'file' ? 'file' : e.type === 'checkbox' ? 'many' : e.type === 'radio' || e.tagName === 'SELECT' ? 'one' : e.tagName === 'TEXTAREA' ? 'long' : 'text';
  const options = e.tagName === 'SELECT' ? [...e.options].filter(o => o.value).map(o => ({ text: words(o), value: o.value, on: () => e.value === o.value }))
    : kind === 'one' || kind === 'many' ? [...part.querySelectorAll('input[type=radio], input[type=checkbox]')].map(i => ({ text: i.value, input: i, hit: i.closest('label') ?? i, on: () => i.checked })) : [];
  return { name: e.name || e.dataset.qa, label: words(head.querySelector('.text') ?? head), required: !!part.querySelector('.required') || e.required, kind, options, part,
    box: options.length || kind === 'file' ? null : e, select: e.tagName === 'SELECT' ? e : null, list: e.classList.contains('location-input'), place: e.classList.contains('location-input'),
    file: () => e.files?.length ? e.files[0].name : words(part.querySelector('.filename')) };
}).filter(Boolean);
/** Lever reads the resume and fills in boxes itself. Typing has to wait until it has finished. */
const resting = () => !shown(document.querySelector('.resume-upload-working'));
