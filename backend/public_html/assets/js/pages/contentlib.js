// v2.4 Admin → Content library: every book, note, PDF and video uploaded by any teacher, across all classes.
// Search and filter; open; edit the details; archive (hidden from students, kept for teachers and admins) or restore;
// delete after typing the title. Needs the "academics.manage" permission.
import { html, mount, $, get, patch, del, modal, toast, fmtDate, size, dur } from '../core.js?v=30';
import { empty, route, nav, can } from '../app.js?v=30';
import { input, onClick } from './_ui.js?v=30';

const KIND = { book: '📘 Book', note: '📝 Notes', pdf: '📄 PDF', video: '🎬 Video' };

export async function contentTab(box, query) {
  if (!can('academics.manage')) { mount(box, empty('🔒', 'Not allowed', 'You need the "Create and edit batches, classes and subjects" permission.')); return; }
  const f = { type: ['material', 'video'].includes(query.type) ? query.type : '', status: ['active', 'archived'].includes(query.status) ? query.status : '',
    batch_id: query.batch_id || '', teacher_id: query.teacher_id || '', q: query.q || '', page: Math.max(1, Number(query.page) || 1) };
  mount(box, html`<div class="skel"></div><div class="skel"></div>`);
  const r = await get('/admin/content', { ...f, page: f.page });
  const opt = (list, cur) => list.map(([v, l]) => html`<option value="${v}" ${String(v) === String(cur) ? 'selected' : ''}>${l}</option>`);
  mount(box, html`<form class="row wrap" id="cf" style="margin-bottom:8px">
      <input class="input grow" type="search" name="q" value="${f.q}" placeholder="Search titles and descriptions" aria-label="Search content" style="min-width:200px">
      <select class="input" name="type" aria-label="Type" style="max-width:150px">${opt([['', 'All types'], ['material', 'Books & PDFs'], ['video', 'Videos']], f.type)}</select>
      <select class="input" name="status" aria-label="Status" style="max-width:150px">${opt([['', 'Active & archived'], ['active', 'Active'], ['archived', 'Archived']], f.status)}</select>
      <select class="input" name="batch_id" aria-label="Class" style="max-width:200px">${opt([['', 'All classes'], ...r.batches.map((b) => [b.id, b.name])], f.batch_id)}</select>
      <select class="input" name="teacher_id" aria-label="Teacher" style="max-width:180px">${opt([['', 'All teachers'], ...r.teachers.map((t) => [t.id, t.name])], f.teacher_id)}</select>
      <button class="btn tonal">Filter</button></form>
    <p class="small muted" style="margin:0 0 10px">${r.total} item(s) · ${size(r.total_bytes) || '0 KB'} on the server${r.archived ? ` · ${r.archived} archived (hidden from students)` : ''}</p>
    ${r.items.length ? html`<div class="card flush">${r.items.map((c) => html`<div class="li" style="align-items:flex-start">
        <div class="bub ${c.type === 'video' ? 'rose' : 'ocean'}">${c.type === 'video' ? '🎬' : '📄'}</div>
        <div class="grow" style="min-width:0"><div class="t">${c.title} ${c.is_archived ? html`<span class="badge warn">Archived</span>` : ''}</div>
          <div class="s">${KIND[c.kind] || c.kind} · ${[c.batch_name, c.subject_name, c.chapter_title].filter(Boolean).join(' › ')}</div>
          <div class="s">${[c.teacher_name && 'by ' + c.teacher_name, fmtDate(c.created_at), size(c.size_bytes), c.duration_sec ? dur(c.duration_sec) : ''].filter(Boolean).join(' · ')}</div></div>
        <div class="row wrap" style="justify-content:flex-end">
          <button class="btn ghost sm" data-open="${c.type}:${c.id}">Open</button>
          <button class="btn ghost sm" data-edit="${c.type}:${c.id}">Edit</button>
          <button class="btn ghost sm" data-arch="${c.type}:${c.id}">${c.is_archived ? 'Restore' : 'Archive'}</button>
          <button class="btn ghost sm" data-del="${c.type}:${c.id}" style="color:var(--error)">Delete</button></div></div>`)}</div>
      <div class="row" style="justify-content:center;margin-top:12px">${f.page > 1 ? html`<button class="btn ghost sm" data-page="${f.page - 1}">‹ Newer</button>` : ''}
        ${r.has_more ? html`<button class="btn ghost sm" data-page="${f.page + 1}">Older ›</button>` : ''}</div>`
      : empty('📚', 'No content found', f.q || f.type || f.status || f.batch_id || f.teacher_id ? 'Try other filters.' : 'Books, notes and videos uploaded by teachers will appear here.')}`);
  const go = (extra = {}) => { const p = new URLSearchParams({ tab: 'content' }); for (const [k, v] of Object.entries({ ...f, page: 1, ...extra })) if (v && !(k === 'page' && v === 1)) p.set(k, v); nav('/admin?' + p); };
  $('#cf', box).addEventListener('submit', (e) => { e.preventDefault(); go(Object.fromEntries(new FormData(e.target))); });
  onClick(box, '[data-page]', (d) => go({ page: Number(d.page) }));
  const find = (key) => r.items.find((c) => `${c.type}:${c.id}` === key);
  onClick(box, '[data-open]', async (d) => {
    const c = find(d.open);
    nav(c.type === 'video' ? `/library/videos/${c.id}` : `/library/books/${c.id}`);
  });
  onClick(box, '[data-arch]', async (d) => {
    const c = find(d.arch);
    await patch(`/admin/content/${c.type}/${c.id}`, { is_archived: !c.is_archived });
    toast(c.is_archived ? 'Restored — students can see it again' : 'Archived — hidden from students, kept for teachers and admins'); route();
  });
  onClick(box, '[data-edit]', (d) => {
    const c = find(d.edit);
    modal({ title: `Edit ${c.type === 'video' ? 'video' : 'book / PDF'}`, wide: true,
      body: html`${input('title', 'Title', c.title, { required: true })}
        ${c.type === 'material' ? input('author', 'Author', c.author || '') : ''}
        ${input('description', 'Description', c.description || '', { textarea: true })}
        <div class="small muted">Class: ${[c.batch_name, c.subject_name, c.chapter_title].filter(Boolean).join(' › ')}. To move it to another chapter, edit it from the class.</div>`,
      onSubmit: async (fd) => {
        const body = { title: fd.get('title'), description: fd.get('description') };
        if (c.type === 'material') body.author = fd.get('author');
        await patch(`/admin/content/${c.type}/${c.id}`, body); toast('Saved'); route();
      } });
  });
  onClick(box, '[data-del]', (d) => {
    const c = find(d.del);
    modal({ title: `Delete "${c.title}"?`, submit: 'Delete', danger: true,
      body: html`<p style="margin:0">The ${c.type === 'video' ? 'video' : 'file'} is removed from the server for everyone and cannot be recovered. Students who saved it for offline study keep their copy.</p>
        <p class="small muted" style="margin:0">To hide it but keep it, use <b>Archive</b> instead.</p>
        ${input('confirm_title', 'Type the title to confirm', '', { required: true })}`,
      onSubmit: async (fd) => {
        await del(`/admin/content/${c.type}/${c.id}?confirm_title=${encodeURIComponent(fd.get('confirm_title'))}`);
        toast('Deleted'); route();
      } });
  });
}
