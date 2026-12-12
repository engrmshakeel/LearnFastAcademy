// v1.4 paid courses: catalog, course page with enrolment (manual payment approval), admin course editor.
// v1.6: "Paid Courses" name, course types and freelancing / professional categories from the admin's lists,
// Freelancing & Professional Skills page, JazzCash / Bank Al Habib accounts with copy buttons.
import { html, mount, $, get, post, patch, del, modal, toast, confirmBox, fmtDate, ago, fileUrl } from '../core.js?v=18';
import { header, state, isTeacher, isAdmin, empty, route, nav, loadSession, can } from '../app.js?v=18';
import { input, onClick, toggle, urlTabs } from './_ui.js?v=18';
import { approveClass } from './classes.js?v=18';
import { payAccounts, wireCopy, paymentFields, wirePayment, paymentBody, checkChips } from './payment.js?v=18';

const A = '/app';
export const rs = (n) => !n ? 'Free' : 'Rs ' + Number(n).toLocaleString('en-PK', { maximumFractionDigits: 0 });
const accessText = (c) => c.access_days ? `${c.access_days} days access` : 'Lifetime access';
const METHODS = [['jazzcash', 'JazzCash'], ['easypaisa', 'Easypaisa'], ['bank', 'Bank Al Habib'], ['cash', 'Cash (paid in person)'], ['other', 'Other'],
  ['free_request', 'Asks for free access'], ['teacher', 'Added by a teacher'], ['admin', 'Enrolled by admin'], ['free', 'Free course']];
// v1.5: a teacher who does not teach a course sees it like a student: asks for access (paid, or free) and only views it.
const viewer = (c) => !isAdmin() && !c.can_edit;
const ESTATUS = { pending: ['Waiting for approval', 'warn'], active: ['Enrolled', 'ok'], rejected: ['Not approved', 'bad'], expired: ['Access ended', ''], cancelled: ['Cancelled', ''] };
const wa = (n) => 'https://wa.me/' + String(n || '').replace(/\D/g, '').replace(/^0/, '92');
const pl = (n, one, many = one + 's') => `${n} ${n === 1 ? one : many}`;
const RANK = { pending: 0, active: 1 };
const GRAD = ['royal', 'ocean', 'grape', 'sunset', 'mint', 'rose'];
let listsCache = null;
const lists = () => (listsCache ??= get('/lookups').catch(() => ({})));

function myBadge(c) {
  if (isTeacher() && !isAdmin() && c.can_edit) return html`<span class="badge ok">You teach</span>`;
  if (isAdmin()) return !c.is_published ? html`<span class="badge">Draft</span>` : c.is_archived ? html`<span class="badge">Archived</span>` : html`<span class="badge ok">Published</span>`;
  const s = c.my_status === 'cancelled' ? null : ESTATUS[c.my_status];
  return s ? html`<span class="badge ${s[1]}">${s[0]}</span>` : '';
}

const courseCard = (c) => html`<a class="card course-card" href="${A}/courses/${c.id}" data-link>
  <div class="course-top ${GRAD[c.id % GRAD.length]}"><span class="course-ic">🎓</span><span class="course-price">${rs(c.price)}</span></div>
  <div class="course-body"><div class="spread" style="align-items:flex-start;gap:8px"><div class="t">${c.name}</div>${myBadge(c)}</div>
    <div class="small muted">${[c.grade && 'Class ' + c.grade, c.teacher_name, c.duration_text, accessText(c)].filter(Boolean).join(' · ')}</div>
    ${c.category_name || c.course_type_name ? html`<div class="chips" style="margin-top:6px">${c.category_name ? html`<span class="chip">💼 ${c.category_name}</span>` : ''}${c.course_type_name ? html`<span class="chip">🏷️ ${c.course_type_name}</span>` : ''}</div>` : ''}
    <div class="chips" style="margin-top:8px"><span class="chip">🎬 ${pl(c.video_count, 'video')}</span><span class="chip">📄 ${pl(c.material_count, 'book or note', 'books & notes')}</span>${c.test_count ? html`<span class="chip">📝 ${pl(c.test_count, 'test')}</span>` : ''}</div>
    ${c.student_count != null ? html`<div class="small muted" style="margin-top:6px">👥 ${pl(c.student_count, 'student')} enrolled${c.pending_count ? html` · <b style="color:var(--warn,#b45309)">${c.pending_count} waiting</b>` : ''}</div>`
      : c.my_status === 'active' && c.my_expires_at ? html`<div class="small muted" style="margin-top:6px">Access until ${fmtDate(c.my_expires_at)}</div>` : ''}
  </div></a>`;

/** /app/courses — catalog for students; every course (with drafts) for teachers and admins. */
export async function courses({ el, query }) {
  header({ title: 'Paid Courses', sub: isTeacher() ? 'Videos, books and tests for enrolled students' : 'Enrol and learn at your own pace',
    actions: isAdmin() && can('courses.manage') ? html`<button class="btn sm" id="new">＋ New course</button>` : '' });
  $('#new')?.addEventListener('click', () => editor());
  let list;
  try { list = await get('/courses'); } catch (e) { mount(el, empty('🔒', e.message)); return; }
  const tab = !isAdmin() && query.tab === 'mine' ? 'mine' : 'all';
  const type = Number(query.type) || null;
  let shown = tab === 'mine' ? list.filter((c) => ['active', 'pending', 'expired'].includes(c.my_status)) : list;
  if (type) shown = shown.filter((c) => c.course_type_id === type);
  const types = [...new Map(list.filter((c) => c.course_type_id).map((c) => [c.course_type_id, c.course_type_name])).entries()];
  const off = isTeacher() && state.user?.settings?.courses_enabled === false;
  mount(el, html`${off ? html`<div class="banner error" style="margin-bottom:12px">⚠️ <span>Courses are turned off for students in the access rules. Students cannot see the catalog.</span></div>` : ''}
    ${!isAdmin() ? urlTabs([['all', 'All courses'], ['mine', 'My courses']], tab) : ''}
    ${types.length > 1 ? html`<div class="chips" style="margin-bottom:12px"><a class="chip ${type ? '' : 'on'}" href="${A}/courses${tab === 'mine' ? '?tab=mine' : ''}" data-link>All types</a>
      ${types.map(([id, n]) => html`<a class="chip ${type === id ? 'on' : ''}" href="${A}/courses?${tab === 'mine' ? 'tab=mine&' : ''}type=${id}" data-link>${n}</a>`)}</div>` : ''}
    ${isTeacher() && !isAdmin() && tab === 'all' ? html`<div class="banner info" style="margin-bottom:12px">🎓 <span>You can open a course after the admin approves: pay the fee with a screenshot, or ask for free access.</span></div>` : ''}
    ${shown.length ? html`<div class="course-grid">${shown.map(courseCard)}</div>`
      : empty('🎓', tab === 'mine' ? 'You have not enrolled yet' : 'No courses yet',
        isAdmin() ? 'Create a course, add its videos and notes, then publish it. Students pay and you approve their enrolment.'
        : isTeacher() && tab === 'all' ? 'The admin creates paid courses. They appear here when published.'
        : tab === 'mine' ? 'Open a course from All courses and press Enrol.' : 'New courses will appear here.')}
    ${isAdmin() ? howTo() : ''}`);
}

/** v1.6 /app/freelancing — Freelancing & Professional Skills: paid courses that have a professional category. */
export async function freelancing({ el, query }) {
  header({ title: 'Freelancing & Professional Skills', sub: 'Earn online with practical, job-ready skills',
    actions: isAdmin() && can('courses.manage') ? html`<button class="btn sm" id="new">＋ New course</button>` : '' });
  $('#new')?.addEventListener('click', () => editor(null, true));
  let list, l;
  try { [list, l] = await Promise.all([get('/courses'), lists()]); } catch (e) { mount(el, empty('🔒', e.message)); return; }
  const pro = list.filter((c) => c.category_id);
  const cats = (l.freelance_category || []).filter((x) => pro.some((c) => c.category_id === x.id));
  const cat = Number(query.cat) || null;
  const shown = cat ? pro.filter((c) => c.category_id === cat) : pro;
  mount(el, html`<div class="card pro-hero"><div class="row" style="align-items:flex-start"><div class="bub grape">💼</div>
      <div class="grow"><div class="t">Skills that pay</div><div class="small muted">Freelancing, design, web and app development, video editing, AI tools, digital marketing and more —
        taught by the academy's professional teachers. Enrol like any paid course; the admin unlocks it after your payment is verified.</div></div></div></div>
    ${cats.length ? html`<div class="chips" style="margin:12px 0"><a class="chip ${cat ? '' : 'on'}" href="${A}/freelancing" data-link>All skills</a>
      ${cats.map((x) => html`<a class="chip ${cat === x.id ? 'on' : ''}" href="${A}/freelancing?cat=${x.id}" data-link>${x.name}</a>`)}</div>` : ''}
    ${shown.length ? html`<div class="course-grid">${shown.map(courseCard)}</div>`
      : empty('💼', 'Courses coming soon', isAdmin() ? 'Create a paid course and choose a Freelancing / professional category. It appears here.'
        : 'New freelancing and professional courses will appear here.')}
    ${!cat && (l.freelance_category || []).length ? html`<div class="sec">Skill areas</div><div class="chips">${l.freelance_category.map((x) => html`<span class="chip">${x.name}</span>`)}</div>` : ''}`);
}

const howTo = () => html`<details class="card" style="margin-top:14px"><summary class="t" style="cursor:pointer">How paid courses work</summary>
  <ol class="small" style="line-height:1.7;margin:10px 0 0;padding-left:20px">
    <li>Create a course with its price and how long students keep access (or lifetime).</li>
    <li>Open it and press <b>Add lessons</b>: add subjects, chapters, videos, books, notes and tests exactly like a batch.</li>
    <li>Check your JazzCash and Bank Al Habib details in <b>Admin → Access rules → Payment accounts</b>, then <b>Publish</b> the course.</li>
    <li>Students press <b>Enrol</b>, pay and enter the transaction ID. Check your account, then approve in <b>Admin → Enrolments</b>.</li>
    <li>The lessons unlock at once and lock again when access ends. Students can renew from the course page.</li>
  </ol></details>`;

/** /app/courses/:id */
export async function course({ el, params }) {
  header({ title: 'Course', back: '/courses' });
  const c = await get(`/courses/${params.id}`);
  header({ title: c.name, sub: [c.category_name || c.course_type_name, c.grade && 'Class ' + c.grade, c.teacher_name, c.duration_text].filter(Boolean).join(' · '),
    back: c.category_id ? '/freelancing' : '/courses',
    actions: isAdmin() && can('courses.manage') ? html`<button class="btn tonal sm" id="edit">Edit</button>` : '' });
  const lessons = c.outline.reduce((n, s) => n + s.chapters.length, 0);
  const st = c.my_status;
  const req = c.my_request;
  mount(el, html`<div class="course-hero card">
      <div class="course-top ${GRAD[c.id % GRAD.length]} big"><span class="course-ic">🎓</span><div><div class="course-price">${rs(c.price)}</div><div class="small" style="opacity:.9">${accessText(c)}</div></div></div>
      <div class="course-body">
        <div class="chips"><span class="chip">📚 ${pl(lessons, 'lesson')}</span><span class="chip">🎬 ${pl(c.video_count, 'video')}</span><span class="chip">📄 ${pl(c.material_count, 'book or note', 'books & notes')}</span>${c.test_count ? html`<span class="chip">📝 ${pl(c.test_count, 'test')}</span>` : ''}${myBadge(c)}</div>
        ${c.description ? html`<p style="white-space:pre-line;margin:12px 0 0">${c.description}</p>` : ''}
        <div class="row wrap" style="justify-content:flex-end;margin-top:14px" id="cta">${cta(c)}</div>
      </div></div>
    ${viewer(c) && st === 'pending' ? html`<div class="banner info" style="margin-top:12px">⏳ <span>${req?.free_request ? 'You asked for free access' : `We received your payment${req?.proof_file_id ? ' screenshot' : ' details'}${req?.txn_ref ? ` (ref ${req.txn_ref})` : ''}`} ${req ? ago(req.requested_at) : ''}. The course unlocks as soon as the admin approves.</span></div>` : ''}
    ${viewer(c) && st === 'rejected' ? html`<div class="banner error" style="margin-top:12px">⚠️ <span>Your enrolment was not approved${req?.admin_note ? ': ' + req.admin_note : '.'} You can send your payment details again.</span></div>` : ''}
    ${viewer(c) && st === 'expired' ? html`<div class="banner error" style="margin-top:12px">⌛ <span>Your access to this course has ended. Renew to open the lessons again.</span></div>` : ''}
    ${viewer(c) && st === 'active' && c.my_expires_at ? html`<div class="banner info" style="margin-top:12px">✅ <span>You are enrolled. Access until ${fmtDate(c.my_expires_at, true)}.</span></div>` : ''}
    <div class="sec">What you will learn</div>
    ${c.outline.length ? html`<div class="stack">${c.outline.map((s) => html`<div class="card flush"><div class="li"><span class="bub sm royal">📘</span><span class="grow t">${s.name}</span><span class="small muted">${pl(s.chapters.length, 'chapter')}</span></div>
      ${s.chapters.map((ch, i) => html`<details class="li-d"><summary class="li"><span class="small muted" style="width:22px">${i + 1}</span><span class="grow">${ch.title}</span>
        <span class="small muted">${ch.videos.length ? '🎬 ' + ch.videos.length : ''} ${ch.materials.length ? '📄 ' + ch.materials.length : ''}</span>${c.has_access ? '' : html`<span title="Locked">🔒</span>`}</summary>
        <div class="small" style="padding:0 16px 12px 52px;line-height:1.7">${ch.videos.map((v) => html`<div>🎬 ${v}</div>`)}${ch.materials.map((m) => html`<div>📄 ${m}</div>`)}${!ch.videos.length && !ch.materials.length ? html`<span class="muted">Lessons coming soon</span>` : ''}</div></details>`)}</div>`)}</div>`
      : html`<div class="card small muted">${!viewer(c) ? 'No lessons yet. Press Add lessons to create subjects and chapters, then upload videos and notes.' : 'Lessons are being added. Check back soon.'}</div>`}
    ${isAdmin() ? html`<div class="sec spread"><span>Students</span><button class="btn tonal sm" id="addStu">＋ Enrol a student</button></div><div id="enrol"></div>` : ''}`);
  wire(el, c);
  if (isAdmin()) enrolList($('#enrol', el), { course_id: c.id }, true);
}

function cta(c) {
  if (!viewer(c)) {
    return html`${isAdmin() && can('courses.manage') ? html`<button class="btn ghost sm" id="pub">${c.is_published ? 'Unpublish' : '🚀 Publish'}</button>` : ''}
      <button class="btn sm" id="open">✏️ Add lessons</button>`;
  }
  if (c.has_access) return html`${c.my_expires_at ? html`<button class="btn ghost sm" id="enrol">Renew</button>` : ''}<button class="btn" id="open">▶ Open course</button>`;
  if (c.my_status === 'pending') return html`<button class="btn ghost sm" id="cancelReq">Cancel request</button><button class="btn tonal sm" id="enrol">Update request</button>`;
  return html`<button class="btn" id="enrol">${isTeacher() ? (c.price ? `Get access · ${rs(c.price)}` : 'Open for free') : c.price ? `Enrol · ${rs(c.price)}` : 'Enrol for free'}</button>`;
}

function wire(el, c) {
  $('#edit')?.addEventListener('click', () => editor(c));
  $('#pub', el)?.addEventListener('click', async () => {
    if (!c.is_published && !c.outline.length && !(await confirmBox('Publish without lessons?', 'Students will see the course but no lessons yet.', 'Publish', false))) return;
    await patch(`/courses/${c.id}`, { is_published: !c.is_published }); toast(c.is_published ? 'Course hidden from students' : 'Course published — students can see it now'); route();
  });
  $('#open', el)?.addEventListener('click', async () => {
    await loadSession(true);
    state.batchId = c.id; localStorage.setItem('lfa.batch', String(c.id));
    nav(!viewer(c) ? '/content' : c.video_count ? '/library?tab=videos' : '/library');
  });
  $('#enrol', el)?.addEventListener('click', () => c.price ? enrolForm(c) : post(`/courses/${c.id}/enroll`, {}).then(async () => { toast('Enrolled — enjoy the course!'); await loadSession(true); route(); }).catch((e) => toast(e.message, true)));
  $('#cancelReq', el)?.addEventListener('click', async () => {
    if (!(await confirmBox('Cancel your request?', 'You can enrol again any time.', 'Cancel request'))) return;
    await del(`/courses/${c.id}/enroll`); toast('Request cancelled'); route();
  });
  $('#addStu', el)?.addEventListener('click', () => addStudent(c));
}

function enrolForm(c) {
  const r = c.my_status === 'pending' ? c.my_request : null;
  const teacher = isTeacher();
  modal({ title: `${teacher ? 'Get access to' : 'Enrol in'} ${c.name}`, submit: 'Send for approval',
    body: html`<div class="card tonal-card"><div class="spread"><span class="t">Course fee</span><span class="t">${rs(c.price)}</span></div><div class="small muted">${accessText(c)}</div></div>
      ${teacher ? html`<div class="seg" role="tablist" id="how"><button type="button" data-how="pay" class="on">Pay the fee</button><button type="button" data-how="free">Ask for free access</button></div>
        <input type="hidden" name="free_request" value="${r?.free_request ? '1' : ''}">` : ''}
      <div id="paypart" class="stack">
        <div><div class="t" style="margin-bottom:4px">1. Pay the fee</div>
          ${payAccounts(c.payment_accounts || [], c.payment_instructions)}</div>
        <div class="t">2. Add your payment screenshot</div>
        ${paymentFields(Number(c.price), r)}
      </div>
      <div id="freepart" class="small muted hidden">The admin decides whether to give you this course for free. Tell them why you need it.</div>
      ${input('note', 'Message (optional)', r?.note || '', { textarea: true, rows: 2 })}
      <div class="small muted">The admin checks the request and unlocks the course, usually within a few hours.</div>`,
    onOpen: (f) => {
      wireCopy(f); wirePayment(f, Number(c.price));
      const seg = $('#how', f);
      if (!seg) return;
      const set = (free) => {
        f.free_request.value = free ? '1' : '';
        $('#paypart', f).classList.toggle('hidden', free); $('#freepart', f).classList.toggle('hidden', !free);
        seg.querySelectorAll('button').forEach((b) => b.classList.toggle('on', (b.dataset.how === 'free') === free));
      };
      seg.querySelectorAll('button').forEach((b) => b.addEventListener('click', () => set(b.dataset.how === 'free')));
      set(!!r?.free_request);
    },
    onSubmit: async (fd) => {
      const body = fd.get('free_request') ? { free_request: true, note: fd.get('note') || null } : paymentBody(fd);
      await post(`/courses/${c.id}/enroll`, body);
      toast(body.free_request ? 'Request sent to the admin' : 'Thanks! Your request is waiting for approval.'); route();
    } });
}

async function addStudent(c) {
  const studs = await get('/admin/users', { role: 'student', status: 'approved', limit: 200 });
  modal({ title: 'Enrol a student', submit: 'Enrol',
    body: html`<div class="small muted">For students who paid in person. The course unlocks for them at once.</div>
      <label class="field"><span>Student</span><select class="input" name="student_id" required>${studs.map((s) => html`<option value="${s.id}">${s.name}${s.roll_no ? ' · ' + s.roll_no : ''}${s.phone ? ' · ' + s.phone : ''}</option>`)}</select></label>
      <div class="form-grid">${input('amount', 'Amount received (Rs)', String(c.price || 0), { type: 'number', min: 0 })}${input('days', 'Access days', c.access_days ? String(c.access_days) : '', { type: 'number', min: 1, hint: 'Empty = course setting' })}</div>`,
    onSubmit: async (fd) => {
      await post(`/courses/${c.id}/students`, { student_id: Number(fd.get('student_id')), amount: fd.get('amount') || null, days: fd.get('days') ? Number(fd.get('days')) : null });
      toast('Student enrolled'); route();
    } });
}

async function editor(c = null, professional = false) {
  const l = await lists();
  const opt = (k) => [['', '— None —'], ...(l[k] || []).map((x) => [String(x.id), x.name])];
  const freelancing = (l.course_type || []).find((x) => /freelanc/i.test(x.name));
  modal({ title: c ? 'Edit course' : 'New paid course', submit: c ? 'Save' : 'Create course', wide: true,
    body: html`${input('name', 'Course name', c?.name || '', { required: true, ph: 'e.g. Matric Physics complete course' })}
      <div class="form-grid">${input('price', 'Price (Rs)', c ? String(c.price || 0) : '', { type: 'number', min: 0, required: true, hint: '0 = free course' })}
        ${input('grade', 'Class (optional)', c?.grade || '', { ph: 'e.g. 10' })}</div>
      <div class="form-grid">${input('course_type_id', 'Course type', c?.course_type_id ? String(c.course_type_id) : professional && freelancing ? String(freelancing.id) : '', { options: opt('course_type') })}
        ${input('category_id', 'Freelancing / professional category', c?.category_id ? String(c.category_id) : '', { options: opt('freelance_category'), hint: 'Shows the course in Freelancing & Professional Skills' })}</div>
      ${input('duration_text', 'Course duration (optional)', c?.duration_text || '', { ph: 'e.g. 8 weeks, 3 months' })}
      ${input('access', 'Access', c?.access_days ? 'days' : 'life', { options: [['life', 'Lifetime access'], ['days', 'Limited number of days']] })}
      ${input('access_days', 'Days of access', c?.access_days ? String(c.access_days) : '90', { type: 'number', min: 1, hint: 'e.g. 30, 90 or 365. Students can renew.' })}
      ${input('description', 'What students get', c?.description || '', { textarea: true, rows: 5 })}
      ${toggle('is_published', 'Published', !!c?.is_published, 'Students see it in the course catalog. Keep it off while you add lessons.')}
      ${c ? toggle('is_archived', 'Archived', !!c.is_archived, 'Hides the course; enrolled students keep access until it ends.') : ''}
      ${c ? html`<button type="button" class="btn ghost sm" id="delC" style="color:var(--error);align-self:flex-start">Delete course</button>` : ''}`,
    onOpen: (f) => {
      const days = f.querySelector('[name=access_days]').closest('label');
      const sync = () => { days.style.display = f.access.value === 'days' ? '' : 'none'; };
      f.access.addEventListener('change', sync); sync();
      $('#delC', f)?.addEventListener('click', async () => {
        if (!(await confirmBox('Delete this course?', 'Its subjects, chapters, videos and notes are deleted too. Courses with enrolments can only be archived.'))) return;
        try { await del(`/courses/${c.id}`); toast('Course deleted'); f.closest('.modal-back').remove(); nav('/courses', true); }
        catch (e) { toast(e.message, true); }
      });
    },
    onSubmit: async (fd) => {
      const body = { name: fd.get('name'), price: Number(fd.get('price') || 0), grade: fd.get('grade') || null, description: fd.get('description') || null,
        access_days: fd.get('access') === 'days' ? Number(fd.get('access_days')) : null, is_published: fd.get('is_published') === 'on',
        course_type_id: fd.get('course_type_id') ? Number(fd.get('course_type_id')) : null, category_id: fd.get('category_id') ? Number(fd.get('category_id')) : null,
        duration_text: fd.get('duration_text') || null };
      if (c) body.is_archived = fd.get('is_archived') === 'on';
      const r = c ? await patch(`/courses/${c.id}`, body) : await post('/courses', body);
      await loadSession(true);
      toast(c ? 'Saved' : 'Course created — now add its lessons');
      if (c) route(); else nav(`/courses/${r.id}`);
    } });
}

// ------------------------------------------------------------------ admin: enrolments
/** Enrolment cards with approve / reject / remove access. Used on the admin "Enrolments" tab and the course page. */
export async function enrolList(box, filters = {}, compact = false) {
  let list = await get('/admin/enrollments', filters);
  if (compact) { // course page: one row per student (their latest request); full history stays in Admin → Enrolments
    const seen = new Set();
    list = list.filter((e) => !seen.has(e.student_id) && seen.add(e.student_id))
      .sort((a, b) => (RANK[a.status] ?? 2) - (RANK[b.status] ?? 2));
  }
  if (!list.length) {
    mount(box, compact ? html`<div class="card small muted">No students yet.</div>`
      : empty('✋', filters.status === 'pending' ? 'No requests waiting' : 'No requests', 'When students ask to join a class or enrol in a paid course, their requests and payment details appear here for you to approve.'));
    return;
  }
  mount(box, html`<div class="stack">${list.map((e) => html`<div class="card">
    <div class="row" style="align-items:flex-start"><div class="bub ${e.status === 'pending' ? 'sunset' : e.status === 'active' ? 'mint' : 'royal'}">${e.kind === 'class' ? '🏫' : '🎓'}</div>
      <div class="grow"><div class="spread"><div class="t">${e.student_name}${e.roll_no ? html` <span class="small muted">${e.roll_no}</span>` : ''}${e.requester_role === 'teacher' ? html` <span class="req-who">Teacher</span>` : ''}</div><span class="badge ${ESTATUS[e.status][1]}">${e.kind === 'class' && e.status === 'active' ? 'In class' : ESTATUS[e.status][0]}</span></div>
        <div class="small muted">${compact ? '' : (e.kind === 'class' ? 'Class: ' : 'Course: ') + e.course_name + ' · '}asked ${ago(e.requested_at)}</div>
        <dl class="kv">${[['Paid', e.amount != null ? rs(e.amount) : ''], ['Method', e.method == null ? (e.kind === 'class' ? (e.amount == null ? 'No fee' : 'Will pay later') : '') : (METHODS.find(([k]) => k === e.method) || [, e.method])[1]],
          ['Reference', e.txn_ref], ['Message', e.note], ['Phone', e.student_phone], ['Access until', e.status === 'active' ? (e.expires_at ? fmtDate(e.expires_at, true) : 'Lifetime') : ''], ['Note', e.admin_note]]
          .filter(([, v]) => v).map(([k, v]) => html`<dt>${k}</dt><dd>${v}</dd>`)}</dl>
        ${e.proof_file_id ? html`<div style="margin-top:8px"><img class="proof-img" data-proof-img="${e.proof_file_id}" alt="Payment screenshot" title="Open full size"></div>` : ''}
        ${e.status === 'pending' ? checkChips(e) : ''}
        <div class="row wrap" style="justify-content:flex-end;margin-top:10px">
          ${e.student_whatsapp || e.student_phone ? html`<a class="btn ghost sm" href="${wa(e.student_whatsapp || e.student_phone)}" target="_blank" rel="noopener">💬 WhatsApp</a>` : ''}
          ${e.status === 'pending' ? html`<button class="btn ghost sm" data-erej="${e.id}" style="color:var(--error)">Reject</button>` : ''}
          ${e.status === 'active' ? html`<button class="btn ghost sm" data-erev="${e.id}" style="color:var(--error)">Remove access</button>` : ''}
          ${e.status !== 'active' ? html`<button class="btn sm" data-eok="${e.id}">✓ ${e.status !== 'pending' ? 'Give access' : e.free_request ? 'Give free access' : e.kind === 'class' ? (e.amount != null ? 'Fee received — approve' : 'Approve') : 'Payment received — approve'}</button>` : ''}</div></div></div></div>`)}</div>`);
  const find = (id) => list.find((x) => String(x.id) === String(id));
  // payment screenshots are private: load them through a short-lived signed link
  box.querySelectorAll('[data-proof-img]').forEach(async (img) => {
    try { const u = await fileUrl(img.dataset.proofImg); img.src = u; img.addEventListener('click', () => window.open(u, '_blank', 'noopener')); }
    catch { img.replaceWith(Object.assign(document.createElement('span'), { className: 'small muted', textContent: 'Screenshot unavailable' })); }
  });
  onClick(box, '[data-eok]', (d) => {
    const e = find(d.eok);
    if (e.kind === 'class') { approveClass(e, route).catch((err) => toast(err.message, true)); return; }
    modal({ title: `Approve ${e.student_name}`, submit: 'Approve & unlock',
      body: html`<p class="muted" style="margin:0">${e.free_request ? `${e.student_name} (teacher) asks for free access to ${e.course_name}.` : html`Check that ${e.amount != null ? rs(e.amount) : 'the payment'}${e.txn_ref ? ` (ref ${e.txn_ref})` : ''} reached your account. ${e.course_name} unlocks for ${e.requester_role === 'teacher' ? 'the teacher (view only)' : 'the student'} at once.`}</p>
        ${checkChips(e)}
        ${input('days', 'Access days (optional)', '', { type: 'number', min: 1, hint: 'Leave empty to use the course setting. Renewals add to remaining time.' })}`,
      onSubmit: async (fd) => { await post(`/admin/enrollments/${e.id}/approve`, fd.get('days') ? { days: Number(fd.get('days')) } : {}); toast(`${e.student_name} enrolled`); route(); } });
  });
  onClick(box, '[data-erej]', (d) => {
    const e = find(d.erej);
    modal({ title: `Reject ${e.student_name}'s request?`, submit: 'Reject', danger: true,
      body: input('admin_note', 'Reason shown to the student (optional)', '', { ph: 'e.g. Payment not received — please check the reference' }),
      onSubmit: async (fd) => { await post(`/admin/enrollments/${e.id}/reject`, { admin_note: fd.get('admin_note') || null }); toast('Request rejected'); route(); } });
  });
  onClick(box, '[data-erev]', async (d) => {
    const e = find(d.erev);
    if (!(await confirmBox(`Remove ${e.student_name}'s access?`, `${e.course_name} locks for this student at once${e.kind === 'class' ? ' and they leave the class' : ''}. You can give access again later.`, 'Remove access'))) return;
    await post(`/admin/enrollments/${e.id}/revoke`); toast('Access removed'); route();
  });
}

/** Admin tab content: filters + list. */
export async function enrolmentsTab(el, query) {
  const status = ESTATUS[query.status] || query.status === 'all' ? query.status : 'pending';
  const kind = ['class', 'course'].includes(query.kind) ? query.kind : '';
  const who = ['student', 'teacher'].includes(query.requester) ? query.requester : '';
  mount(el, html`<form class="row wrap" id="ef" style="margin-bottom:12px">
      <input class="input grow" type="search" name="q" value="${query.q || ''}" placeholder="Search student, phone or transaction ID…" aria-label="Search requests">
      <select class="input" name="kind" aria-label="Type" style="max-width:170px">${[['', 'Classes & courses'], ['class', 'Class requests'], ['course', 'Paid courses']].map(([v, l]) => html`<option value="${v}" ${v === kind ? 'selected' : ''}>${l}</option>`)}</select>
      <select class="input" name="requester" aria-label="Who" style="max-width:150px">${[['', 'Everyone'], ['student', 'Students'], ['teacher', 'Teachers']].map(([v, l]) => html`<option value="${v}" ${v === who ? 'selected' : ''}>${l}</option>`)}</select>
      <select class="input" name="status" aria-label="Status" style="max-width:200px">${[['pending', 'Waiting for approval'], ['active', 'Enrolled'], ['expired', 'Access ended'], ['rejected', 'Rejected'], ['all', 'All']].map(([v, l]) => html`<option value="${v}" ${v === status ? 'selected' : ''}>${l}</option>`)}</select>
      <button class="btn tonal">Filter</button><a class="btn ghost" href="${A}/classes" data-link>🏫 Classes</a><a class="btn ghost" href="${A}/courses" data-link>🎓 Courses</a></form><div id="el"></div>`);
  $('#ef', el).addEventListener('submit', (e) => {
    e.preventDefault(); const p = new URLSearchParams({ tab: 'enrolments' });
    for (const [k, v] of new FormData(e.target)) if (v) p.set(k, v);
    nav('/admin?' + p);
  });
  await enrolList($('#el', el), { status: status === 'all' ? '' : status, q: query.q || '', kind, requester: who });
}
