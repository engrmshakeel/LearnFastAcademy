import { html, mount, $, $$, get, post, patch, put, del, modal, toast, confirmBox, fmtDate, pct, formJson } from '../core.js?v=30';
import { header, batch, state, isTeacher, isAdmin, needBatch, empty, route, nav, loadSession, can, canCreateClass } from '../app.js?v=30';
import { input, onClick } from './_ui.js?v=30';
import { pickStudents, askRemove } from './requests.js?v=30';
import { payAccounts, wireCopy } from './payment.js?v=30';
import { studentFees } from './fees.js?v=30';
import { waBtn, wireWhatsApp } from './whatsapp.js?v=30';

// v1.5: a teacher without admin rights adds or removes students through requests the admin approves.
const scoped = () => isTeacher() && !isAdmin();
const classChoices = () => state.batches.filter((x) => !scoped() || !x.is_course);
const viaAdmin = html`<div class="small muted">${'Classes you tick are sent to the admin for approval.'}</div>`;
const A = '/app';

/**
 * v2.1: sign-in details shown ONCE after creating a student or resetting a password: username + temporary password,
 * copy buttons and "Send on WhatsApp" (free wa.me link) to the student's or parent's number.
 */
export function loginDetails(u, pw, username, message, phones = []) {
  const intl = (n) => { let d = String(n || '').replace(/\D/g, ''); if (d.startsWith('0') && d.length === 11) d = '92' + d.slice(1); return d.length >= 10 ? d : ''; };
  const to = phones.map(intl).find(Boolean) || '';
  const text = message || `Username: ${username}\nTemporary password: ${pw}`;
  modal({ title: 'Sign-in details', submit: null, cancel: 'Done',
    body: html`<p style="margin:0">Give these to <b>${u}</b>. They are shown only once. At the first sign-in ${u} chooses their own password.</p>
      <div class="card stack" style="background:var(--primary-c)">
        <div class="spread"><span>Username</span><b class="mono" style="font-size:1.2rem">${username || '—'}</b>${username ? html`<button type="button" class="btn ghost sm" data-copy="${username}">📋 Copy</button>` : ''}</div>
        <div class="spread"><span>Temporary password</span><b class="mono" style="font-size:1.2rem">${pw}</b><button type="button" class="btn ghost sm" data-copy="${pw}">📋 Copy</button></div></div>
      <div class="row wrap"><button type="button" class="btn tonal" data-copy="${text}">📋 Copy message</button>
        <a class="btn wa-btn" href="https://wa.me/${to}?text=${encodeURIComponent(text)}" target="_blank" rel="noopener">🟢 Send on WhatsApp</a></div>
      <div class="small muted">${to ? `WhatsApp opens for +${to}. Press Send.` : 'No phone number saved: choose the chat in WhatsApp.'}</div>`,
    onOpen: (f) => f.querySelectorAll('[data-copy]').forEach((b) => b.addEventListener('click', async () => {
      try { await navigator.clipboard.writeText(b.dataset.copy); toast('Copied Successfully!'); } catch { toast('Could not copy', true); }
    })) });
}
const tempPassword = (name, pw, r = {}, phones = []) => loginDetails(name, pw, r.username, r.login_message, phones);

/** v2.1 profile fields in the add / edit student forms. */
const studentExtras = (u = {}) => { const p = u.profile || {}; return html`
  <div class="form-grid">${input('username', 'Username', u.username || '', { ph: u.username ? '' : 'Leave empty: made from the name' })}${input('class_level', 'Class', p.class_level || '')}</div>
  ${input('subjects', 'Subjects', p.subjects || '', { ph: 'e.g. Maths, Physics' })}
  ${input('skill_interests', 'Freelancing & skills courses', p.skill_interests || '', { ph: 'e.g. Graphic Design, Web Development' })}
  <div class="form-grid">${input('parent_name', 'Parent / guardian name', p.parent_name || '')}${input('guardian_whatsapp', 'Parent WhatsApp', p.guardian_whatsapp || '', { type: 'tel' })}</div>`; };

// ------------------------------------------------------------------ students
export async function students({ el, query }) {
  header({ title: 'Students', sub: 'Accounts, batches & passwords', batchPicker: true,
    actions: can(state.user?.is_admin && !state.user?.is_main_admin ? 'users.manage' : 'teacher.create_students') ? html`<button class="btn tonal sm" id="add">＋ Student</button>` : '' });
  const b = batch();
  const list = await get('/students', { q: query.q });
  const batchName = (id) => state.batches.find((x) => x.id === id)?.name;
  mount(el, html`<form class="row" style="margin-bottom:12px" id="search"><input class="input grow" name="q" value="${query.q || ''}" placeholder="Search name, roll no, phone"><button class="btn outline">Search</button></form>
    ${list.length ? html`<div class="card flush">${list.map((u) => html`<div class="li"><div class="bub ${u.is_active ? 'ocean' : 'rose'}">${u.name.slice(0, 1)}</div>
      <div class="grow"><div class="t">${u.name}${u.roll_no ? html` <span class="small muted">#${u.roll_no}</span>` : ''}${u.is_active ? '' : html` <span class="badge bad">Off</span>`}</div>
        <div class="s">${[u.username && "@" + u.username, u.phone || u.email, u.batch_ids.map(batchName).filter(Boolean).join(', ') || 'No batch'].filter(Boolean).join(' · ')}</div></div>
      <button class="btn ghost sm" data-edit="${u.id}">Edit</button><button class="btn ghost sm" data-reset="${u.id}" data-name="${u.name}">Password</button>
      ${isAdmin() && can('users.manage') ? html`<button class="btn ghost sm" data-delst="${u.id}" style="color:var(--error)">Delete</button>` : ''}
      <a class="btn ghost sm" href="${A}/progress/${u.id}?name=${encodeURIComponent(u.name)}" data-link>Progress</a>
      ${isAdmin() ? waBtn('report', u.id, 'Report') : ''}</div>`)}</div>`
    : empty('👥', 'No students yet', 'Add your home-tuition students; each gets a temporary password to sign in.')}`);
  $('#search', el).addEventListener('submit', (e) => { e.preventDefault(); nav('/students?q=' + encodeURIComponent(e.target.q.value)); });
  wireWhatsApp(el);
  $('#add')?.addEventListener('click', () => modal({ title: 'New student', body: html`${input('name', 'Full name', '', { required: true })}
      <div class="form-grid">${input('phone', 'Mobile number', '', { type: 'tel' })}${input('roll_no', 'Roll no.', '')}${input('email', 'Email (optional)', '', { type: 'email' })}${input('guardian_phone', 'Parent phone', '', { type: 'tel' })}</div>
      ${studentExtras()}
      <div class="field"><span>Batches</span><div class="chips">${classChoices().map((x) => html`<label class="chip"><input type="checkbox" name="batch" value="${x.id}" ${b && x.id === b.id ? 'checked' : ''}> ${x.name}</label>`)}</div></div>
      <div class="small muted">A username and a temporary password are created. The student chooses their own password at the first sign-in.</div>
      ${scoped() ? viaAdmin : ''}`,
    onSubmit: async (fd) => {
      const body = formJson(fd); delete body.batch; body.batch_ids = fd.getAll('batch').map(Number);
      const u = await post('/students', body); route(); tempPassword(u.name, u.temporary_password, u, [u.phone, fd.get('guardian_whatsapp'), fd.get('guardian_phone')]);
      if (scoped() && body.batch_ids.length) toast('Account created. The admin approves the student joining your class.');
    } }));
  onClick(el, '[data-edit]', (d) => {
    const u = list.find((x) => x.id === Number(d.edit));
    modal({ title: 'Edit student', body: html`${input('name', 'Full name', u.name, { required: true })}
      <div class="form-grid">${input('phone', 'Mobile number', u.phone, { type: 'tel' })}${input('roll_no', 'Roll no.', u.roll_no)}${input('email', 'Email', u.email, { type: 'email' })}${input('guardian_phone', 'Parent phone', u.guardian_phone, { type: 'tel' })}</div>
      ${studentExtras(u)}
      <div class="field"><span>Batches</span><div class="chips">${classChoices().map((x) => html`<label class="chip"><input type="checkbox" name="batch" value="${x.id}" ${u.batch_ids.includes(x.id) ? 'checked' : ''}> ${x.name}</label>`)}</div></div>
      ${scoped() ? viaAdmin : ''}
      <label class="check"><input type="checkbox" name="is_active" ${u.is_active ? 'checked' : ''}> Account active</label>`,
      onSubmit: async (fd) => {
        const body = formJson(fd, { drop: false }); delete body.batch; body.is_active = fd.get('is_active') === 'on';
        for (const k of ['phone', 'email', 'guardian_phone', 'roll_no', 'username', 'guardian_whatsapp']) if (!body[k]) delete body[k];
        await patch(`/students/${u.id}`, body);
        const want = new Set(fd.getAll('batch').map(Number));
        let asked = 0;
        for (const x of classChoices()) {
          if (want.has(x.id) && !u.batch_ids.includes(x.id)) { await post(`/batches/${x.id}/students`, { student_ids: [u.id] }); asked++; }
          if (!want.has(x.id) && u.batch_ids.includes(x.id)) { await del(`/batches/${x.id}/students/${u.id}`); asked++; }
        }
        toast(scoped() && asked ? 'Saved. Class changes were sent to the admin for approval.' : 'Saved'); route();
      } });
  });
  onClick(el, '[data-reset]', async (d) => {
    if (!(await confirmBox(`Reset ${d.name}'s password?`, 'They will be signed out on every phone and need the new temporary password.', 'Reset', false))) return;
    const r = await post(`/students/${d.reset}/reset-password`);
    const u = list.find((x) => x.id === Number(d.reset));
    tempPassword(d.name, r.temporary_password, r, [u?.phone, u?.profile?.guardian_whatsapp, u?.guardian_phone]);
  });
  // v2.1: delete a student for good (admin / co-admin with users.manage) after seeing what goes and typing the name
  onClick(el, '[data-delst]', async (d) => {
    const pv = await get(`/admin/students/${d.delst}/delete-preview`);
    const w = pv.will_delete;
    const lines = [['Fee invoices', w.invoices], ['Payments & receipts', w.payments], ['Test results', w.test_attempts], ['Attendance records', w.attendance],
      ['Homework submissions', w.homework], ['Class places', w.classes], ['Uploaded files', w.files]].filter(([, n]) => n > 0);
    modal({ title: `Delete ${pv.name} (${pv.student_code})?`, submit: 'Delete for good', danger: true,
      body: html`<div class="banner error">⚠️ <span>This deletes the account <b>and everything linked to it</b>. It cannot be undone.</span></div>
        ${lines.length ? html`<ul class="small" style="margin:4px 0">${lines.map(([k, n]) => html`<li>${n} ${k.toLowerCase()}</li>`)}</ul>` : html`<p class="small muted">No fees, results or attendance are linked.</p>`}
        <p class="small muted" style="margin:0">To keep the records, deactivate the account instead (Edit → Account active).</p>
        ${input('confirm_name', `Type "${pv.name}" to confirm`, '', { required: true })}`,
      onSubmit: async (fd) => {
        await del(`/admin/students/${pv.id}?confirm_name=${encodeURIComponent(fd.get('confirm_name'))}`);
        toast(`${pv.name} deleted`); route();
      } });
  });
}

// ------------------------------------------------------------------ batches
const batchFields = (b = {}) => html`${input('name', 'Batch name', b.name, { required: true, ph: 'Class 9 – Evening' })}
  <div class="form-grid">${input('grade', 'Class / grade', b.grade)}${input('time_slot', 'Time', b.time_slot, { ph: '5–6 PM' })}${input('days', 'Days', b.days, { ph: 'Mon–Fri' })}
  ${input('monthly_fee', 'Monthly fee (Rs)', b.monthly_fee, { type: 'number', min: 0 })}</div>${input('location_note', 'Location note', b.location_note)}`;

export async function batches({ el }) {
  header({ title: 'Batches', sub: 'Your tuition groups', actions: canCreateClass() ? html`<button class="btn tonal sm" id="add">＋ Batch</button>` : '' });
  const list = await get('/batches'); state.batches = list;
  mount(el, list.length ? html`<div class="grid">${list.map((b) => html`<a class="card" href="${A}/batches/${b.id}" data-link style="color:inherit;text-decoration:none">
      <div class="row"><div class="bub ${b.is_archived ? 'rose' : 'royal'}">👥</div><div class="grow"><div class="t">${b.name}</div>
      <div class="small muted">${[b.grade && 'Class ' + b.grade, b.days, b.time_slot].filter(Boolean).join(' · ')}</div></div></div>
      <div class="small" style="margin-top:8px">${b.student_count} student(s)${b.monthly_fee ? ' · Rs ' + b.monthly_fee + '/month' : ''}${b.is_archived ? ' · archived' : ''}</div></a>`)}</div>`
    : empty('🗂️', 'No batches yet', 'Create a batch for each class or time slot.'));
  $('#add')?.addEventListener('click', () => modal({ title: 'New batch', body: batchFields(),
    onSubmit: async (fd) => { const b = await post('/batches', formJson(fd, { numbers: ['monthly_fee'] })); await loadSession(true); toast('Batch created'); nav(`/batches/${b.id}`); } }));
}

export { batchDetail as batch };
/** v1.9: admin deletes a class for good after typing its name (archive keeps everything instead). */
function deleteClass(b) {
  modal({ title: `Delete ${b.name}?`, submit: 'Delete for good', danger: true,
    body: html`<p style="margin:0">This removes the class with all its lessons, tests, homework, fees and attendance. It cannot be undone.
      <b>Archive</b> it instead to hide it and keep the records.</p>${input('confirm_name', `Type "${b.name}" to confirm`, '', { required: true })}`,
    onSubmit: async (fd) => {
      await del(`/batches/${b.id}?confirm_name=${encodeURIComponent(fd.get('confirm_name'))}`);
      await loadSession(true); toast('Class deleted'); nav('/batches', true);
    } });
}
async function batchDetail({ el, params }) {
  const [b, members, all] = await Promise.all([get(`/batches/${params.id}`), get(`/batches/${params.id}/students`), get('/students')]);
  header({ title: b.name, sub: [b.grade && 'Class ' + b.grade, b.days, b.time_slot].filter(Boolean).join(' · '), back: '/batches',
    actions: html`<button class="btn tonal sm" id="edit">Edit</button>` });
  const inIds = new Set(members.map((m) => m.id));
  mount(el, html`<div class="row wrap" style="margin-bottom:12px">
      <a class="btn outline sm" href="${A}/attendance" data-link>📅 Attendance</a><a class="btn outline sm" href="${A}/fees" data-link>💳 Fees</a>
      <a class="btn outline sm" href="${A}/content" data-link>📚 Syllabus</a><a class="btn outline sm" href="${A}/insights" data-link>📊 Insights</a></div>
    <div class="sec">Students (${members.length}) <button class="btn tonal sm" id="addst">＋ Add students</button></div>
    ${scoped() ? html`<div class="small muted" style="margin:-4px 0 8px">Adding or removing a student needs the admin's approval. <a href="${A}/classes?tab=requests" data-link>My requests</a></div>` : ''}
    <div class="card flush">${members.map((m) => html`<div class="li"><div class="bub sm ocean">${m.name.slice(0, 1)}</div><div class="grow"><div class="t">${m.name}</div><div class="s">${[m.roll_no && '#' + m.roll_no, m.phone].filter(Boolean).join(' · ')}</div></div>
      <button class="btn ghost sm" data-rm="${m.id}" data-name="${m.name}" style="color:var(--error)">${scoped() ? 'Ask to remove' : 'Remove'}</button></div>`)}
      ${members.length ? '' : html`<div class="li s">No students in this batch yet.</div>`}</div>`);
  if (b.id !== state.batchId) { state.batchId = b.id; localStorage.setItem('lfa.batch', String(b.id)); }
  $('#edit').addEventListener('click', () => modal({ title: 'Edit batch', body: html`${batchFields(b)}<label class="check"><input type="checkbox" name="is_archived" ${b.is_archived ? 'checked' : ''}> Archived (finished) — hidden from students' lists; nothing is deleted</label>
      ${isAdmin() ? html`<div class="banner error" style="margin-top:8px">🗑 <span>Delete this class for good (lessons, tests, fees, attendance) — <a href="#" id="delClass">Delete class…</a></span></div>` : ''}`,
    onOpen: (f) => f.querySelector('#delClass')?.addEventListener('click', (e) => { e.preventDefault(); f.closest('.modal-back').remove(); deleteClass(b); }),
    onSubmit: async (fd) => { const body = formJson(fd, { numbers: ['monthly_fee'], drop: false }); body.is_archived = fd.get('is_archived') === 'on'; if (body.monthly_fee === 0 && !fd.get('monthly_fee')) body.monthly_fee = null;
      await patch(`/batches/${b.id}`, body); await loadSession(true); toast('Saved'); route(); } }));
  $('#addst').addEventListener('click', () => {
    if (scoped()) { pickStudents(b).catch((e) => toast(e.message, true)); return; }
    const others = all.filter((s) => !inIds.has(s.id) && s.is_active);
    modal({ title: 'Add students', body: others.length ? html`<div class="stack" style="gap:6px">${others.map((s) => html`<label class="check"><input type="checkbox" name="sid" value="${s.id}"> ${s.name}${s.roll_no ? ' #' + s.roll_no : ''}</label>`)}</div>`
      : html`<p class="muted">Every student is already in this batch. Create new students on the <a href="${A}/students" data-link>Students</a> page.</p>`,
      submit: others.length ? 'Add' : null, onSubmit: async (fd) => { const ids = fd.getAll('sid').map(Number); if (ids.length) await post(`/batches/${b.id}/students`, { student_ids: ids }); toast('Added'); route(); } });
  });
  onClick(el, '[data-rm]', async (d) => { if (scoped()) { askRemove(b, { id: Number(d.rm), name: d.name }); return; } if (await confirmBox(`Remove ${d.name} from ${b.name}?`, 'Their account and results stay; they just leave this batch.', 'Remove')) { await del(`/batches/${b.id}/students/${d.rm}`); route(); } });
}

// ------------------------------------------------------------------ attendance
const AT = { present: ['Present', 'ok'], late: ['Late', 'warn'], absent: ['Absent', 'bad'], excused: ['Excused', 'info'] };
export async function attendance({ el }) {
  if (!isTeacher()) {
    header({ title: 'My attendance' });
    const r = await get('/me/attendance');
    mount(el, html`<div class="stats"><div class="stat mint"><div class="v">${pct(r.attendance_percent)}</div><div class="l">Attendance</div></div>
        <div class="stat ocean"><div class="v">${r.sessions.length}</div><div class="l">Classes</div></div></div>
      <div class="sec">Classes</div><div class="card flush">${r.sessions.map((s) => html`<div class="li"><div class="grow"><div class="t">${fmtDate(s.session_date)}</div><div class="s">${s.topic || ''}</div></div>
        ${s.status ? html`<span class="badge ${AT[s.status][1]}">${AT[s.status][0]}</span>` : html`<span class="badge">Not marked</span>`}</div>`)}
        ${r.sessions.length ? '' : html`<div class="li s">No classes recorded yet.</div>`}</div>`);
    return;
  }
  const b = batch();
  header({ title: 'Attendance', sub: 'Class sessions', batchPicker: true, actions: b ? html`<button class="btn tonal sm" id="add">＋ Class</button>` : '' });
  if (!b) { mount(el, needBatch()); return; }
  const list = await get(`/batches/${b.id}/sessions`);
  mount(el, list.length ? html`<div class="card flush">${list.map((s) => html`<a class="li" href="${A}/attendance/${s.id}?title=${encodeURIComponent(fmtDate(s.session_date) + (s.topic ? ' · ' + s.topic : ''))}" data-link>
      <div class="bub royal">📅</div><div class="grow"><div class="t">${fmtDate(s.session_date)}${s.start_time ? ' · ' + s.start_time.slice(0, 5) : ''}</div><div class="s">${[s.subject_name, s.topic].filter(Boolean).join(' · ') || 'Class'}</div></div>
      <span class="badge ${s.marked_count ? 'ok' : ''}">${s.marked_count ? `${s.present_count}/${s.marked_count} present` : 'Not marked'}</span></a>`)}</div>`
    : empty('📅', 'No classes yet', 'Add a class to take attendance.'));
  $('#add')?.addEventListener('click', () => modal({ title: 'New class', body: html`<div class="form-grid">${input('session_date', 'Date', new Date().toISOString().slice(0, 10), { type: 'date', required: true })}
      ${input('start_time', 'Start', '', { type: 'time' })}${input('end_time', 'End', '', { type: 'time' })}</div>${input('topic', 'Topic (optional)')}${input('notes', 'Notes', '', { textarea: true, rows: 2 })}`,
    onSubmit: async (fd) => { const s = await post(`/batches/${b.id}/sessions`, formJson(fd)); toast('Class added'); nav(`/attendance/${s.id}?title=${encodeURIComponent(fmtDate(s.session_date))}`); } }));
}

export async function attendanceSheet({ el, params, query }) {
  const rows = await get(`/sessions/${params.id}/attendance`);
  header({ title: 'Take attendance', sub: query.title || '', back: '/attendance', actions: html`<button class="btn tonal sm" id="delete">Delete class</button>` });
  const val = new Map(rows.map((r) => [Number(r.student_id), r.status || '']));
  const draw = () => mount(el, html`<div class="row wrap" style="margin-bottom:12px"><button class="btn outline sm" id="allp">Everyone present</button><span class="small muted grow">${[...val.values()].filter((v) => v === 'present' || v === 'late').length} of ${rows.length} present</span></div>
    <div class="card flush">${rows.map((r) => html`<div class="li"><div class="grow"><div class="t">${r.name}</div>${r.roll_no ? html`<div class="s">#${r.roll_no}</div>` : ''}</div>
      <div class="chips">${Object.entries(AT).map(([k, [l]]) => html`<button class="chip ${val.get(Number(r.student_id)) === k ? 'on' : ''}" data-s="${r.student_id}" data-v="${k}">${l}</button>`)}</div></div>`)}
      ${rows.length ? '' : html`<div class="li s">No students in this batch.</div>`}</div>
    <div style="margin-top:14px;text-align:right"><button class="btn" id="save">Save attendance</button></div>`);
  const wire = () => {
    $$('[data-s]', el).forEach((c) => c.addEventListener('click', () => { val.set(Number(c.dataset.s), c.dataset.v); draw(); wire(); }));
    $('#allp', el).addEventListener('click', () => { rows.forEach((r) => { if (!val.get(Number(r.student_id))) val.set(Number(r.student_id), 'present'); }); draw(); wire(); });
    $('#save', el).addEventListener('click', async () => {
      await put(`/sessions/${params.id}/attendance`, { records: [...val.entries()].filter(([, v]) => v).map(([student_id, status]) => ({ student_id, status })) });
      toast('Attendance saved'); nav('/attendance');
    });
  };
  draw(); wire();
  $('#delete').addEventListener('click', async () => { if (await confirmBox('Delete this class?', 'Its attendance is deleted too.')) { await del(`/sessions/${params.id}`); nav('/attendance'); } });
}

// ------------------------------------------------------------------ fees
const FEE = { paid: ['Paid', 'ok'], due: ['Due', 'bad'], waived: ['Waived', 'info'] };
export async function fees({ el, query }) {
  if (!isTeacher()) return studentFees({ el }); // v1.6 stage 3: invoices, payment form and history
  if (!isTeacher()) {
    header({ title: 'Fees & Payments' });
    const [list, site] = await Promise.all([get('/fees'), get('/site/config').catch(() => ({}))]);
    const due = list.filter((f) => f.status === 'due');
    mount(el, html`${due.length ? html`<div class="banner error" style="margin-bottom:12px">💳 <span>${due.length} unpaid month${due.length > 1 ? 's' : ''} ·
        Rs ${due.reduce((s, f) => s + (f.amount || 0), 0).toLocaleString('en-PK')} pending</span></div>` : ''}
      <div class="sec">How to pay</div><div class="card">${payAccounts(site.payment_accounts || [], site.payment_instructions, false)}</div>
      <div class="sec">Payment history</div>
      ${list.length ? html`<div class="card flush">${list.map((f) => html`<div class="li"><div class="bub ${f.status === 'paid' ? 'mint' : 'rose'}">💳</div>
      <div class="grow"><div class="t">${monthName(f.period)}</div><div class="s">${f.batch_name}${f.paid_at ? ' · paid ' + fmtDate(f.paid_at) : f.due_date ? ' · due ' + fmtDate(f.due_date) : ''}</div></div>
      <b>Rs ${f.amount ?? '—'}</b> <span class="badge ${FEE[f.status]?.[1]}">${FEE[f.status]?.[0] || f.status}</span></div>`)}</div>` : empty('💳', 'No fee records yet')}`);
    wireCopy(el);
    return;
  }
  const b = batch();
  const period = /^\d{4}-\d{2}$/.test(query.period || '') ? query.period : new Date().toISOString().slice(0, 7);
  header({ title: 'Fee records', sub: monthName(period) + (isAdmin() && can('fees.manage') ? '' : ' · view only'), batchPicker: true,
    actions: isAdmin() && can('fees.manage') ? html`<button class="btn tonal sm" id="gen">🧾 Generate invoices</button><a class="btn ghost sm" href="${A}/admin?tab=payments" data-link>💳 Payments</a>` : '' });
  if (!b) { mount(el, needBatch()); return; }
  const rows = await get('/fees', { batch_id: b.id, period });
  const paid = rows.filter((r) => r.status === 'paid');
  mount(el, html`${isAdmin() && can('fees.manage') ? '' : html`<div class="banner info" style="margin-bottom:12px">👁 <span>You can see your students' fees. Only the academy admin can change them.</span></div>`}
    <div class="row wrap" style="margin-bottom:12px"><input class="input" type="month" id="period" value="${period}" style="width:auto"></div>
    <div class="stats"><div class="stat mint"><div class="v">${paid.length}/${rows.length}</div><div class="l">Paid</div></div>
      <div class="stat ocean"><div class="v">Rs ${paid.reduce((s, r) => s + (r.amount || 0), 0)}</div><div class="l">Collected</div></div></div>
    <div class="card flush" style="margin-top:12px">${rows.map((r) => html`<div class="li"><div class="grow"><div class="t">${r.name}${r.roll_no ? html` <span class="small muted">· Roll ${r.roll_no}</span>` : ''}</div>
      <div class="s">Rs ${r.amount ?? r.expected_amount ?? '—'}${r.monthly_fee ? ' · monthly fee Rs ' + r.monthly_fee : ''}${r.paid_amount > 0 && r.status === 'due' ? ' · paid Rs ' + r.paid_amount : ''}${r.last_payment_at ? ' · last payment ' + fmtDate(r.last_payment_at) : r.paid_at ? ' · paid ' + fmtDate(r.paid_at) : ''}${r.invoice_no ? ' · ' + r.invoice_no : ''}</div></div>
      ${r.status ? html`<span class="badge ${FEE[r.status][1]}">${FEE[r.status][0]}</span>` : html`<span class="badge">No record</span>`}
      ${isAdmin() && can('fees.manage') && r.id && r.invoice_no ? html`<a class="btn ghost sm" href="${A}/invoice/${r.id}" data-link>Invoice</a>${waBtn('invoice', r.id)}` : ''}
      ${isAdmin() && can('fees.manage') ? html`<button class="btn ghost sm" data-fee="${r.student_id}">Update</button>` : ''}</div>`)}${rows.length ? '' : html`<div class="li s">No students in this batch.</div>`}</div>`);
  wireWhatsApp(el);
  $('#period', el).addEventListener('change', (e) => nav('/fees?period=' + e.target.value));
  $('#gen')?.addEventListener('click', () => modal({ title: `Generate invoices · ${monthName(period)}`, submit: 'Generate',
    body: html`<p class="muted" style="margin:0">One invoice for every active student of ${b.name}${b.monthly_fee ? ` at Rs ${b.monthly_fee}` : ''}. Students who already have this month's invoice are skipped.</p>
      ${input('amount', 'Amount (Rs)', b.monthly_fee ?? '', { type: 'number', min: 1, hint: "Empty = the class's monthly fee" })}${input('due_date', 'Due date (optional)', '', { type: 'date' })}`,
    onSubmit: async (fd) => {
      const r = await post('/admin/invoices/generate', { batch_id: b.id, period, amount: fd.get('amount') ? Number(fd.get('amount')) : null, due_date: fd.get('due_date') || null });
      toast(`${r.created} invoice(s) created${r.skipped ? `, ${r.skipped} already had one` : ''}`); route();
    } }));
  onClick(el, '[data-fee]', (d) => {
    const r = rows.find((x) => String(x.student_id) === d.fee);
    modal({ title: `${r.name} · ${monthName(period)}`, body: html`<div class="form-grid">${input('amount', 'Amount (Rs)', r.amount ?? r.expected_amount ?? '', { type: 'number', min: 0, required: true })}
        ${input('status', 'Status', r.status || 'paid', { options: [['paid', 'Paid'], ['due', 'Due'], ['waived', 'Waived']] })}${input('due_date', 'Due date', r.due_date, { type: 'date' })}</div>${input('note', 'Note', r.note)}`,
      onSubmit: async (fd) => { await put('/fees', { ...formJson(fd, { numbers: ['amount'] }), batch_id: b.id, student_id: r.student_id, period }); toast('Saved'); route(); } });
  });
}
const monthName = (p) => { const [y, m] = String(p).split('-'); return new Date(Number(y), Number(m) - 1, 1).toLocaleDateString('en-PK', { month: 'long', year: 'numeric' }); };
