import { html, mount, $, get, fmtDate, pct, ago } from '../core.js?v=31';
import { state, header, batch, isTeacher, isAdmin, needBatch, empty, isPendingTeacher, pendingBanner } from '../app.js?v=31';
import { liveCard, wireJoin } from './live.js?v=31';
import { latestNewsCard } from './news.js?v=31';
import { eduCarousel } from './edunews.js?v=31';

/** Live class that is on now, else the next one (v1.4). */
const nextLive = (list) => (list || []).find((l) => l.status === 'live') || (list || [])[0] || null;
const waLink = (n) => 'https://wa.me/' + String(n || '').replace(/\D/g, '').replace(/^0/, '92');

const A = '/app';
const stat = (label, value, ic, g, i = 0) => html`<div class="stat ${g}" style="animation-delay:${i * 60}ms"><div class="ic">${ic}</div><div class="v">${value}</div><div class="l">${label}</div></div>`;

/** v1.6 student ID card: assigned academic details are shown read-only (only the admin changes them). */
const idCard = (u, b) => html`<div class="card id-card" style="margin-bottom:12px"><div class="row" style="align-items:flex-start"><div class="bub royal">🪪</div><div class="grow">
    <div class="t">${u.name}</div>
    <dl class="kv" style="margin-top:6px"><dt>Student ID</dt><dd>${u.student_code || '—'}</dd>${u.roll_no ? html`<dt>Roll no.</dt><dd>${u.roll_no}</dd>` : ''}
      <dt>Class / batch</dt><dd>${b ? [b.grade && (/^\d+$/.test(b.grade) ? 'Class ' + b.grade : b.grade), b.name].filter(Boolean).join(' · ') : 'Not assigned yet'}</dd>
      ${u.profile?.subjects ? html`<dt>Subjects</dt><dd>${u.profile.subjects}</dd>` : ''}</dl></div></div></div>`;

export async function home({ el }) {
  const u = state.user, b = batch();
  const first = (u?.name || '').split(' ')[0];
  header({ title: `Assalam-o-Alaikum, ${first} 👋`, sub: isTeacher() ? 'Here is your academy today' : 'Ready to learn something new today?', batchPicker: true });
  const newsCard = latestNewsCard(); // v1.9: the latest News post on top of the home page
  const edu = eduCarousel();          // v2.1
  if (isPendingTeacher()) { // v2.6: waiting for approval — look around and take free courses
    mount(el, html`${pendingBanner()}<a class="card row" href="${A}/courses" data-link style="color:inherit;text-decoration:none">
      <div class="bub grape">🎓</div><div class="grow"><div class="t">Free courses</div><div class="small muted">Open Freelancing Courses and start a free course now. Paid courses open after approval.</div></div>›</a>`);
  } else if (!b) mount(el, html`${!isTeacher() ? idCard(u, null) : ''}${needBatch()}${!isTeacher() ? html`${await myRequests()}${coursesCard(u)}` : ''}`);
  else await (isTeacher() ? teacherHome(el, b) : studentHome(el, b, u));
  const [card, carousel] = await Promise.all([newsCard, edu]);
  if (!el.isConnected) return;
  // v2.1: Academy News (highlighted) first, then the Education updates carousel
  if (carousel) el.prepend(carousel);
  if (card) el.insertAdjacentHTML('afterbegin', String(card));
  // v2.6: "Complete your profile" reminder for students (never blocks anything)
  const pc = u?.profile_completion;
  if (pc && pc.percent < 100) el.insertAdjacentHTML('afterbegin', String(profileCard(pc)));
}

/** v2.6 reminder card with a progress bar; the missing details are filled in under Settings → My profile. */
export const profileCard = (pc) => html`<a class="card profile-card" href="${A}/settings#profile" data-link style="display:block;color:inherit;text-decoration:none;margin-bottom:12px">
  <div class="row"><div class="bub ocean">📝</div><div class="grow"><div class="t">Complete your profile · ${pc.percent}%</div>
    <div class="small muted">Add ${pc.missing.slice(0, 3).map((m) => m.label.toLowerCase()).join(', ')}${pc.missing.length > 3 ? ' and more' : ''}.</div></div>›</div>
  <div class="bar" style="margin-top:8px"><i style="width:${pc.percent}%"></i></div></a>`;

async function studentHome(el, b, u) {
  const liveOn = u.settings?.live_classes_enabled !== false;
  const [sb, tests, tasks, notices, lives, teachers] = await Promise.all([
    get(`/students/${u.id}/scoreboard`).catch(() => null),
    get('/tests', { batch_id: b.id }).catch(() => []),
    get('/assignments', { batch_id: b.id }).catch(() => []),
    get('/notices').catch(() => []),
    liveOn ? get('/live-classes', { batch_id: b.id }).catch(() => []) : [],
    get('/me/teachers').catch(() => null),
  ]);
  const open = tests.filter((t) => t.state === 'open' && t.my_status !== 'submitted');
  const due = tasks.filter((a) => ['pending', 'overdue'].includes(a.my_status || 'pending')).slice(0, 5);
  const discussionOn = u.settings?.discussion_enabled !== false;
  const tl = teachers?.teachers || [];
  const fee = await get('/me/fees').catch(() => null); // v1.6 stage 3: fee status on the dashboard
  mount(el, html`
    ${idCard(u, b)}
    ${fee && fee.outstanding > 0 ? html`<a class="card row" href="${A}/fees" data-link style="color:inherit;text-decoration:none;margin-bottom:12px">
      <div class="bub rose">💳</div><div class="grow"><div class="t">Fee pending: Rs ${Number(fee.outstanding).toLocaleString('en-PK')}</div>
      <div class="small muted">${fee.payments.some((p) => p.status === 'pending') ? 'Your payment is waiting for verification' : 'Pay by JazzCash or Bank Al Habib and submit your receipt'}</div></div>›</a>` : ''}
    ${liveCard(nextLive(lives))}
    <div class="card row"><div class="bub ocean">🕒</div><div class="grow"><div class="small muted">Next class at teacher's home</div>
      <div class="t">${[b.days, b.time_slot].filter(Boolean).join(' · ') || 'Timing will be announced'}</div>
      ${b.location_note ? html`<div class="small">${b.location_note}</div>` : ''}</div></div>
    ${discussionOn ? html`<a class="card row" href="${A}/discussion" data-link style="color:inherit;text-decoration:none"><div class="bub grape">💬</div>
      <div class="grow"><div class="t">Discussion room</div><div class="small muted">Ask classmates, share notes, get help</div></div>›</a>` : ''}
    <a class="card row" href="${A}/classes" data-link style="color:inherit;text-decoration:none;margin-top:12px"><div class="bub mint">🏫</div>
      <div class="grow"><div class="t">Join another class</div><div class="small muted">See every class and its teachers, and send a join request</div></div>›</a>
    ${coursesCard(u)}
    ${sb ? html`<div class="stats" style="margin-top:12px">
      ${stat('Average', pct(sb.avg_percent), '%', 'ocean', 0)}${stat('XP points', sb.total_xp ?? 0, '⚡', 'sunset', 1)}
      ${stat('Class rank', sb.batch_ranks?.[0] ? '#' + sb.batch_ranks[0].rank : '—', '🏆', 'mint', 2)}</div>` : ''}
    <div class="sec">Open tests</div>
    <div class="card flush">${open.length ? open.map((t) => html`<a class="li" href="${A}/tests/${t.id}" data-link><div class="bub grape">✍️</div>
        <div class="grow"><div class="t">${t.title}</div><div class="s">${t.question_count} questions · ${t.duration_min} min${t.available_until ? ' · closes ' + fmtDate(t.available_until, true) : ''}</div></div>
        <span class="btn sm">Start</span></a>`) : html`<div class="li s">No tests open right now.</div>`}</div>
    <div class="sec">Homework <a class="small" href="${A}/tasks" data-link>See all</a></div>
    <div class="card flush">${due.length ? due.map((a) => html`<a class="li" href="${A}/assignments/${a.id}" data-link><div class="bub sunset">📝</div>
        <div class="grow"><div class="t">${a.title}</div><div class="s">Due ${fmtDate(a.due_at, true)}${a.subject_name ? ' · ' + a.subject_name : ''}</div></div>
        <span class="badge ${a.my_status === 'overdue' ? 'bad' : 'info'}">${a.my_status === 'overdue' ? 'Overdue' : 'To do'}</span></a>`) : html`<div class="li s">All caught up 🎉</div>`}</div>
    <div class="sec">Tuition notices <a class="small" href="${A}/notices" data-link>See all</a></div>
    <div class="card flush">${notices.slice(0, 3).map(noticeRow)}${notices.length ? '' : html`<div class="li s">No notices.</div>`}</div>
    ${tl.length ? html`<div class="sec">My teacher${tl.length > 1 ? 's' : ''}</div>
    <div class="card flush">${tl.map((t) => html`<div class="li" style="flex-wrap:wrap"><div class="bub grape">🧑‍🏫</div>
      <div class="grow"><div class="t">${t.name}</div><div class="s">${[t.qualification, t.subjects, t.batches].filter(Boolean).join(' · ')}</div></div>
      ${teachers.contact_visible ? html`<div class="contact-acts">
        ${t.whatsapp ? html`<a class="btn tonal sm" href="${waLink(t.whatsapp)}" target="_blank" rel="noopener">💬 WhatsApp</a>` : ''}
        ${t.phone ? html`<a class="btn ghost sm" href="tel:${t.phone}">📞 ${t.phone}</a>` : ''}
        ${t.email ? html`<a class="btn ghost sm" href="mailto:${t.email}">✉️ Email</a>` : ''}</div>` : ''}</div>`)}
      ${teachers.contact_visible ? '' : html`<div class="li s">Contact your teacher through the Discussion room or at class.</div>`}</div>` : ''}`);
  wireJoin(el);
}

/** v1.4: a new student's waiting class requests (shown before any class is approved). */
async function myRequests() {
  const list = await get('/classes').catch(() => []);
  const mine = list.filter((c) => ['pending', 'rejected'].includes(c.my_status));
  return mine.length ? html`<div class="sec">My class requests</div><div class="card flush">${mine.map((c) => html`<a class="li" href="${A}/classes/${c.id}" data-link>
    <div class="bub ${c.my_status === 'pending' ? 'sunset' : 'rose'}">${c.my_status === 'pending' ? '⏳' : '⚠️'}</div><div class="grow"><div class="t">${c.name}</div>
    <div class="s">${c.my_status === 'pending' ? 'Waiting for the academy to approve' : 'Not approved — open to send again'}</div></div>›</a>`)}</div>` : '';
}

/** v1.4: link to the paid course catalog (also shown to students who are not in a batch yet). */
const coursesCard = (u) => u.settings?.courses_enabled === false ? '' : html`<a class="card row" href="${A}/courses" data-link style="color:inherit;text-decoration:none;margin-top:12px">
  <div class="bub sunset">🎓</div><div class="grow"><div class="t">Freelancing Courses</div><div class="small muted">Design, web &amp; app development, video editing, AI tools, digital marketing and more — plus academic courses</div></div>›</a>`;

export const noticeRow = (n) => html`<a class="li" href="${A}/notices" data-link><div class="bub ${n.category === 'holiday' ? 'mint' : n.category === 'fee' ? 'rose' : 'sunset'}">${n.is_pinned ? '📌' : '📣'}</div>
  <div class="grow"><div class="t">${n.title}</div><div class="s ellipsis">${n.body}</div></div><span class="small muted">${ago(n.created_at)}</span></a>`;

async function teacherHome(el, b) {
  const [tasks, ins, approvals, summary, lives] = await Promise.all([
    get('/assignments', { batch_id: b.id }).catch(() => []),
    get(`/batches/${b.id}/insights`).catch(() => null),
    get('/approvals').catch(() => []),
    isAdmin() ? get('/admin/summary').catch(() => null) : null,
    get('/live-classes', { batch_id: b.id }).catch(() => []),
  ]);
  const toReview = tasks.filter((a) => a.submitted_count > a.reviewed_count);
  const o = ins?.overview || {};
  const q = (href, ic, label, g) => html`<a class="card" href="${A}/${href}" data-link style="text-align:center;color:inherit;text-decoration:none;padding:14px 8px">
    <div class="bub ${g}" style="margin:0 auto 8px;width:46px;height:46px">${ic}</div><div class="small t">${label}</div></a>`;
  mount(el, html`
    ${liveCard(nextLive(lives))}
    ${approvals.length ? html`<a class="banner info" href="${A}/${isAdmin() ? 'admin' : 'approvals'}" data-link style="margin-bottom:12px">✅ <span><b>${approvals.length}</b> sign-up request${approvals.length > 1 ? 's' : ''} waiting for approval →</span></a>` : ''}
    <div class="stats">
      ${stat('Students', b.student_count ?? 0, '👥', 'ocean', 0)}
      ${stat('Avg score', pct(o.avg_percent), '%', 'grape', 1)}
      ${stat('Pass rate', pct(o.pass_rate), '✔', 'mint', 2)}
      ${summary ? stat('Waiting', summary.pending, '⏳', 'sunset', 3) : stat('Attempts', o.attempts ?? 0, '✍️', 'sunset', 3)}
    </div>
    <div class="sec">Quick actions</div>
    <div class="grid" style="grid-template-columns:repeat(auto-fill,minmax(110px,1fr))">
      ${q('library/videos/new', '🎬', 'Upload video', 'rose')}${q('library/books/new', '📄', 'Upload PDF', 'ocean')}
      ${q('assignments/new', '📝', 'Homework', 'sunset')}${q('tests/new', '❓', 'New test', 'grape')}
      ${q('notices', '📣', 'Notice', 'mint')}${q('attendance', '📅', 'Attendance', 'royal')}${q('discussion', '💬', 'Discussion', 'ocean')}${q('live', '🎥', 'Live class', 'rose')}${q('courses', '💼', 'Freelancing Courses', 'grape')}
      ${summary ? q('admin?tab=leads', '📈', `Ad leads${summary.leads_new ? ' (' + summary.leads_new + ')' : ''}`, 'sunset') : ''}
    </div>
    <div class="sec">Needs attention <a class="small" href="${A}/insights" data-link>Full report</a></div>
    <div class="card flush">${(ins?.struggling_students || []).slice(0, 5).map((s) => html`<a class="li" href="${A}/progress/${s.student_id}" data-link>
        <div class="bub rose">${s.declining ? '📉' : '⚠️'}</div><div class="grow"><div class="t">${s.name}</div><div class="s">Average ${pct(s.avg_percent)}${s.declining ? ' · scores dropping' : ''}</div></div>›</a>`)}
      ${(ins?.struggling_students || []).length ? '' : html`<div class="li s">No struggling students 🎉</div>`}</div>
    <div class="sec">Homework to check</div>
    <div class="card flush">${toReview.length ? toReview.map((a) => html`<a class="li" href="${A}/assignments/${a.id}/submissions" data-link><div class="bub sunset">📥</div>
        <div class="grow"><div class="t">${a.title}</div><div class="s">${a.submitted_count - a.reviewed_count} new submission(s) · ${a.submitted_count}/${a.student_count} submitted</div></div>›</a>`)
      : html`<div class="li s">Nothing to check right now.</div>`}</div>`);
  wireJoin(el);
}

export { empty };
