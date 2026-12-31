import { useState } from 'react';
import { FileText, Plus } from 'lucide-react';
import { api } from '../../shared/api';
import { useAction, useData, useShell } from '../../shared/shell';
import { type Resume } from '../../shared/types';
import { Card, Dialog, Field, values } from '../../shared/ui';

/** The main resume, and others that go only to certain kinds of job. */
export function Resumes({ main, onReplace }: { main: string; onReplace: () => void }) {
  const { ask } = useShell();
  const [all, again] = useData<Resume[]>('/resumes'), [open, setOpen] = useState<Resume | 'new'>(), [run, busy] = useAction();
  if (!all) return null;
  const others = all.filter(r => r.id);
  const save = async (v: Record<string, string>, file?: File) => {
    const ok = await run(async () => {
      if (open !== 'new') return api('PUT', '/resumes/' + open!.id, v);
      if (!file?.size) throw new Error('Choose the file first.');
      if (file.size > 5_000_000) throw new Error('That file is larger than 5 MB.');
      return api('POST', `/resumes?name=${encodeURIComponent(file.name)}&words=${encodeURIComponent(v.words)}`, file);
    }, 'Saved');
    if (ok) { setOpen(undefined); again(); }
  };
  return <Card title="Resumes" side={!!main && <button className="link see" onClick={() => setOpen('new')}>Add another</button>}>
    <ul className="rows">
      <li><FileText size={24} className="gold" /><div className="grow"><b>{main || 'No resume yet'}</b><div className="soft">{!main ? 'Every application form asks for one.' : others.length ? 'For every other job' : 'For every job'}</div></div><button onClick={onReplace}>{main ? 'Replace' : 'Add'}</button></li>
      {others.map(r => <li key={r.id}><FileText size={24} className="gold" /><div className="grow"><b>{r.name}</b><div className="soft">For {r.words}</div></div><button onClick={() => setOpen(r)}>Edit</button></li>)}
    </ul>
    {open && <Dialog title={open === 'new' ? 'Add a resume' : 'Edit this resume'} onClose={() => setOpen(undefined)}>
      <form className="stack" onSubmit={e => { const f = new FormData(e.currentTarget).get('file'), { file: _, ...v } = values(e); void save(v, f instanceof File ? f : undefined); }}>
        {open === 'new' ? <Field label="File" hint="PDF or Word (.docx), up to 5 MB. Your profile stays as it is."><input name="file" type="file" required accept=".pdf,.docx" /></Field> : <Field label="Name" hint="Employers see this name."><input name="name" required defaultValue={open.name} maxLength={200} /></Field>}
        <Field label="Which jobs is it for?" hint="Words found in the job title, company, industry or description."><input name="words" required defaultValue={open === 'new' ? '' : open.words} placeholder="payments, fintech, bank" /></Field>
        <div className="row"><button className="main" disabled={busy}><Plus size={16} />Save</button>
          {open !== 'new' && <button type="button" className="danger" disabled={busy} onClick={async () => { if (await ask(`Remove ${open.name}?`, 'Remove') && await run(() => api('DELETE', '/resumes/' + open.id))) { setOpen(undefined); again(); } }}>Remove</button>}</div>
      </form></Dialog>}
  </Card>;
}
