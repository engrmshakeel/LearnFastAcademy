// v1.9 Admin → Teachers: every teacher with what they teach; add a teacher (approved at once, temporary password),
// open the account to edit, deactivate or reset the password, and delete a teacher. Deleting keeps the academy's work:
// their classes, lessons and tests move to the admin.
import { html, mount, $, get, post, del, modal, toast, fmtDate } from '../core.js?v=26';
import { empty, route, nav, can, isMainAdmin } from '../app.js?v=26';
import { input, onClick } from './_ui.js?v=26';

const A = '/app';

export async function teachersTab(box, query) {
  const q = query.q || '', status = ['active', 'inactive', 'pending'].includes(query.status) ? query.status : '';
  const manage = can('users.manage');
  mount(box, html`<form class="row wrap" id="tf" style="margin-bottom:12px">
      <input class="input grow" type="search" name="q" value="${q}" placeholder="Search teachers by name, phone, email or username" aria-label="Search teachers">
      <select class="input" name="status" aria-label="Status" style="max-width:170px">${[['', 'All teachers'], ['active', 'Active'], ['pending', 'Waiting approval'], ['inactive', 'Inactive']]
        .map(([v, l]) => html`<option value="${v}" ${v === status ? 'selected' : ''}>${l}</option>`)}</select>
      <button class="btn tonal">Filter</button>${manage ? html`<button type="button" class="btn" id="addT">＋ Add teacher</button>` : ''}</form><div id="tl"><div class="skel"></div></div>`);
  $('#tf', box).addEventListener('submit', (e) => { e.preventDefault(); const p = new URLSearchParams({ tab: 'teachers' }); for (const [k, v] of new FormData(e.target)) if (v) p.set(k, v); nav('/admin?' + p); });
  $('#addT', box)?.addEventListener('click', addTeacher);
  const list = await get('/admin/teacher-accounts', { q, status });
  const el = $('#tl', box);
  if (!list.length) { mount(el, empty('🧑‍🏫', 'No teachers found', manage ? 'Add a teacher, or approve teacher sign-ups in Approvals.' : '')); return; }
  mount(el, html`<div class="card flush">${list.map((t) => html`<div class="li" style="align-items:flex-start">
      <div class="bub ${t.is_active ? 'grape' : 'rose'}">${t.name.slice(0, 1)}</div>
      <div class="grow"><div class="t">${t.name}
          ${t.is_co_admin ? html` <span class="badge info">Co-admin</span>` : ''}${!t.is_active ? html` <span class="badge bad">Inactive</span>` : t.approval_status === 'pending' ? html` <span class="badge warn">Waiting</span>` : ''}</div>
        <div class="s">${[t.phone, t.email, t.username && '@' + t.username].filter(Boolean).join(' · ')}</div>
        <div class="s">${[t.qualification, t.subjects && 'Subjects: ' + t.subjects].filter(Boolean).join(' · ')}</div>
        <div class="s">${t.class_count ? `Teaches ${t.subject_count} subject(s) in ${t.class_count} class(es): ${t.class_names}` : 'Not teaching any class yet'} · joined ${fmtDate(t.created_at)}</div></div>
      <div class="row wrap" style="justify-content:flex-end"><a class="btn ghost sm" href="${A}/admin/users/${t.id}" data-link>Open</a>
        ${manage && (!t.is_co_admin || isMainAdmin()) ? html`<button class="btn ghost sm" data-del="${t.id}" style="color:var(--error)">Delete</button>` : ''}</div></div>`)}</div>`);
  onClick(el, '[data-del]', (d) => {
    const t = list.find((x) => String(x.id) === d.del);
    modal({ title: `Delete ${t.name}?`, submit: 'Delete teacher', danger: true,
      body: html`<p style="margin:0">The account is deleted and ${t.name} can no longer sign in.</p>
        <p class="small muted" style="margin:0">Their classes, lessons, tests, homework, notices and files are <b>kept</b> and move to the admin.
          Subjects they taught show "no teacher" until you choose another one. To keep the account but stop sign-in, open it and deactivate it instead.</p>
        ${input('confirm_name', `Type "${t.name}" to confirm`, '', { required: true })}`,
      onSubmit: async (fd) => {
        const r = await del(`/admin/teacher-accounts/${t.id}?confirm_name=${encodeURIComponent(fd.get('confirm_name'))}`);
        toast(`${t.name} deleted${r?.items_moved ? ` · ${r.items_moved} item(s) moved to the admin` : ''}`); route();
      } });
  });
}

function addTeacher() {
  modal({ title: 'Add a teacher', submit: 'Add teacher',
    body: html`${input('name', 'Full name', '', { required: true })}
      <div class="form-grid">${input('phone', 'Mobile number', '', { type: 'tel', ph: '03xx-xxxxxxx' })}${input('email', 'Email (optional)', '', { type: 'email' })}</div>
      <div class="form-grid">${input('username', 'Username (optional)', '')}${input('qualification', 'Qualification (optional)', '', { ph: 'e.g. MSc Physics' })}</div>
      ${input('subjects', 'Subjects (optional)', '', { ph: 'e.g. Physics, Maths' })}
      <div class="small muted">The teacher is approved at once and gets a temporary password to sign in. Give them classes and subjects in Classes.</div>`,
    onSubmit: async (fd) => {
      const body = {}; for (const [k, v] of fd) if (String(v).trim()) body[k] = String(v).trim();
      const u = await post('/admin/teacher-accounts', body);
      route();
      modal({ title: 'Teacher added', submit: null, cancel: 'Done',
        body: html`<p style="margin:0">${u.name} can sign in with <b>${u.phone || u.email || u.username}</b> and this temporary password:</p>
          <p class="mono" style="font-size:1.3rem;margin:8px 0">${u.temporary_password}</p><p class="small muted" style="margin:0">It is shown only once. They can change it in Settings.</p>` });
    } });
}
