// v1.5 teacher requests: a teacher asks the admin to add a student (picked from the academy list), remove one, or let
// them teach a subject. The admin approves on Admin → Teacher requests. Admins and co-admins change things directly.
import { html, mount, $, get, post, del, modal, toast, ago } from '../core.js?v=19';
import { empty, route, nav, isAdmin } from '../app.js?v=19';
import { input, onClick } from './_ui.js?v=19';

const KIND = {
  add_student: ['➕', 'Add student'],
  remove_student: ['➖', 'Remove student'],
  teach_subject: ['🧑‍🏫', 'Teach subject'],
};
const STATUS = { pending: ['Waiting for admin', 'warn'], approved: ['Approved', 'ok'], rejected: ['Not approved', 'bad'], cancelled: ['Withdrawn', ''] };

/** Teacher: ask to teach one subject of a class. */
export function askToTeach(subject, klass) {
  modal({ title: `Teach ${subject.name}?`, submit: 'Send request',
    body: html`<p class="muted" style="margin:0">Ask the admin to make you the teacher of <b>${subject.name}</b> in ${klass.name}.
        ${subject.teacher_name ? html`Its teacher now is ${subject.teacher_name}.` : ''}</p>
      ${input('note', 'Message to the admin (optional)', '', { textarea: true, rows: 2 })}
      <div class="small muted">When the admin approves, you teach this subject: you add its lessons and see its students.</div>`,
    onSubmit: async (fd) => {
      await post('/teacher-requests', { kind: 'teach_subject', subject_id: subject.id, note: fd.get('note') || null });
      toast('Request sent to the admin'); route();
    } });
}

/** Teacher: pick students from the academy list to add to a class they teach. */
export async function pickStudents(b) {
  const load = (q = '') => get('/teacher/student-directory', { batch_id: b.id, q });
  let list = await load();
  const rows = (l) => l.length ? l.map((s) => html`<label class="check" style="padding:6px 0">
      <input type="checkbox" name="sid" value="${s.id}" ${s.request_pending ? 'disabled checked' : ''}>
      <span class="grow">${s.name}${s.roll_no ? html` <span class="small muted">#${s.roll_no}</span>` : ''}
        <span class="small muted">${[s.class_level && 'Class ' + s.class_level, s.area].filter(Boolean).join(' · ')}</span></span>
      ${s.request_pending ? html`<span class="badge warn">Requested</span>` : ''}</label>`)
    : html`<p class="small muted">No students found.</p>`;
  modal({ title: `Add students to ${b.name}`, submit: 'Send request', wide: true,
    body: html`<input class="input" type="search" id="dirq" placeholder="Search name, roll no, class or area…" aria-label="Search students">
      <div class="stack" id="dirl" style="gap:0;max-height:50vh;overflow:auto">${rows(list)}</div>
      ${input('note', 'Message to the admin (optional)', '', { ph: 'e.g. Parents asked me to teach her' })}
      <div class="small muted">The admin approves each student before they join. New students must sign up first, or create them on the Students page.</div>`,
    onOpen: (f) => {
      let t = null;
      $('#dirq', f).addEventListener('input', (e) => {
        clearTimeout(t);
        t = setTimeout(async () => { list = await load(e.target.value.trim()); mount($('#dirl', f), rows(list)); }, 250);
      });
    },
    onSubmit: async (fd) => {
      const ids = fd.getAll('sid').map(Number).filter((id) => !list.find((s) => s.id === id)?.request_pending);
      if (!ids.length) { toast('Choose at least one student', true); return false; }
      for (const id of ids) await post('/teacher-requests', { kind: 'add_student', batch_id: b.id, student_id: id, note: fd.get('note') || null });
      toast(ids.length === 1 ? 'Request sent — the admin will add the student' : `${ids.length} requests sent to the admin`); route();
    } });
}

/** Teacher: ask the admin to take a student out of a class. */
export function askRemove(b, s) {
  modal({ title: `Remove ${s.name}?`, submit: 'Send request', danger: true,
    body: html`<p class="muted" style="margin:0">Ask the admin to remove ${s.name} from ${b.name}. They stay in the class until the admin approves.</p>
      ${input('note', 'Reason (optional)', '', { ph: 'e.g. Left the academy' })}`,
    onSubmit: async (fd) => {
      await post('/teacher-requests', { kind: 'remove_student', batch_id: b.id, student_id: s.id, note: fd.get('note') || null });
      toast('Request sent to the admin'); route();
    } });
}

const what = (q) => q.kind === 'teach_subject'
  ? html`Teach <b>${q.subject_name}</b> in ${q.batch_name}${q.current_teacher_name ? html` <span class="muted">(now: ${q.current_teacher_name})</span>` : ''}`
  : html`${q.kind === 'add_student' ? 'Add' : 'Remove'} <b>${q.student_name}</b>${q.roll_no ? ' #' + q.roll_no : ''} ${q.kind === 'add_student' ? 'to' : 'from'} ${q.batch_name}`;

/** Request cards: the admin approves / rejects, a teacher withdraws their own waiting request. */
export async function requestList(box, filters = {}) {
  const admin = isAdmin();
  const list = await get('/teacher-requests', filters);
  if (!list.length) {
    mount(box, empty('🧑‍🏫', filters.status === 'pending' ? 'No requests waiting' : 'No requests yet',
      admin ? 'When a teacher asks to add or remove a student or to teach a subject, it appears here.'
        : 'Ask to teach a subject from a class page, or add students to a class you teach.'));
    return;
  }
  mount(box, html`<div class="stack">${list.map((q) => html`<div class="card">
    <div class="row" style="align-items:flex-start"><div class="bub ${q.status === 'pending' ? 'sunset' : q.status === 'approved' ? 'mint' : 'royal'}">${KIND[q.kind][0]}</div>
      <div class="grow"><div class="spread"><div class="t">${KIND[q.kind][1]}</div><span class="badge ${STATUS[q.status][1]}">${STATUS[q.status][0]}</span></div>
        <div>${what(q)}</div>
        <div class="small muted">${admin ? html`By ${q.teacher_name} · ` : ''}asked ${ago(q.requested_at)}</div>
        ${q.note ? html`<div class="small" style="margin-top:4px">💬 ${q.note}</div>` : ''}
        ${q.admin_note ? html`<div class="small muted" style="margin-top:4px">Admin: ${q.admin_note}</div>` : ''}
        ${q.status === 'pending' ? html`<div class="row wrap" style="justify-content:flex-end;margin-top:10px">
          ${admin ? html`<button class="btn ghost sm" data-qrej="${q.id}" style="color:var(--error)">Reject</button><button class="btn sm" data-qok="${q.id}">✓ Approve</button>`
            : html`<button class="btn ghost sm" data-qcan="${q.id}">Withdraw</button>`}</div>` : ''}</div></div></div>`)}</div>`);
  const find = (id) => list.find((x) => String(x.id) === String(id));
  onClick(box, '[data-qok]', (d) => {
    const q = find(d.qok);
    modal({ title: 'Approve request', submit: 'Approve',
      body: html`<p class="muted" style="margin:0">${q.teacher_name}: ${what(q)}.</p>
        ${q.kind === 'teach_subject' ? html`<div class="small muted">${q.teacher_name} becomes this subject's teacher. Students who had the usual teacher move to ${q.teacher_name}; students you gave another teacher keep theirs.</div>` : ''}
        ${q.kind === 'add_student' ? html`<div class="small muted">The student joins the class at once and ${q.teacher_name} teaches them the subjects ${q.teacher_name} teaches there.</div>` : ''}
        ${input('admin_note', 'Note (optional)', '')}`,
      onSubmit: async (fd) => { await post(`/admin/teacher-requests/${q.id}/approve`, { admin_note: fd.get('admin_note') || null }); toast('Approved'); route(); } });
  });
  onClick(box, '[data-qrej]', (d) => {
    const q = find(d.qrej);
    modal({ title: 'Reject request?', submit: 'Reject', danger: true,
      body: input('admin_note', 'Reason shown to the teacher (optional)', ''),
      onSubmit: async (fd) => { await post(`/admin/teacher-requests/${q.id}/reject`, { admin_note: fd.get('admin_note') || null }); toast('Request rejected'); route(); } });
  });
  onClick(box, '[data-qcan]', async (d) => { await del(`/teacher-requests/${d.qcan}`); toast('Request withdrawn'); route(); });
}

/** Filters + list, for Admin → Teacher requests and a teacher's own requests. */
export async function requestsTab(el, query, base) {
  const status = STATUS[query.status] || query.status === 'all' ? query.status : 'pending';
  const kind = KIND[query.kind] ? query.kind : '';
  mount(el, html`<form class="row wrap" id="qf" style="margin-bottom:12px">
      <select class="input" name="kind" aria-label="Type" style="max-width:200px">${[['', 'All requests'], ...Object.entries(KIND).map(([k, [, l]]) => [k, l])].map(([v, l]) => html`<option value="${v}" ${v === kind ? 'selected' : ''}>${l}</option>`)}</select>
      <select class="input" name="status" aria-label="Status" style="max-width:200px">${[['pending', 'Waiting'], ['approved', 'Approved'], ['rejected', 'Rejected'], ['all', 'All']].map(([v, l]) => html`<option value="${v}" ${v === status ? 'selected' : ''}>${l}</option>`)}</select>
      <button class="btn tonal">Filter</button></form><div id="ql"></div>`);
  $('#qf', el).addEventListener('submit', (e) => {
    e.preventDefault(); const p = new URLSearchParams(base);
    for (const [k, v] of new FormData(e.target)) if (v) p.set(k, v);
    nav(location.pathname + '?' + p);
  });
  await requestList($('#ql', el), { status: status === 'all' ? '' : status, kind });
}
