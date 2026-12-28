import { type Answer } from '../../shared/types';

/** The right box for a question: a list, several choices, a long answer or a line. */
export function AnswerBox({ q, value, onChange, id }: { q: Pick<Answer, 'kind' | 'options' | 'label'>; value: string; onChange: (v: string) => void; id?: string }) {
  if (q.kind === 'one' && q.options.length) return <select id={id} aria-label={q.label} value={value} onChange={e => onChange(e.target.value)}><option value="">Choose</option>{q.options.map(o => <option key={o}>{o}</option>)}</select>;
  if (q.kind === 'many') { const on = value ? value.split('\n') : []; return <div>{q.options.map(o => <label className="check" key={o} style={{ padding: '5px 0' }}><input type="checkbox" checked={on.includes(o)} onChange={() => onChange(q.options.filter(x => x === o ? !on.includes(o) : on.includes(x)).join('\n'))} /><span>{o}</span></label>)}</div>; }
  if (q.kind === 'long') return <textarea id={id} aria-label={q.label} rows={4} value={value} onChange={e => onChange(e.target.value)} />;
  return <input id={id} aria-label={q.label} value={value} placeholder="Type your answer" onChange={e => onChange(e.target.value)} />;
}
