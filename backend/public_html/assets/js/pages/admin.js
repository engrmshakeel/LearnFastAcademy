import { html, mount, $, get, post, put, patch, del, modal, toast, confirmBox, ago, fmtDate, session, showFormError, clearFormErrors } from '../core.js?v=30';
import { header, isAdmin, isMainAdmin, empty, route, roleLabel, nav, loadSession, state, can } from '../app.js?v=30';
import { urlTabs, onClick, input } from './_ui.js?v=30';
import { enrolmentsTab } from './courses.js?v=30';
import { loadAcademy } from './payment.js?v=30';
import { requestsTab } from './requests.js?v=30';
import { paymentsTab } from './fees.js?v=30';
import { integrationsTab } from './integrations.js?v=30';
import { loginDetails } from './people.js?v=30';
import { teachersTab } from './teachers.js?v=30';
import { contentTab } from './contentlib.js?v=30'; // v2.4

const RULES = [
  ['student_signup_enabled', 'Student sign-up', 'New students can create an account on the website and app.'],
  ['teacher_signup_enabled', 'Teacher sign-up', 'New teachers can request an account.'],
  ['teacher_approval_required', 'Approve new teachers', 'New teachers wait until you approve them.'],
  ['students_access_enabled', 'Student access', 'Turn off to stop every student from signing in (holidays, maintenance).'],
  ['discussion_enabled', 'Discussion rooms', 'Students can open their batch discussion room.'],
  ['discussion_students_can_post', 'Students can post', 'Turn off to make rooms read-only for students (announcements only).'],
  ['teacher_contact_visible', "Show teachers' contact details", "Students see their teachers' phone, WhatsApp and email on their home page."],
  ['live_classes_enabled', 'Live online classes', 'Students can see and join live video classes. Teachers can still schedule them.'],
  ['courses_enabled', 'Freelancing Courses', 'Students can see the course catalog and send enrolment requests. Enrolled students keep their lessons.'],
  ['lead_forms_enabled', 'Find a tutor / Become a tutor forms', 'The public ad pages accept new requests (TikTok and other ads).'],
  ['notifications_required', 'Phone notifications are required', 'On: the Android app asks everyone to allow notifications and cannot be used until they do. Off: each user chooses.'],
];
// New students always get into their panel; each class or course they want is approved under "Requests".
const GROUPS = [['Sign-up & approval', 0, 3], ['Students', 3, 4], ['Discussion, classes & courses', 4, 9], ['Website & ads', 9, 10], ['Android app', 10, 11]];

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
  const rows = [['Student ID', u.role === 'student' ? u.student_code : ''], ['Username', u.username], ['Class', p.class_level], ['Subjects', p.subjects],
    ['Timing', p.preferred_timing], ["Father's name", p.father_name], ['School', p.school],
    ['Parent / Guardian', [p.parent_name, u.guardian_phone].filter(Boolean).join(' · ')], ['Guardian WhatsApp', p.guardian_whatsapp],
    ['WhatsApp', u.whatsapp], ['Date of birth', p.dob ? fmtDate(p.dob) : ''], ['Gender', p.gender ? p.gender[0].toUpperCase() + p.gender.slice(1) : ''],
    ['Area', p.area], ['Qualification', p.qualification], ['Experience', p.experience_years != null ? p.experience_years + ' years' : ''],
    ['Professional skills', [p.skills, p.other_skills].filter(Boolean).join(', ')], ['Freelancing & skills courses', p.skill_interests], ['About', p.bio], ['Email', u.email]]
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
  // v1.6: a co-admin sees only the tabs their permissions allow
  const allowed = { access: can('settings.manage'), lists: can('settings.manage'), leads: can('leads.manage'), audit: can('audit.view'), payments: can('fees.manage'), keys: isMainAdmin(), teachers_list: can('users.manage') || isMainAdmin(), content: can('academics.manage'), deletion: can('users.manage') };
  const tab = ['approvals', 'users', 'access', 'leads', 'enrolments', 'payments', 'teachers', 'lists', 'audit', 'keys', 'teachers_list', 'content', 'deletion'].includes(query.tab) && allowed[query.tab] !== false ? query.tab : 'approvals';
  header({ title: 'Admin panel', sub: isMainAdmin() ? 'Approvals, accounts, access rules and ad leads' : 'Co-admin · approvals, accounts, access rules and ad leads' });
  const s = await get('/admin/summary');
  const stat = (ic, v, l, g) => html`<div class="stat ${g}"><div class="ic">${ic}</div><div class="v">${v}</div><div class="l">${l}</div></div>`;
  mount(el, html`<div class="stats" style="margin-bottom:16px">${stat('🎓', s.students, 'Students', 'ocean')}${stat('🧑‍🏫', s.teachers, 'Teachers', 'grape')}
      ${stat('⏳', s.pending, 'Waiting', 'sunset')}${stat('👥', s.batches, 'Batches', 'mint')}${stat('💬', s.messages_today, 'Messages today', 'royal')}${stat('📈', s.leads_new ?? 0, 'New ad leads', 'rose')}${stat('🎥', s.live_now ?? 0, 'Live now', 'ocean')}${stat('✋', s.enrollments_pending ?? 0, 'Join requests', 'grape')}${stat('🧑‍🏫', s.teacher_requests_pending ?? 0, 'Teacher requests', 'sunset')}${can('fees.manage') ? stat('💳', s.payments_pending ?? 0, 'Fee payments', 'mint') : ''}${can('news.manage') ? html`<a href="/app/news/review" data-link style="color:inherit;text-decoration:none">${stat('🗞', s.edu_pending ?? 0, 'News to review', 'royal')}</a>` : ''}</div>
    ${urlTabs([['approvals', `Approvals${s.pending ? ' (' + s.pending + ')' : ''}`], ['users', 'All users'], ['teachers_list', '🧑‍🏫 Teachers'], ['content', '📚 Content library'], ['deletion', '🗑 Deletion requests'], ['access', 'Access rules'], ['leads', `Ad leads${s.leads_new ? ' (' + s.leads_new + ')' : ''}`], ['enrolments', `Requests${s.enrollments_pending ? ' (' + s.enrollments_pending + ')' : ''}`], ['payments', `Fee payments${s.payments_pending ? ' (' + s.payments_pending + ')' : ''}`], ['teachers', `Teacher requests${s.teacher_requests_pending ? ' (' + s.teacher_requests_pending + ')' : ''}`], ['lists', 'Lists'], ['audit', 'Activity log'], ['keys', '🔐 Integrations']].filter(([k]) => allowed[k] !== false), tab)}<div id="tab"></div>`);
  const box = $('#tab', el);
  if (tab === 'approvals') return approvalList(box);
  if (tab === 'access') return accessRules(box, s.settings);
  if (tab === 'leads') return leads(box, query);
  if (tab === 'enrolments') return enrolmentsTab(box, query);
  if (tab === 'teachers') return requestsTab(box, query, { tab: 'teachers' });
  if (tab === 'lists') return listsTab(box, query);
  if (tab === 'payments') return paymentsTab(box, query);
  if (tab === 'audit') return auditTab(box, query);
  if (tab === 'keys') return integrationsTab(box);
  if (tab === 'teachers_list') return teachersTab(box, query);
  if (tab === 'content') return contentTab(box, query);
  if (tab === 'deletion') return deletionTab(box, query); // v2.5
  return users(box, query);
}

async function users(el, query) {
  const role = query.role || '', status = query.status || '', q = query.q || '';
  mount(el, html`<form class="row wrap" id="filters" style="margin-bottom:12px">
      <input class="input grow" type="search" name="q" value="${q}" placeholder="Search name, phone, username, roll no…" aria-label="Search users">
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

const field = (name, label, value) => html`<label class="field"><span>${label}</span><input class="input" name="${name}" value="${value || ''}" autocomplete="off"></label>`;

// ------------------------------------------------------------------ v1.6 managed lists and activity log
const LISTS = [['class_level', 'Class levels', 'Shown on student sign-up.'], ['subject', 'Subjects', 'Shown on sign-up. Use a group such as "Arabic and Quran Education".'],
  ['course_type', 'Course types', 'Used to sort paid courses.'], ['freelance_category', 'Freelancing & professional categories', 'Courses with a category appear in Freelancing & Professional Skills.'],
  ['teacher_skill', 'Teacher professional skills', 'Shown on teacher sign-up.']];

async function listsTab(el, query) {
  const kind = LISTS.some(([k]) => k === query.kind) ? query.kind : 'class_level';
  const all = await get('/admin/lookups');
  const items = all[kind] || [];
  const [, title, hint] = LISTS.find(([k]) => k === kind);
  mount(el, html`<div class="chips" style="margin-bottom:12px">${LISTS.map(([k, t]) => html`<a class="chip ${k === kind ? 'on' : ''}" href="/app/admin?tab=lists&kind=${k}" data-link>${t}</a>`)}</div>
    <div class="card"><div class="spread"><div><div class="t">${title}</div><div class="small muted">${hint}</div></div><button class="btn sm" id="addItem">＋ Add</button></div></div>
    <div class="card flush" style="margin-top:10px">${items.length ? items.map((x) => html`<div class="li">
      <span class="small muted" style="width:28px">${x.seq}</span>
      <span class="grow"><span class="t" style="${x.is_active ? '' : 'opacity:.5;text-decoration:line-through'}">${x.name}</span>${x.group ? html`<br><span class="small muted">${x.group}</span>` : ''}</span>
      ${x.is_active ? '' : html`<span class="badge">Off</span>`}
      <button class="btn ghost sm" data-edit="${x.id}">Edit</button>
      <button class="btn ghost sm" data-flip="${x.id}">${x.is_active ? 'Switch off' : 'Switch on'}</button>
      <button class="btn ghost sm" data-del="${x.id}" style="color:var(--error)">Delete</button></div>`) : html`<div class="li small muted">No items yet.</div>`}</div>`);
  const find = (id) => items.find((x) => String(x.id) === String(id));
  const form = (x = null) => modal({ title: x ? 'Edit item' : 'Add to ' + title, submit: x ? 'Save' : 'Add',
    body: html`${field('name', 'Name', x?.name)}${kind === 'subject' ? field('group', 'Group (optional)', x?.group) : ''}${field('seq', 'Order (number)', x ? String(x.seq) : '')}`,
    onSubmit: async (fd) => {
      const body = { name: fd.get('name'), seq: fd.get('seq') ? Number(fd.get('seq')) : undefined };
      if (kind === 'subject') body.group = fd.get('group') || null;
      if (x) await patch(`/admin/lookups/${x.id}`, body); else await post('/admin/lookups', { kind, ...body });
      toast('Saved'); route();
    } });
  $('#addItem', el).addEventListener('click', () => form());
  onClick(el, '[data-edit]', (d) => form(find(d.edit)));
  onClick(el, '[data-flip]', async (d) => { const x = find(d.flip); await patch(`/admin/lookups/${x.id}`, { is_active: !x.is_active }); route(); });
  onClick(el, '[data-del]', async (d) => {
    const x = find(d.del);
    if (!(await confirmBox(`Delete "${x.name}"?`, 'If courses still use it, it is switched off instead so they keep it.'))) return;
    const r = await del(`/admin/lookups/${x.id}`); toast(r?.message || 'Deleted'); route();
  });
}

async function auditTab(el, query) {
  const list = await get('/admin/audit', { action: query.action || '', limit: 100 });
  const label = (a) => a.action.replace(/[._]/g, ' ');
  mount(el, html`<p class="small muted" style="margin-top:0">Important admin actions: approvals, account changes, fees, settings, deletions. Newest first.</p>
    ${list.length ? html`<div class="card flush">${list.map((a) => html`<div class="li"><span class="bub sm royal">🧾</span>
      <span class="grow"><span class="t">${label(a)}</span>${a.target_type ? html` <span class="small muted">${a.target_type} #${a.target_id ?? ''}</span>` : ''}<br>
        <span class="small muted">${a.user_name || 'System'} · ${fmtDate(a.created_at, true)}</span>
        ${a.details ? html`<br><code class="small" style="white-space:pre-wrap;word-break:break-word">${JSON.stringify(a.details).slice(0, 300)}</code>` : ''}</span></div>`)}</div>`
      : empty('🧾', 'No activity yet', 'Admin actions will be listed here.')}`);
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
    <div class="sec">Payment accounts</div>
    <form class="card stack" id="accounts" novalidate><div class="form-err"></div>
      <div class="small muted">Shown on Fees &amp; Payments, class join and paid-course checkout, with copy buttons. Leave a number empty to hide that method.</div>
      <div class="form-grid">${field('jazzcash_number', 'JazzCash account / mobile number', site.jazzcash_number)}${field('jazzcash_title', 'JazzCash account holder', site.jazzcash_title)}</div>
      <div class="form-grid">${field('bank_name', 'Bank name', site.bank_name)}${field('bank_title', 'Bank account title', site.bank_title)}</div>
      ${field('bank_account', 'Bank account number', site.bank_account)}
      <div class="form-grid">${field('academy_phone', 'Official academy contact number', site.academy_phone)}${field('academy_whatsapp', 'Academy WhatsApp number', site.academy_whatsapp)}</div>
      <div class="small muted">The WhatsApp number is shown on the website and in the app, and is added to messages sent to parents.</div>
      <div class="row wrap"><button class="btn tonal">Save payment accounts</button></div></form>
    <div class="sec">Extra payment instructions (optional)</div>
    <form class="card stack" id="payinfo" novalidate><div class="form-err"></div>
      <label class="field"><span>Extra payment details shown to students</span><textarea class="input" name="course_payment_instructions" rows="4" placeholder="e.g. JazzCash / Easypaisa: 0300-0000000 (Account name)&#10;Bank: Meezan Bank, IBAN PK00 MEZN 0000 0000 0000 0000&#10;Send the transaction ID in the form.">${site.course_payment_instructions || ''}</textarea>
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
  $('#accounts', el).addEventListener('submit', async (e) => {
    e.preventDefault(); const f = e.target; clearFormErrors(f); $('.form-err', f).innerHTML = '';
    const body = {}; for (const k of ['jazzcash_number', 'jazzcash_title', 'bank_name', 'bank_title', 'bank_account', 'academy_phone', 'academy_whatsapp']) body[k] = f[k].value.trim();
    try { await put('/admin/site-settings', body); toast('Payment accounts saved'); loadAcademy(true); }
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

/** v1.6 main admin: switch individual permissions of a teacher or co-admin on and off (saved at once). */
async function permissionsPanel(box, u) {
  const p = await get(`/admin/users/${u.id}/permissions`);
  const group = (g, title, hint) => {
    const list = p.permissions.filter((x) => x.group === g);
    return list.length ? html`<div class="card"><div class="t">${title}</div><div class="small muted" style="margin-bottom:8px">${hint}</div><div class="stack">
      ${list.map((x) => html`<label class="row" style="justify-content:space-between;cursor:pointer;gap:16px">
        <span><span class="t">${x.label}</span><br><span class="small muted">${x.hint}${x.customised ? '' : ' · default'}</span></span>
        <span class="switch"><input type="checkbox" data-perm="${x.key}" ${x.allowed ? 'checked' : ''} ${p.editable ? '' : 'disabled'} aria-label="${x.label}"><i></i></span></label>`)}</div></div>` : '';
  };
  mount(box, html`${p.is_co_admin ? group('admin', 'Admin panel (co-admin)', 'What this co-admin may do in the admin panel. The server refuses anything switched off.') : ''}
    ${group('teacher', 'Teaching', 'Applies to this teacher in the app and on the website.')}`);
  box.querySelectorAll('[data-perm]').forEach((cb) => cb.addEventListener('change', async () => {
    cb.disabled = true;
    try { await put(`/admin/users/${u.id}/permissions`, { [cb.dataset.perm]: cb.checked }); toast(`${cb.closest('label').querySelector('.t').textContent}: ${cb.checked ? 'allowed' : 'not allowed'}`); }
    catch (e) { cb.checked = !cb.checked; toast(e.message, true); }
    finally { cb.disabled = false; }
  }));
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
      <div class="grow"><div class="t">${u.name}</div><div class="small muted">${u.username ? '@' + u.username + ' · ' : ''}${u.phone || ''}${u.roll_no ? ' · Roll ' + u.roll_no : ''} · joined ${fmtDate(u.created_at)}</div></div>${statusBadge(u)}</div>
    ${details(u)}</div>
    ${u.role === 'teacher' && isMainAdmin() ? html`<div class="sec">Admin access</div><div class="card"><label class="row" style="justify-content:space-between;cursor:pointer;gap:16px">
      <span><span class="t">Extended admin access (co-admin)</span><br><span class="small muted">${u.name} also gets the admin panel: approvals, all users, access rules and ad leads. Only you can turn this on or off, and co-admins cannot change your account.</span></span>
      <span class="switch"><input type="checkbox" id="coadmin" ${u.extended_access ? 'checked' : ''} aria-label="Extended admin access"><i></i></span></label></div>
    <div class="sec">Permissions</div><div id="perms"><div class="skel"></div></div>` : ''}
    ${!isAdm && isMainAdmin() ? html`<div class="sec">What ${u.name} sees</div><div class="card"><label class="row" style="justify-content:space-between;cursor:pointer;gap:16px">
      <span><span class="t">Show "About & Credits"</span><br><span class="small muted">Off: the About & Credits page and its menu item are hidden for ${u.name} on the website and in the app.</span></span>
      <span class="switch"><input type="checkbox" id="credits" ${u.show_credits !== false ? 'checked' : ''} aria-label="Show About and Credits"><i></i></span></label></div>` : ''}
    ${u.role === 'student' ? html`<div class="sec spread"><span>Classes & subject teachers</span><a class="btn ghost sm" href="/app/admin?tab=enrolments&status=all&q=${encodeURIComponent(u.phone || u.name)}" data-link>Requests</a></div><div id="stt"><div class="skel"></div></div>` : ''}
    ${isAdm ? html`<div class="banner info" style="margin-top:12px">🛡️ This is the main academy admin account.${isMainAdmin() ? ' Change its password from Settings.' : ''}</div>`
    : locked ? html`<div class="banner info" style="margin-top:12px">🛡️ ${self ? 'This is your account. Ask the main admin to change it.' : 'This teacher is a co-admin. Only the main admin can change their account.'}</div>` : html`
    <div class="sec">Actions</div><div class="card flush">
      ${u.approval_status !== 'approved' ? html`<button class="li" data-do="approve"><span class="bub sm mint">✓</span><span class="grow t">Approve</span></button>` : ''}
      ${u.approval_status !== 'rejected' ? html`<button class="li" data-do="reject"><span class="bub sm rose">✕</span><span class="grow t">Reject sign-up</span></button>` : ''}
      <button class="li" data-do="active"><span class="bub sm ${u.is_active ? 'rose' : 'mint'}">${u.is_active ? '⛔' : '▶'}</span><span class="grow t">${u.is_active ? 'Deactivate account' : 'Activate account'}</span></button>
      <button class="li" data-do="role"><span class="bub sm grape">⇄</span><span class="grow t">Make ${u.role === 'teacher' ? 'student' : 'teacher'}</span></button>
      ${u.role === 'student' ? html`<a class="li" href="/app/students?q=${encodeURIComponent(u.username || u.phone || u.name)}" data-link><span class="bub sm ocean">✎</span><span class="grow t">Edit all details or delete (Students page)</span></a>`
        : html`<button class="li" data-do="edit"><span class="bub sm ocean">✎</span><span class="grow t">Edit name / roll no</span></button>`}
      <button class="li" data-do="reset"><span class="bub sm sunset">🔑</span><span class="grow t">Reset password</span></button></div>`}`);
  $('#credits', el)?.addEventListener('change', async (e) => { // v2.1
    const on = e.target.checked; e.target.disabled = true;
    try { await patch(`/admin/users/${u.id}`, { show_credits: on }); toast(on ? 'About & Credits shown' : `About & Credits hidden for ${u.name}`); }
    catch (err) { e.target.checked = !on; toast(err.message, true); }
    finally { e.target.disabled = false; }
  });
  $('#coadmin', el)?.addEventListener('change', async (e) => {
    const on = e.target.checked; e.target.disabled = true;
    try { await patch(`/admin/users/${u.id}`, { extended_access: on }); toast(on ? `${u.name} is now a co-admin` : `${u.name} is no longer a co-admin`); route(); }
    catch (err) { e.target.checked = !on; toast(err.message, true); }
    finally { e.target.disabled = false; }
  });
  if (u.role === 'student') studentTeachers($('#stt', el), u).catch((e) => mount($('#stt', el), html`<div class="card small muted">${e.message}</div>`));
  if ($('#perms', el)) permissionsPanel($('#perms', el), u).catch((e) => mount($('#perms', el), html`<div class="card small muted">${e.message}</div>`));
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
      loginDetails(u.name, r.temporary_password, r.username, r.login_message, [u.phone, u.profile?.guardian_whatsapp, u.guardian_phone]); // v2.1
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

// ------------------------------------------------------------------ v2.5 account deletion requests (public /delete-account page)
async function deletionTab(box, query) {
  const status = ['open', 'done', 'rejected'].includes(query.status) ? query.status : 'open';
  const r = await get('/admin/deletion-requests', { status });
  mount(box, html`<div class="chips" style="margin-bottom:10px">${[['open', `Waiting (${r.open})`], ['done', 'Done'], ['rejected', 'Rejected']]
      .map(([k, l]) => html`<a class="chip ${k === status ? 'on' : ''}" href="/app/admin?tab=deletion&status=${k}" data-link>${l}</a>`)}</div>
    <p class="small muted" style="margin:0 0 10px">People who cannot sign in ask for deletion on learnfastacademy.site/delete-account. Signed-in users delete their own account in Settings. Please handle requests within 7 days.</p>
    ${r.items.length ? html`<div class="card flush">${r.items.map((x) => html`<div class="li" style="align-items:flex-start">
        <div class="bub rose">🗑</div>
        <div class="grow"><div class="t">${x.name} · ${x.phone}</div>
          <div class="s">${x.user_id ? (x.account_deleted ? 'Account already deleted' : html`Matches account: <a href="/app/admin/users/${x.user_id}" data-link>${x.account_name}</a> (${x.account_role})`) : 'No account with this phone number'}</div>
          ${x.note ? html`<div class="s">“${x.note}”</div>` : ''}<div class="s">${fmtDate(x.created_at, true)}</div></div>
        ${status === 'open' ? html`<div class="row wrap" style="justify-content:flex-end">
          ${x.user_id && !x.account_deleted ? html`<button class="btn danger sm" data-delreq="${x.id}">Delete account</button>` : ''}
          <button class="btn ghost sm" data-donereq="${x.id}">Mark done</button><button class="btn ghost sm" data-rejreq="${x.id}">Reject</button></div>` : ''}</div>`)}</div>`
      : empty('✅', status === 'open' ? 'No requests waiting' : 'Nothing here')}`);
  const find = (id) => r.items.find((x) => String(x.id) === id);
  onClick(box, '[data-donereq]', async (d) => { await patch(`/admin/deletion-requests/${d.donereq}`, { action: 'done' }); toast('Marked done'); route(); });
  onClick(box, '[data-rejreq]', async (d) => { await patch(`/admin/deletion-requests/${d.rejreq}`, { action: 'reject' }); toast('Rejected'); route(); });
  onClick(box, '[data-delreq]', (d) => {
    const x = find(d.delreq);
    modal({ title: `Delete ${x.account_name}?`, submit: 'Delete account', danger: true,
      body: html`<p style="margin:0">${x.account_role === 'teacher' ? 'The teacher account is deleted; their classes, lessons and tests move to the admin.'
          : 'Personal data is deleted. Fee and payment records are kept without the name, phone or screenshots.'} This cannot be undone.</p>
        ${input('confirm_name', `Type "${x.account_name}" to confirm`, '', { required: true })}`,
      onSubmit: async (fd) => { await patch(`/admin/deletion-requests/${x.id}`, { action: 'delete', confirm_name: fd.get('confirm_name') }); toast('Account deleted'); route(); } });
  });
}
