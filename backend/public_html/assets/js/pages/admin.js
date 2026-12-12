import { html, mount, $, get, post, put, patch, del, modal, toast, confirmBox, ago, fmtDate, session, showFormError, clearFormErrors } from '../core.js?v=15';
import { header, isAdmin, isMainAdmin, empty, route, roleLabel, nav, loadSession, state } from '../app.js?v=15';
import { urlTabs, onClick } from './_ui.js?v=15';
import { enrolmentsTab } from './courses.js?v=15';
import { requestsTab } from './requests.js?v=15';

const RULES = [
  ['student_signup_enabled', 'Student sign-up', 'New students can create an account on the website and app.'],
  ['teacher_signup_enabled', 'Teacher sign-up', 'New teachers can request an account.'],
  ['teacher_approval_required', 'Approve new teachers', 'New teachers wait until you approve them.'],
  ['students_access_enabled', 'Student access', 'Turn off to stop every student from signing in (holidays, maintenance).'],
  ['discussion_enabled', 'Discussion rooms', 'Students can open their batch discussion room.'],
  ['discussion_students_can_post', 'Students can post', 'Turn off to make rooms read-only for students (announcements only).'],
  ['teacher_contact_visible', "Show teachers' contact details", "Students see their teachers' phone, WhatsApp and email on their home page."],
  ['live_classes_enabled', 'Live online classes', 'Students can see and join live video classes. Teachers can still schedule them.'],
  ['courses_enabled', 'Paid courses', 'Students can see the course catalog and send enrolment requests. Enrolled students keep their lessons.'],
  ['lead_forms_enabled', 'Find a tutor / Become a tutor forms', 'The public ad pages accept new requests (TikTok and other ads).'],
];
// New students always get into their panel; each class or course they want is approved under "Requests".
const GROUPS = [['Sign-up & approval', 0, 3], ['Students', 3, 4], ['Discussion, classes & courses', 4, 9], ['Website & ads', 9, 10]];

const statusBadge = (u) => !u.is_active ? html`<span class="badge bad">Inactive</span>`
  : u.approval_status === 'pending' ? html`<span class="badge warn">Pending</span>`
  : u.approval_status === 'rejected' ? html`<span class="badge bad">Rejected</span>` : html`<span class="badge ok">Active</span>`;

const coBadge = (u) => u.extended_access ? html` <span class="badge info">Co-admin</span>` : '';
const userRow = (u) => html`<a class="li" href="/app/admin/users/${u.id}" data-link>
  <span class="bub sm ${u.role === 'teacher' ? 'grape' : u.role === 'admin' ? 'rose' : 'ocean'}">${(u.name || '?').trim()[0].toUpperCase()}</span>
  <span class="grow"><span class="t">${u.name}</span>${coBadge(u)}<br><span class="small muted">${roleLabel(u)} · ${u.phone || u.email || ''}${u.roll_no ? ' · ' + u.roll_no : ''}</span></span>
  ${statusBadge(u)}</a>`;

/** Details from the sign-up form, shown on approval cards and the user page. */
const details = (u) => {
  const p = u.profile || {};
  const rows = [['Class', p.class_level], ['Subjects', p.subjects], ['Timing', p.preferred_timing], ['Parent', [p.parent_name, u.guardian_phone].filter(Boolean).join(' · ')],
    ['WhatsApp', u.whatsapp], ['Area', p.area], ['Qualification', p.qualification], ['Experience', p.experience_years != null ? p.experience_years + ' years' : ''], ['About', p.bio], ['Email', u.email]]
    .filter(([, v]) => v);
  return rows.length ? html`<dl class="kv">${rows.map(([k, v]) => html`<dt>${k}</dt><dd>${v}</dd>`)}</dl>` : '';
};

function approvalCard(u) {
  return html`<div class="card" data-uid="${u.id}">
    <div class="row"><span class="bub ${u.role === 'teacher' ? 'grape' : 'ocean'}">${u.role === 'teacher' ? '🧑‍🏫' : '🎓'}</span>
      <div class="grow"><div class="t">${u.name}</div><div class="small muted">${roleLabel(u)} · ${u.phone || ''} · asked ${ago(u.created_at)}</div></div></div>
    ${details(u)}
    <div class="row" style="justify-content:flex-end;margin-top:10px"><button class="btn ghost sm" data-reject="${u.id}" style="color:var(--error)">Reject</button><button class="btn sm" data-approve="${u.id}">✓ Approve</button></div></div>`;
}

async function approvalList(el) {
  const list = await get('/approvals');
  mount(el, list.length ? html`<div class="stack">${list.map(approvalCard)}</div>`
    : empty('✅', 'All caught up', 'No one is waiting for approval.'));
  const decide = async (id, what) => {
    const u = list.find((x) => String(x.id) === id);
    if (what === 'reject' && !(await confirmBox(`Reject ${u.name}?`, 'They will not be able to sign in.', 'Reject'))) return;
    await post(`/approvals/${id}/${what}`);
    toast(what === 'approve' ? `${u.name} can now sign in` : `${u.name} was rejected`);
    $(`[data-uid="${id}"]`, el)?.remove();
    if (!el.querySelector('[data-uid]')) mount(el, empty('✅', 'All caught up', 'No one is waiting for approval.'));
  };
  onClick(el, '[data-approve]', (d) => decide(d.approve, 'approve'));
  onClick(el, '[data-reject]', (d) => decide(d.reject, 'reject'));
}

/** Teachers and admin: sign-ups waiting for a decision. */
export async function approvals({ el }) {
  header({ title: 'Approvals', sub: isAdmin() ? 'New students and teachers' : 'New students who signed up', back: '/home' });
  await approvalList(el);
}

export async function admin({ el, query }) {
  if (!isAdmin()) { header({ title: 'Admin panel' }); mount(el, empty('🔒', 'Admins only', 'This page is for the academy admin.')); return; }
  const tab = ['approvals', 'users', 'access', 'leads', 'enrolments', 'teachers'].includes(query.tab) ? query.tab : 'approvals';
  header({ title: 'Admin panel', sub: isMainAdmin() ? 'Approvals, accounts, access rules and ad leads' : 'Co-admin · approvals, accounts, access rules and ad leads' });
  const s = await get('/admin/summary');
  const stat = (ic, v, l, g) => html`<div class="stat ${g}"><div class="ic">${ic}</div><div class="v">${v}</div><div class="l">${l}</div></div>`;
  mount(el, html`<div class="stats" style="margin-bottom:16px">${stat('🎓', s.students, 'Students', 'ocean')}${stat('🧑‍🏫', s.teachers, 'Teachers', 'grape')}
      ${stat('⏳', s.pending, 'Waiting', 'sunset')}${stat('👥', s.batches, 'Batches', 'mint')}${stat('💬', s.messages_today, 'Messages today', 'royal')}${stat('📈', s.leads_new ?? 0, 'New ad leads', 'rose')}${stat('🎥', s.live_now ?? 0, 'Live now', 'ocean')}${stat('✋', s.enrollments_pending ?? 0, 'Join requests', 'grape')}${stat('🧑‍🏫', s.teacher_requests_pending ?? 0, 'Teacher requests', 'sunset')}</div>
    ${urlTabs([['approvals', `Approvals${s.pending ? ' (' + s.pending + ')' : ''}`], ['users', 'All users'], ['access', 'Access rules'], ['leads', `Ad leads${s.leads_new ? ' (' + s.leads_new + ')' : ''}`], ['enrolments', `Requests${s.enrollments_pending ? ' (' + s.enrollments_pending + ')' : ''}`], ['teachers', `Teacher requests${s.teacher_requests_pending ? ' (' + s.teacher_requests_pending + ')' : ''}`]], tab)}<div id="tab"></div>`);
  const box = $('#tab', el);
  if (tab === 'approvals') return approvalList(box);
  if (tab === 'access') return accessRules(box, s.settings);
  if (tab === 'leads') return leads(box, query);
  if (tab === 'enrolments') return enrolmentsTab(box, query);
  if (tab === 'teachers') return requestsTab(box, query, { tab: 'teachers' });
  return users(box, query);
}

async function users(el, query) {
  const role = query.role || '', status = query.status || '', q = query.q || '';
  mount(el, html`<form class="row wrap" id="filters" style="margin-bottom:12px">
      <input class="input grow" type="search" name="q" value="${q}" placeholder="Search name, phone, roll no…" aria-label="Search users">
      <select class="input" name="role" aria-label="Role" style="max-width:160px">${[['', 'All roles'], ['student', 'Students'], ['teacher', 'Teachers'], ['admin', 'Admin']].map(([v, l]) => html`<option value="${v}" ${v === role ? 'selected' : ''}>${l}</option>`)}</select>
      <select class="input" name="status" aria-label="Status" style="max-width:160px">${[['', 'Any status'], ['approved', 'Approved'], ['pending', 'Pending'], ['rejected', 'Rejected'], ['inactive', 'Inactive']].map(([v, l]) => html`<option value="${v}" ${v === status ? 'selected' : ''}>${l}</option>`)}</select>
      <button class="btn tonal">Filter</button></form><div id="list">${'…'}</div>`);
  $('#filters', el).addEventListener('submit', (e) => {
    e.preventDefault();
    const fd = new FormData(e.target); const p = new URLSearchParams({ tab: 'users' });
    for (const [k, v] of fd) if (v) p.set(k, v);
    nav('/app/admin?' + p);
  });
  const list = await get('/admin/users', { role, status, q, limit: 200 });
  mount($('#list', el), list.length ? html`<div class="card flush">${list.map(userRow)}</div>` : empty('🔎', 'No users found', 'Try a different search.'));
}

async function accessRules(el, settings) {
  const site = await get('/admin/site-settings').catch(() => ({ tiktok_pixel_id: '' }));
  const sw = ([k, label, hint]) => html`<label class="row" style="justify-content:space-between;cursor:pointer;gap:16px">
      <span><span class="t">${label}</span><br><span class="small muted">${hint}</span></span>
      <span class="switch"><input type="checkbox" data-key="${k}" ${settings[k] ? 'checked' : ''} aria-label="${label}"><i></i></span></label>`;
  mount(el, html`<p class="muted small" style="margin-top:0">Changes apply at once to the website and the Android app.</p>
    ${GROUPS.map(([g, a, b]) => html`<div class="sec">${g}</div><div class="card"><div class="stack">${RULES.slice(a, b).map(sw)}</div></div>`)}
    <div class="sec">TikTok Ads</div>
    <form class="card stack" id="pixel" novalidate><div class="form-err"></div>
      <label class="field"><span>TikTok Pixel ID</span><input class="input" name="tiktok_pixel_id" value="${site.tiktok_pixel_id || ''}" placeholder="e.g. CQ1A2B3C4D5E6F7G8H9I" autocomplete="off" spellcheck="false">
        <div class="hint">From TikTok Ads Manager → Tools → Events → Web events. Used only on the Find a tutor and Become a tutor pages; leave empty to send nothing to TikTok.</div></label>
      <div class="row wrap"><button class="btn tonal">Save Pixel ID</button>
        <a class="btn ghost sm" href="/find-tutor" target="_blank" rel="noopener">Open Find a tutor ↗</a><a class="btn ghost sm" href="/become-tutor" target="_blank" rel="noopener">Open Become a tutor ↗</a></div></form>
    <div class="sec">Fees for classes and paid courses</div>
    <form class="card stack" id="payinfo" novalidate><div class="form-err"></div>
      <label class="field"><span>Payment details shown to students</span><textarea class="input" name="course_payment_instructions" rows="4" placeholder="e.g. JazzCash / Easypaisa: 0300-0000000 (Account name)&#10;Bank: Meezan Bank, IBAN PK00 MEZN 0000 0000 0000 0000&#10;Send the transaction ID in the form.">${site.course_payment_instructions || ''}</textarea>
        <div class="hint">Students see this when they ask to join a class or enrol in a paid course. Approve them in the Requests tab.</div></label>
      <div class="row wrap"><button class="btn tonal">Save payment details</button><a class="btn ghost sm" href="/app/courses" data-link>🎓 Manage courses</a></div></form>`);
  el.querySelectorAll('[data-key]').forEach((cb) => cb.addEventListener('change', async () => {
    cb.disabled = true;
    try { await put('/admin/settings', { [cb.dataset.key]: cb.checked }); toast(`${RULES.find((r) => r[0] === cb.dataset.key)[1]}: ${cb.checked ? 'on' : 'off'}`); loadSession(true); }
    catch (e) { cb.checked = !cb.checked; toast(e.message, true); }
    finally { cb.disabled = false; }
  }));
  $('#pixel', el).addEventListener('submit', async (e) => {
    e.preventDefault(); const f = e.target; clearFormErrors(f); $('.form-err', f).innerHTML = '';
    try { const r = await put('/admin/site-settings', { tiktok_pixel_id: f.tiktok_pixel_id.value.trim() }); f.tiktok_pixel_id.value = r.tiktok_pixel_id; toast(r.tiktok_pixel_id ? 'TikTok Pixel saved' : 'TikTok Pixel removed'); }
    catch (err) { showFormError(f, err); }
  });
  $('#payinfo', el).addEventListener('submit', async (e) => {
    e.preventDefault(); const f = e.target; clearFormErrors(f); $('.form-err', f).innerHTML = '';
    try { await put('/admin/site-settings', { course_payment_instructions: f.course_payment_instructions.value }); toast('Payment details saved'); }
    catch (err) { showFormError(f, err); }
  });
}

// ------------------------------------------------------------------ v1.4 ad leads
const KIND = { find_tutor: ['🔎', 'Find a tutor', 'ocean'], become_tutor: ['🧑‍🏫', 'Become a tutor', 'grape'] };
const LSTATUS = { new: ['New', 'warn'], contacted: ['Contacted', 'info'], converted: ['Converted', 'ok'], closed: ['Closed', ''] };
const wa = (n) => 'https://wa.me/' + String(n || '').replace(/\D/g, '').replace(/^0/, '92');

async function leads(el, query) {
  const kind = KIND[query.kind] ? query.kind : '', status = LSTATUS[query.status] ? query.status : '', q = query.q || '';
  mount(el, html`<form class="row wrap" id="lf" style="margin-bottom:12px">
      <input class="input grow" type="search" name="q" value="${q}" placeholder="Search name, phone, city, subject…" aria-label="Search leads">
      <select class="input" name="kind" aria-label="Form" style="max-width:180px">${[['', 'Both forms'], ['find_tutor', 'Find a tutor'], ['become_tutor', 'Become a tutor']].map(([v, l]) => html`<option value="${v}" ${v === kind ? 'selected' : ''}>${l}</option>`)}</select>
      <select class="input" name="status" aria-label="Status" style="max-width:160px">${[['', 'Any status'], ...Object.entries(LSTATUS).map(([k, [l]]) => [k, l])].map(([v, l]) => html`<option value="${v}" ${v === status ? 'selected' : ''}>${l}</option>`)}</select>
      <button class="btn tonal">Filter</button><button type="button" class="btn ghost" id="csv">⬇ CSV</button></form><div id="ll"></div>`);
  $('#lf', el).addEventListener('submit', (e) => {
    e.preventDefault(); const p = new URLSearchParams({ tab: 'leads' });
    for (const [k, v] of new FormData(e.target)) if (v) p.set(k, v);
    nav('/admin?' + p);
  });
  $('#csv', el).addEventListener('click', async () => {
    const r = await fetch('/api/admin/leads/export?' + new URLSearchParams({ kind, status, q }), { headers: { Authorization: 'Bearer ' + session.get()?.access_token } });
    if (!r.ok) { toast('Export failed — try again', true); return; }
    const a = document.createElement('a'); a.href = URL.createObjectURL(await r.blob()); a.download = `leads-${new Date().toISOString().slice(0, 10)}.csv`; a.click();
  });
  const list = await get('/admin/leads', { kind, status, q, limit: 200 });
  const box = $('#ll', el);
  if (!list.length) {
    mount(box, empty('📈', 'No ad leads yet', 'Requests from the Find a tutor and Become a tutor pages appear here. Use these links in your TikTok ads:',
      html`<div class="stack" style="text-align:left"><code class="small">https://learnfastacademy.site/find-tutor?utm_source=tiktok&amp;utm_campaign=NAME</code><code class="small">https://learnfastacademy.site/become-tutor?utm_source=tiktok&amp;utm_campaign=NAME</code></div>`));
    return;
  }
  mount(box, html`<div class="stack">${list.map((l) => html`<div class="card" data-lead="${l.id}">
    <div class="row" style="align-items:flex-start"><div class="bub ${KIND[l.kind][2]}">${KIND[l.kind][0]}</div>
      <div class="grow"><div class="spread"><div class="t">${l.name}</div><span class="badge ${LSTATUS[l.status][1]}">${LSTATUS[l.status][0]}</span></div>
        <div class="small muted">${KIND[l.kind][1]} · ${ago(l.created_at)}${l.utm_source ? ' · from ' + l.utm_source + (l.utm_campaign ? ' / ' + l.utm_campaign : '') : ''}</div>
        <dl class="kv">${[['Phone', l.phone], ['WhatsApp', l.whatsapp], ['City', [l.city, l.area].filter(Boolean).join(', ')], ['Class', l.class_level], ['Subjects', l.subjects],
          ['Mode', { home: 'Home tuition', online: 'Online', either: 'Home or online' }[l.mode]], ['Timing', l.preferred_timing], ['Budget', l.budget], ['Qualification', l.qualification],
          ['Experience', l.experience_years != null ? l.experience_years + ' years' : ''], ['Message', l.message], ['Note', l.admin_note]].filter(([, v]) => v).map(([k, v]) => html`<dt>${k}</dt><dd>${v}</dd>`)}</dl>
        <div class="row wrap" style="justify-content:flex-end;margin-top:10px">
          <a class="btn tonal sm" href="${wa(l.whatsapp || l.phone)}" target="_blank" rel="noopener">💬 WhatsApp</a><a class="btn ghost sm" href="tel:${l.phone}">📞 Call</a>
          <button class="btn ghost sm" data-ledit="${l.id}">Update</button><button class="btn ghost sm" data-ldel="${l.id}" style="color:var(--error)">Delete</button></div></div></div></div>`)}</div>`);
  onClick(box, '[data-ledit]', (d) => {
    const l = list.find((x) => String(x.id) === d.ledit);
    modal({ title: `Update ${l.name}`, body: html`<label class="field"><span>Status</span><select class="input" name="status">${Object.entries(LSTATUS).map(([k, [lab]]) => html`<option value="${k}" ${k === l.status ? 'selected' : ''}>${lab}</option>`)}</select></label>
      <label class="field"><span>Note (only admins see this)</span><textarea class="input" name="admin_note" rows="3">${l.admin_note || ''}</textarea></label>`,
      onSubmit: async (fd) => { await patch(`/admin/leads/${l.id}`, { status: fd.get('status'), admin_note: fd.get('admin_note') }); toast('Saved'); route(); } });
  });
  onClick(box, '[data-ldel]', async (d) => { if (await confirmBox('Delete this request?', 'This cannot be undone.')) { await del(`/admin/leads/${d.ldel}`); toast('Deleted'); route(); } });
}

export async function adminUser({ el, params }) {
  header({ title: 'User', back: '/admin?tab=users' });
  if (!isAdmin()) { mount(el, empty('🔒', 'Admins only')); return; }
  const u = await get(`/admin/users/${params.id}`);
  header({ title: u.name, sub: roleLabel(u), back: '/admin?tab=users' });
  const isAdm = u.role === 'admin';
  const self = u.id === state.user?.id;
  const locked = !isMainAdmin() && (u.extended_access || self); // co-admins cannot change other co-admins or themselves
  mount(el, html`<div class="card"><div class="row"><span class="bub ${u.role === 'teacher' ? 'grape' : 'ocean'}">${u.name.trim()[0].toUpperCase()}</span>
      <div class="grow"><div class="t">${u.name}</div><div class="small muted">${u.phone || ''}${u.roll_no ? ' · Roll ' + u.roll_no : ''} · joined ${fmtDate(u.created_at)}</div></div>${statusBadge(u)}</div>
    ${details(u)}</div>
    ${u.role === 'teacher' && isMainAdmin() ? html`<div class="sec">Admin access</div><div class="card"><label class="row" style="justify-content:space-between;cursor:pointer;gap:16px">
      <span><span class="t">Extended admin access (co-admin)</span><br><span class="small muted">${u.name} also gets the admin panel: approvals, all users, access rules and ad leads. Only you can turn this on or off, and co-admins cannot change your account.</span></span>
      <span class="switch"><input type="checkbox" id="coadmin" ${u.extended_access ? 'checked' : ''} aria-label="Extended admin access"><i></i></span></label></div>` : ''}
    ${u.role === 'student' ? html`<div class="sec spread"><span>Classes & subject teachers</span><a class="btn ghost sm" href="/app/admin?tab=enrolments&status=all&q=${encodeURIComponent(u.phone || u.name)}" data-link>Requests</a></div><div id="stt"><div class="skel"></div></div>` : ''}
    ${isAdm ? html`<div class="banner info" style="margin-top:12px">🛡️ This is the main academy admin account.${isMainAdmin() ? ' Change its password from Settings.' : ''}</div>`
    : locked ? html`<div class="banner info" style="margin-top:12px">🛡️ ${self ? 'This is your account. Ask the main admin to change it.' : 'This teacher is a co-admin. Only the main admin can change their account.'}</div>` : html`
    <div class="sec">Actions</div><div class="card flush">
      ${u.approval_status !== 'approved' ? html`<button class="li" data-do="approve"><span class="bub sm mint">✓</span><span class="grow t">Approve</span></button>` : ''}
      ${u.approval_status !== 'rejected' ? html`<button class="li" data-do="reject"><span class="bub sm rose">✕</span><span class="grow t">Reject sign-up</span></button>` : ''}
      <button class="li" data-do="active"><span class="bub sm ${u.is_active ? 'rose' : 'mint'}">${u.is_active ? '⛔' : '▶'}</span><span class="grow t">${u.is_active ? 'Deactivate account' : 'Activate account'}</span></button>
      <button class="li" data-do="role"><span class="bub sm grape">⇄</span><span class="grow t">Make ${u.role === 'teacher' ? 'student' : 'teacher'}</span></button>
      <button class="li" data-do="edit"><span class="bub sm ocean">✎</span><span class="grow t">Edit name / roll no</span></button>
      <button class="li" data-do="reset"><span class="bub sm sunset">🔑</span><span class="grow t">Reset password</span></button></div>`}`);
  $('#coadmin', el)?.addEventListener('change', async (e) => {
    const on = e.target.checked; e.target.disabled = true;
    try { await patch(`/admin/users/${u.id}`, { extended_access: on }); toast(on ? `${u.name} is now a co-admin` : `${u.name} is no longer a co-admin`); }
    catch (err) { e.target.checked = !on; toast(err.message, true); }
    finally { e.target.disabled = false; }
  });
  if (u.role === 'student') studentTeachers($('#stt', el), u).catch((e) => mount($('#stt', el), html`<div class="card small muted">${e.message}</div>`));
  onClick(el, '[data-do]', async (d) => {
    const act = d.do;
    if (act === 'approve' || act === 'reject') {
      if (act === 'reject' && !(await confirmBox(`Reject ${u.name}?`, 'They will not be able to sign in.', 'Reject'))) return;
      await post(`/approvals/${u.id}/${act}`); toast('Saved'); route();
    } else if (act === 'active') {
      if (u.is_active && !(await confirmBox(`Deactivate ${u.name}?`, 'They are signed out everywhere and cannot sign in until you activate them again.', 'Deactivate'))) return;
      await patch(`/admin/users/${u.id}`, { is_active: !u.is_active }); toast('Saved'); route();
    } else if (act === 'role') {
      const to = u.role === 'teacher' ? 'student' : 'teacher';
      if (!(await confirmBox(`Make ${u.name} a ${to}?`, to === 'teacher' ? 'Teachers can manage batches, content and students.' : 'They lose teacher tools.', 'Change role', false))) return;
      await patch(`/admin/users/${u.id}`, { role: to }); toast('Role changed'); route();
    } else if (act === 'edit') {
      modal({ title: 'Edit user', body: html`<label class="field"><span>Name</span><input class="input" name="name" value="${u.name}" required></label>
        <label class="field"><span>Roll no</span><input class="input" name="roll_no" value="${u.roll_no || ''}"></label>`,
        onSubmit: async (fd) => { await patch(`/admin/users/${u.id}`, { name: fd.get('name'), roll_no: fd.get('roll_no') }); toast('Saved'); route(); } });
    } else if (act === 'reset') {
      if (!(await confirmBox(`Reset ${u.name}'s password?`, 'They are signed out and must use the new temporary password.', 'Reset', false))) return;
      const r = await post(`/admin/users/${u.id}/reset-password`);
      modal({ title: 'Temporary password', submit: 'Done', cancel: '', body: html`<p class="muted">Give this password to ${u.name}. They should change it after signing in.</p>
        <div class="code-box" style="font-size:1.4rem;font-weight:700;letter-spacing:.06em;text-align:center;padding:14px;border-radius:12px;background:var(--c-high)">${r.temporary_password}</div>` });
    }
  });
}

/** v1.4: the student's classes with the teacher of every subject; the admin can change them here. */
async function studentTeachers(box, u) {
  const r = await get(`/admin/users/${u.id}/teachers`);
  const classes = r.classes.filter((c) => !c.is_course);
  if (!classes.length) {
    mount(box, html`<div class="card small muted">${u.name} is not in a class yet. When they ask to join one, approve it in <a href="/app/admin?tab=enrolments" data-link>Requests</a> and choose their teachers.</div>`);
    return;
  }
  mount(box, html`<div class="stack">${classes.map((c) => html`<form class="card stack" data-cls="${c.id}"><div class="t">🏫 ${c.name}</div>
    ${c.subjects.length ? c.subjects.map((s) => html`<label class="field"><span>${s.name}</span><select class="input" name="t_${s.id}">
        <option value="">— No teacher —</option>${r.teacher_options.map((o) => html`<option value="${o.id}" ${o.id === s.my_teacher_id ? 'selected' : ''}>${o.name}${o.id === s.teacher_id ? ' · usual teacher' : ''}</option>`)}</select></label>`)
      : html`<div class="small muted">This class has no subjects yet.</div>`}
    ${c.subjects.length ? html`<div class="row" style="justify-content:flex-end"><button class="btn tonal sm">Save teachers</button></div>` : ''}</form>`)}</div>`);
  box.querySelectorAll('form[data-cls]').forEach((f) => f.addEventListener('submit', async (e) => {
    e.preventDefault();
    const c = classes.find((x) => String(x.id) === f.dataset.cls);
    const fd = new FormData(f);
    try {
      await put(`/admin/users/${u.id}/teachers`, { batch_id: c.id, teachers: c.subjects.map((s) => ({ subject_id: s.id, teacher_id: fd.get('t_' + s.id) ? Number(fd.get('t_' + s.id)) : null })) });
      toast('Teachers saved');
    } catch (err) { toast(err.message, true); }
  }));
}
