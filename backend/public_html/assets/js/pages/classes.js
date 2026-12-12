// v1.4 open sign-up: students see every class (tuition batch) and ask to join; the admin approves and picks each
// subject's teacher for the student. v1.5: a payment screenshot is required for a class with a fee; teachers see every
// class too and ask the admin to teach a subject.
import { html, mount, $, get, post, del, modal, toast, confirmBox, ago } from '../core.js?v=15';
import { header, state, isTeacher, isAdmin, empty, route, nav, loadSession } from '../app.js?v=15';
import { input, urlTabs } from './_ui.js?v=15';
import { rs } from './courses.js?v=15';
import { paymentFields, wirePayment, paymentBody, checkChips } from './payment.js?v=15';
import { askToTeach, requestsTab } from './requests.js?v=15';

const A = '/app';
const scoped = () => isTeacher() && !isAdmin();
const STATUS = { pending: ['Request sent', 'warn'], active: ['Joined', 'ok'], rejected: ['Not approved', 'bad'], expired: ['Ended', ''], cancelled: ['', ''] };
const GRAD = ['ocean', 'grape', 'mint', 'sunset', 'royal', 'rose'];
const fee = (c) => c.monthly_fee ? `${rs(c.monthly_fee)} / month` : 'Fee on request';
const when = (c) => [c.days, c.time_slot].filter(Boolean).join(' · ');

function badge(c) {
  if (scoped()) return c.i_teach ? html`<span class="badge ok">You teach</span>` : '';
  if (isTeacher()) return c.is_archived ? html`<span class="badge">Archived</span>` : c.pending_count ? html`<span class="badge warn">${c.pending_count} waiting</span>` : '';
  const s = STATUS[c.my_status];
  return s && s[0] ? html`<span class="badge ${s[1]}">${s[0]}</span>` : '';
}

const subjectChips = (c, withTeacher = true) => c.subjects.length ? html`<div class="chips" style="margin-top:8px">${c.subjects.map((s) =>
  html`<span class="chip">📘 ${s.name}${withTeacher && s.teacher_name ? html` <span class="muted">· ${s.teacher_name}</span>` : ''}</span>`)}</div>` : '';

const classCard = (c) => html`<a class="card course-card" href="${A}/classes/${c.id}" data-link>
  <div class="course-top ${GRAD[c.id % GRAD.length]}"><span class="course-ic">🏫</span><span class="course-price">${c.grade ? 'Class ' + c.grade : 'Class'}</span></div>
  <div class="course-body"><div class="spread" style="align-items:flex-start;gap:8px"><div class="t">${c.name}</div>${badge(c)}</div>
    <div class="small muted">${[when(c), fee(c)].filter(Boolean).join(' · ')}</div>
    ${subjectChips(c)}
    ${isTeacher() && c.student_count != null ? html`<div class="small muted" style="margin-top:6px">👥 ${c.student_count} student${c.student_count === 1 ? '' : 's'}</div>` : ''}
  </div></a>`;

/** /app/classes — every class for students (request to join); a teacher's own classes; all for admins. */
export async function classes({ el, query }) {
  header({ title: isTeacher() ? 'Classes' : 'Join a class', sub: isTeacher() ? (isAdmin() ? 'Every tuition class and its join requests' : 'Every class — ask the admin to teach a subject') : 'Choose your class — the academy approves your request' });
  if (scoped()) {
    const tab = ['all', 'mine', 'requests'].includes(query.tab) ? query.tab : 'mine';
    mount(el, html`${urlTabs([['mine', 'I teach'], ['all', 'All classes'], ['requests', 'My requests']], tab)}<div id="ctab"></div>`);
    const box = $('#ctab', el);
    if (tab === 'requests') return requestsTab(box, query, { tab: 'requests' });
    const list = await get('/classes');
    const shown = tab === 'mine' ? list.filter((c) => c.i_teach) : list;
    mount(box, html`${tab === 'all' ? html`<div class="banner info" style="margin-bottom:12px">🧑‍🏫 <span>Open a class and press <b>Ask to teach</b> on a subject. The admin approves your request.</span></div>` : ''}
      ${shown.length ? html`<div class="course-grid">${shown.map(classCard)}</div>`
        : empty('🏫', tab === 'mine' ? 'You do not teach a class yet' : 'No classes yet', tab === 'mine' ? 'Open All classes and ask to teach a subject.' : 'New classes will appear here.')}`);
    return;
  }
  const list = await get('/classes');
  const tab = !isTeacher() && query.tab === 'mine' ? 'mine' : 'all';
  const shown = tab === 'mine' ? list.filter((c) => ['active', 'pending', 'rejected'].includes(c.my_status)) : list;
  mount(el, html`${!isTeacher() ? html`${urlTabs([['all', 'All classes'], ['mine', 'My requests']], tab)}
      <div class="banner info" style="margin-bottom:12px">👋 <span>Pick a class and press <b>Request to join</b>. Pay the fee and add a screenshot of the payment. The academy approves your request and assigns your subject teachers.</span></div>` : ''}
    ${shown.length ? html`<div class="course-grid">${shown.map(classCard)}</div>`
      : empty('🏫', tab === 'mine' ? 'No requests yet' : 'No classes yet', tab === 'mine' ? 'Open a class from All classes and press Request to join.'
        : isAdmin() ? 'Create a batch for each class and add its subjects with their teachers.' : isTeacher() ? 'The admin has not given you a class yet.' : 'New classes will appear here.',
        isAdmin() ? html`<a class="btn" href="${A}/batches" data-link>Create a class</a>` : '')}`);
}

/** /app/classes/:id */
export async function klass({ el, params }) {
  header({ title: 'Class', back: '/classes' });
  const c = await get(`/classes/${params.id}`);
  header({ title: c.name, sub: [c.grade && 'Class ' + c.grade, when(c)].filter(Boolean).join(' · '), back: '/classes',
    actions: isTeacher() && (c.i_teach || isAdmin()) ? html`<a class="btn tonal sm" href="${A}/batches/${c.id}" data-link>${isAdmin() ? 'Manage' : 'Students'}</a>` : '' });
  const r = c.my_request, st = c.my_status;
  mount(el, html`<div class="course-hero card">
      <div class="course-top ${GRAD[c.id % GRAD.length]} big"><span class="course-ic">🏫</span><div><div class="course-price">${fee(c)}</div><div class="small" style="opacity:.9">${when(c) || 'Timing will be announced'}</div></div></div>
      <div class="course-body">
        <div class="chips">${badge(c)}${isTeacher() && c.student_count != null ? html`<span class="chip">👥 ${c.student_count} students</span>` : ''}</div>
        ${c.location_note ? html`<p style="margin:10px 0 0">📍 ${c.location_note}</p>` : ''}
        <div class="row wrap" style="justify-content:flex-end;margin-top:14px">${cta(c)}</div>
      </div></div>
    ${!isTeacher() && st === 'pending' ? html`<div class="banner info" style="margin-top:12px">⏳ <span>Your request was sent ${r ? ago(r.requested_at) : ''}${r?.proof_file_id ? ' with your payment screenshot' : ''}${r?.txn_ref ? ` (ref ${r.txn_ref})` : ''}. The class opens as soon as the academy approves it.</span></div>` : ''}
    ${!isTeacher() && st === 'rejected' ? html`<div class="banner error" style="margin-top:12px">⚠️ <span>Your request was not approved${r?.admin_note ? ': ' + r.admin_note : '.'} You can send it again.</span></div>` : ''}
    ${!isTeacher() && st === 'active' ? html`<div class="banner ok" style="margin-top:12px">✅ <span>You are in this class. Your teachers are shown below.</span></div>` : ''}
    <div class="sec">Subjects & teachers</div>
    <div class="card flush">${c.subjects.length ? c.subjects.map((s, i) => html`<div class="li"><span class="bub sm ${GRAD[i % GRAD.length]}">${s.name.slice(0, 1)}</span>
        <span class="grow"><span class="t">${s.name}</span><br><span class="small muted">${s.teacher_name ? '🧑‍🏫 ' + s.teacher_name : 'Teacher to be assigned'}</span></span>
        ${scoped() ? s.i_teach ? html`<span class="badge ok">You teach</span>` : s.my_teach_request === 'pending' ? html`<span class="badge warn">Requested</span>`
          : html`<button class="btn tonal sm" data-teach="${s.id}">Ask to teach</button>` : ''}</div>`)
      : html`<div class="li s">Subjects will be added soon.</div>`}</div>
    ${!isTeacher() && st !== 'active' ? html`<p class="small muted" style="margin-top:10px">Teachers shown are the usual teachers for each subject. The academy confirms your teachers when it approves your request.</p>` : ''}
    ${isAdmin() ? html`<div class="sec">Join requests</div><div id="req"></div>` : ''}`);
  $('#join', el)?.addEventListener('click', () => joinForm(c));
  el.querySelectorAll('[data-teach]').forEach((b) => b.addEventListener('click', () => askToTeach(c.subjects.find((s) => String(s.id) === b.dataset.teach), c)));
  $('#open', el)?.addEventListener('click', async () => { state.batchId = c.id; localStorage.setItem('lfa.batch', String(c.id)); await loadSession(true); nav('/home'); });
  $('#cancel', el)?.addEventListener('click', async () => {
    if (!(await confirmBox('Cancel your request?', 'You can ask to join again any time.', 'Cancel request'))) return;
    await del(`/classes/${c.id}/join`); toast('Request cancelled'); route();
  });
  if (isAdmin()) {
    const { enrolList } = await import('./courses.js?v=15');
    enrolList($('#req', el), { course_id: c.id }, true);
  }
}

function cta(c) {
  if (isTeacher()) return '';
  if (c.has_access) return html`<button class="btn" id="open">▶ Open my class</button>`;
  if (c.is_archived) return html`<span class="small muted">This class is closed for new students.</span>`;
  if (c.my_status === 'pending') return html`<button class="btn ghost sm" id="cancel">Cancel request</button><button class="btn tonal sm" id="join">Add / update payment</button>`;
  return html`<button class="btn" id="join">✋ Request to join</button>`;
}

function joinForm(c) {
  const r = c.my_status === 'pending' ? c.my_request : null;
  const paid = Number(c.monthly_fee) > 0;
  modal({ title: `Join ${c.name}`, submit: 'Send request',
    body: html`<div class="card tonal-card"><div class="spread"><span class="t">Monthly fee</span><span class="t">${paid ? rs(c.monthly_fee) : 'No fee set'}</span></div><div class="small muted">${when(c)}</div></div>
      ${paid ? html`<div><div class="t" style="margin-bottom:4px">1. Pay the fee</div>
          ${c.payment_instructions ? html`<div class="pay-box">${c.payment_instructions}</div>` : html`<div class="small muted">Ask the academy for payment details on WhatsApp 0300-4097608.</div>`}</div>
        <div class="t">2. Add your payment screenshot</div>
        ${paymentFields(Number(c.monthly_fee), r)}` : ''}
      ${input('note', 'Message (optional)', r?.note || '', { textarea: true, rows: 2 })}
      <div class="small muted">The admin checks your payment, approves your request and assigns your subject teachers. You will see the class on your home page.</div>`,
    onOpen: (f) => { if (paid) wirePayment(f, Number(c.monthly_fee)); },
    onSubmit: async (fd) => {
      const body = paid ? paymentBody(fd) : { note: fd.get('note') || null };
      await post(`/classes/${c.id}/join`, body);
      toast('Request sent — the academy will approve it soon'); route();
    } });
}

/** Admin: approve a class join request and choose each subject's teacher for this student. */
export async function approveClass(e, done) {
  const c = await get(`/classes/${e.course_id}`);
  const opts = c.teacher_options || [];
  modal({ title: `Approve ${e.student_name}`, submit: 'Approve & assign', wide: true,
    body: html`<p class="muted" style="margin:0">${e.student_name} joins <b>${c.name}</b>.${e.amount != null ? ` Check that ${rs(e.amount)}${e.txn_ref ? ` (ref ${e.txn_ref})` : ''} reached your account.` : ' No payment was sent with this request.'}</p>
      ${checkChips(e)}
      <div class="t">Teacher for each subject</div>
      ${c.subjects.length ? c.subjects.map((s) => html`<label class="field"><span>${s.name}</span><select class="input" name="t_${s.id}">
          <option value="">— No teacher yet —</option>${opts.map((o) => html`<option value="${o.id}" ${o.id === s.teacher_id ? 'selected' : ''}>${o.name}${o.is_admin ? ' (admin)' : ''}${o.id === s.teacher_id ? ' · usual teacher' : ''}</option>`)}</select></label>`)
        : html`<div class="small muted">This class has no subjects yet. Add them on the class page; the student gets each subject's usual teacher.</div>`}
      ${input('admin_note', 'Note (optional)', '', { ph: 'e.g. Fee received for this month' })}
      <div class="small muted">Only the chosen teachers see this student. You can change them later on the student's page.</div>`,
    onSubmit: async (fd) => {
      const teachers = c.subjects.map((s) => ({ subject_id: s.id, teacher_id: fd.get('t_' + s.id) ? Number(fd.get('t_' + s.id)) : null }));
      await post(`/admin/enrollments/${e.id}/approve`, { teachers, admin_note: fd.get('admin_note') || null });
      toast(`${e.student_name} added to ${c.name}`); done();
    } });
}
