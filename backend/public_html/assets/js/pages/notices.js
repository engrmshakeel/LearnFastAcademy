import { html, mount, get, post, patch, del, modal, toast, confirmBox, ago, fmtDate, toLocalInput, fromLocalInput } from '../core.js?v=21';
import { header, state, isTeacher, empty, route } from '../app.js?v=21';
import { input, onClick, toggle } from './_ui.js?v=21';

const CAT = { schedule: ['🕒', 'Timing', 'ocean'], holiday: ['🌴', 'Holiday', 'mint'], reschedule: ['🔁', 'Rescheduled', 'sunset'], test: ['✍️', 'Test', 'grape'],
  homework: ['📝', 'Homework', 'sunset'], fee: ['💳', 'Fee', 'rose'], general: ['📣', 'General', 'royal'] };

export async function notices({ el, query }) {
  header({ title: 'Tuition notices', sub: 'Timings, holidays, homework & fee reminders', actions: isTeacher() ? html`<button class="btn tonal sm" id="add">＋ Notice</button>` : '' });
  if (isTeacher()) document.getElementById('add').addEventListener('click', () => editor());
  const cat = CAT[query.category] ? query.category : '';
  const list = await get('/notices', { category: cat });
  mount(el, html`<nav class="tabs" style="margin-bottom:14px"><a href="?" data-link class="${cat ? '' : 'on'}">All</a>${Object.entries(CAT).map(([k, [ic, l]]) => html`<a href="?category=${k}" data-link class="${cat === k ? 'on' : ''}">${ic} ${l}</a>`)}</nav>
    ${list.length ? html`<div class="stack">${list.map((n) => html`<div class="card">
      <div class="row" style="align-items:flex-start"><div class="bub ${CAT[n.category]?.[2] || 'royal'}">${n.is_pinned ? '📌' : CAT[n.category]?.[0] || '📣'}</div>
        <div class="grow"><div class="spread"><div class="t">${n.title}</div><span class="small muted">${ago(n.created_at)}</span></div>
          <div class="small muted">${CAT[n.category]?.[1] || n.category}${n.batch_name ? ' · ' + n.batch_name : ' · Everyone'}${n.event_at ? ' · 📅 ' + fmtDate(n.event_at, true) : ''}</div>
          <div class="prose" style="margin-top:8px">${n.body}</div>
          ${isTeacher() ? html`<div class="row" style="justify-content:flex-end"><button class="btn ghost sm" data-edit="${n.id}">Edit</button><button class="btn ghost sm" data-del="${n.id}" style="color:var(--error)">Delete</button></div>` : ''}</div></div></div>`)}</div>`
    : empty('📣', 'No notices', isTeacher() ? 'Post timings, holidays and reminders for your students.' : 'Your teacher has not posted anything yet.')}`);
  onClick(el, '[data-edit]', (d) => editor(list.find((n) => String(n.id) === d.edit)));
  onClick(el, '[data-del]', async (d) => { if (await confirmBox('Delete this notice?', 'Students will no longer see it.')) { await del(`/notices/${d.del}`); route(); } });
}

function editor(n = null) {
  modal({ title: n ? 'Edit notice' : 'New notice', submit: n ? 'Save' : 'Post', body: html`
    <div class="form-grid">${input('category', 'Type', n?.category || 'general', { options: Object.entries(CAT).map(([k, [ic, l]]) => [k, `${ic} ${l}`]) })}
      ${input('batch_id', 'For', n?.batch_id ?? '', { options: [['', 'Everyone'], ...state.batches.map((b) => [b.id, b.name])] })}</div>
    ${input('title', 'Title', n?.title, { required: true })}${input('body', 'Message', n?.body, { textarea: true, rows: 4, required: true })}
    ${input('event_at', 'Date & time (optional)', toLocalInput(n?.event_at), { type: 'datetime-local' })}${toggle('is_pinned', 'Pin to top', n?.is_pinned)}`,
    onSubmit: async (fd) => {
      const body = { category: fd.get('category'), title: fd.get('title'), body: fd.get('body'), event_at: fromLocalInput(fd.get('event_at')),
        is_pinned: fd.get('is_pinned') === 'on', batch_id: fd.get('batch_id') ? Number(fd.get('batch_id')) : null };
      if (n) await patch(`/notices/${n.id}`, body); else await post('/notices', body);
      toast(n ? 'Saved' : 'Notice posted'); route();
    } });
}
