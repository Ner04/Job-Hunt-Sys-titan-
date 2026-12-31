const root = () => document.querySelector('.ashby-application-form-container');
const button = () => document.querySelector('.ashby-application-form-submit-button');
const done = () => !!document.querySelector('[class*="ashby-application-form-success"]');
const complaints = () => [...document.querySelectorAll('[class*="ashby-application-form-error"], [class*="ashby-application-form-failure"], [role="alert"]')];
const suggestions = () => [...document.querySelectorAll('[role="option"]')];
const fields = () => [...root()?.querySelectorAll('[data-field-path]') ?? []].map(part => {
  const head = part.querySelector('.ashby-application-form-question-title'), pick = [...part.querySelectorAll('.ashby-application-form-input-radio-group-option, .ashby-application-form-input-checkbox-group-option')], yes = [...part.querySelectorAll('.ashby-application-form-input-yesno-option')];
  const list = part.querySelector('[role=combobox]'), file = part.querySelector('input[type=file]'), e = list ?? part.querySelector('textarea') ?? [...part.querySelectorAll('input')].find(i => !['file', 'radio', 'checkbox', 'hidden'].includes(i.type)), single = part.querySelector('input[type=checkbox]');
  const options = pick.length ? pick.map(o => { const i = o.querySelector('input'), l = o.querySelector('label') ?? o; return { text: words(l), input: i, hit: l, on: () => i.checked }; })
    : yes.length ? yes.map(b => ({ text: words(b), hit: b, on: () => b.getAttribute('aria-pressed') === 'true' })) : [];
  if (!head || !(options.length || file || e || single)) return null;
  const alone = !options.length && !file && !e && single, name = part.dataset.fieldPath.replace('_systemfield_', '');
  if (alone) options.push({ text: 'Yes', input: single, hit: single.closest('label') ?? single, on: () => single.checked });
  return { name, label: words(head), required: [...head.classList].some(c => /required/.test(c)) || !!(e ?? file)?.required, part, options,
    kind: file ? 'file' : alone || pick[0]?.className.includes('checkbox') ? 'many' : options.length ? 'one' : e.tagName === 'TEXTAREA' ? 'long' : 'text',
    box: options.length || file ? null : e, list: !!list, place: name === 'location', file: () => file.files?.length ? file.files[0].name : /upload file/i.test(words(part)) ? '' : words(part.querySelector('.ashby-application-form-input-file')) };
}).filter(Boolean);
const resting = () => true;
