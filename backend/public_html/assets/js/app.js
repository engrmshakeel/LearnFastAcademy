// Learn Fast Academy web app: shell, router (real URLs under /app/…), session and batch state.
import { html, raw, mount, $, $$, get, post, session, signOut, setSignedOutHandler, toast, logo, APP, applyTheme } from './core.js?v=31';

// ------------------------------------------------------------------ routes
// [pattern, module, export]. :name matches one path segment.
const ROUTES = [
  ['/home', 'home', 'home'],
  ['/library', 'library', 'library'],
  ['/library/books/new', 'library', 'materialEditor'],
  ['/library/books/:id', 'library', 'materialViewer'],
  ['/library/books/:id/edit', 'library', 'materialEditor'],
  ['/library/videos/new', 'library', 'videoEditor'],
  ['/library/videos/:id', 'library', 'videoPlayer'],
  ['/library/videos/:id/edit', 'library', 'videoEditor'],
  ['/content', 'content', 'content'],
  ['/chapters/:id', 'content', 'chapter'],
  ['/doubts/:id', 'content', 'doubt'],
  ['/tasks', 'tasks', 'tasks'],
  ['/assignments/new', 'tasks', 'assignmentEditor'],
  ['/assignments/:id', 'tasks', 'assignment'],
  ['/assignments/:id/edit', 'tasks', 'assignmentEditor'],
  ['/assignments/:id/submissions', 'tasks', 'submissions'],
  ['/submissions/:id', 'tasks', 'submission'],
  ['/tests/new', 'tests', 'testEditor'],
  ['/tests/:id', 'tests', 'test'],
  ['/tests/:id/edit', 'tests', 'testEditor'],
  ['/tests/:id/take', 'tests', 'exam'],
  ['/tests/:id/results', 'tests', 'results'],
  ['/attempts/:id', 'tests', 'attempt'],
  ['/progress', 'progress', 'progress'],
  ['/progress/:id', 'progress', 'progress'],
  ['/leaderboard', 'progress', 'leaderboard'],
  ['/insights', 'progress', 'insights'],
  ['/students', 'people', 'students'],
  ['/batches', 'people', 'batches'],
  ['/batches/:id', 'people', 'batch'],
  ['/attendance', 'people', 'attendance'],
  ['/attendance/:id', 'people', 'attendanceSheet'],
  ['/fees', 'people', 'fees'],
  ['/notices', 'notices', 'notices'],
  ['/discussion', 'discussion', 'discussion'],
  ['/discussion/reports', 'discussion', 'reports'], // v2.5
  ['/live', 'live', 'live'],
  ['/live/:id', 'live', 'liveClass'],
  ['/classes', 'classes', 'classes'],
  ['/classes/:id', 'classes', 'klass'],
  ['/courses', 'courses', 'courses'],
  ['/courses/:id', 'courses', 'course'],
  ['/freelancing', 'courses', 'freelancing'],
  ['/invoice/:id', 'fees', 'invoicePage'],
  ['/receipt/:id', 'fees', 'receiptPage'],
  ['/notifications', 'inbox', 'inbox'],
  ['/news', 'news', 'news'],
  ['/news/review', 'edunews', 'eduReview'],   // v2.0
  ['/news/sources', 'edunews', 'eduSources'],
  ['/news/:id', 'news', 'newsPost'],
  ['/admin', 'admin', 'admin'],
  ['/admin/users/:id', 'admin', 'adminUser'],
  ['/approvals', 'admin', 'approvals'],
  ['/settings', 'settings', 'settings'],
  ['/whats-new', 'settings', 'whatsNew'],
  ['/about', 'settings', 'about'],
];
const PUBLIC = new Set(['/whats-new', '/about']);

function match(path) {
  for (const [pat, mod, fn] of ROUTES) {
    const a = pat.split('/'), b = path.split('/');
    if (a.length !== b.length) continue;
    const params = {};
    if (a.every((seg, i) => seg.startsWith(':') ? (params[seg.slice(1)] = decodeURIComponent(b[i]), /^\d+$/.test(b[i])) : seg === b[i])) {
      return { pat, mod, fn, params };
    }
  }
  return null;
}

// ------------------------------------------------------------------ state
export const state = { user: session.user(), batches: [], batchId: Number(localStorage.getItem('lfa.batch')) || null, unread: 0 };
export const isTeacher = () => state.user && state.user.role !== 'student';
export const isAdmin = () => !!(state.user && (state.user.is_admin || state.user.role === 'admin'));
/** v2.6: a teacher who signed up and waits for the academy's approval (can look around and take free courses). */
export const isPendingTeacher = () => !!(state.user && state.user.role === 'teacher' && state.user.approval_status === 'pending');
export const pendingBanner = () => html`<div class="card row pending-card" style="margin-bottom:12px"><div class="bub sunset">⏳</div><div class="grow">
  <div class="t">Your account is waiting for approval</div>
  <div class="small muted">The academy admin will check your details soon. Meanwhile you can look around and take free courses.
    Classes, students, content, tests, attendance and live classes open after approval.</div></div></div>`;
/** v1.6 per-user permission (the server checks it too). Older sessions without the list count as allowed. */
export const can = (perm) => !state.user?.permissions || state.user.permissions[perm] !== false;
/** v1.6 creating a class: co-admins need academics.manage, other teachers teacher.create_classes. */
export const canCreateClass = () => can(state.user?.is_admin && !state.user?.is_main_admin ? 'academics.manage' : 'teacher.create_classes');
export const batch = () => state.batches.find((b) => b.id === state.batchId) || state.batches.find((b) => !b.is_archived) || state.batches[0] || null;
export function selectBatch(id) { state.batchId = Number(id); localStorage.setItem('lfa.batch', String(id)); route(); }

export function nav(path, replace = false) {
  const url = path.startsWith('/') && !path.startsWith(APP) ? APP + path : path;
  if (replace) history.replaceState(null, '', url); else history.pushState(null, '', url);
  route();
}

setSignedOutHandler((msg) => { location.href = '/?msg=' + encodeURIComponent(msg || 'Please sign in again.'); });

// ------------------------------------------------------------------ navigation model
const tabs = () => {
  if (!state.user) return [];
  if (isPendingTeacher()) return [['home', '🏠', 'Home'], ['courses', '💼', 'Courses'], ['news', '📰', 'News'], ['more', '☰', 'More']]; // v2.6
  if (isAdmin()) return [['home', '🏠', 'Home'], ['content', '📚', 'Content'], ['tasks', '📝', 'Tasks'], ['admin', '🛡️', 'Admin'], ['more', '☰', 'More']];
  if (isTeacher()) return [['home', '🏠', 'Home'], ['content', '📚', 'Content'], ['tasks', '📝', 'Tasks'], ['students', '👥', 'Students'], ['more', '☰', 'More']];
  return [['home', '🏠', 'Home'], ['library', '📚', 'Library'], ['tasks', '📝', 'Tasks'], ['progress', '📈', 'Progress'], ['more', '☰', 'More']];
};
/**
 * v2.4: the side menu in clear groups, in a fixed order (it used to be one long "Academy" list).
 * Each group: [title, links]; empty groups are hidden. The main tabs (Home, Content/Library, Tasks, …) stay on top.
 */
const menuGroups = () => {
  const t = isTeacher(), s = state.user?.settings || {};
  const on = (x) => x;
  const groups = isPendingTeacher() ? [ // v2.6: teacher tools stay locked until the academy approves
    ['Courses', [['courses', '💼', 'Freelancing Courses']]],
    ['News & messages', [['news', '📰', 'News'], ['notices', '📣', 'Notices'], ['notifications', '🔔', 'Notifications']]],
  ] : t ? [
    ['Teaching', [
      ['classes', '🏫', 'Classes'],
      ['batches', '🗂️', 'Batches'],
      (t || s.live_classes_enabled !== false) && ['live', '🎥', 'Live classes'],
      ['attendance', '📅', 'Attendance'],
      ['library', '🎬', 'Books & videos'],
      ['insights', '📊', 'Class insights'],
      ['leaderboard', '🏆', 'Leaderboard'],
    ]],
    ['Students & fees', [
      isAdmin() && ['students', '👥', 'Students'],
      ['fees', '💳', 'Fee records'],
    ]],
    ['Courses', [
      ['courses', '💼', 'Freelancing Courses'],
    ]],
    ['News & messages', [
      ['news', '📰', 'News'],
      ['notices', '📣', 'Notices'],
      ['notifications', '🔔', 'Notifications'],
      (t || s.discussion_enabled !== false) && ['discussion', '💬', 'Discussion room'],
    ]],
  ] : [
    ['My learning', [
      ['classes', '🏫', 'Join a class'],
      s.live_classes_enabled !== false && ['live', '🎥', 'Live classes'],
      ['attendance', '📅', 'My attendance'],
      ['leaderboard', '🏆', 'Leaderboard'],
    ]],
    ['Courses', [
      s.courses_enabled !== false && ['courses', '💼', 'Freelancing Courses'],
    ]],
    ['Fees', [
      ['fees', '💳', 'Fees & Payments'],
    ]],
    ['News & messages', [
      ['news', '📰', 'News'],
      ['notices', '📣', 'Notices'],
      ['notifications', '🔔', 'Notifications'],
      s.discussion_enabled !== false && ['discussion', '💬', 'Discussion room'],
    ]],
  ];
  return groups.map(([title, links]) => [title, links.filter(on)]).filter(([, links]) => links.length);
};
/** Flat list (kept for any code that still wants every link). */
const sideLinks = () => menuGroups().flatMap(([, links]) => links);
const appLinks = [['settings', '⚙️', 'Settings'], ['whats-new', '✨', "What's new"], ['about', 'ℹ️', 'About & credits']];
const visibleAppLinks = () => appLinks.filter(([k]) => k !== 'about' || state.user?.show_credits !== false); // v2.1

// ------------------------------------------------------------------ shell
function shell() {
  const cur = location.pathname.replace(APP, '').split('/')[1] || 'home';
  const main = tabs().filter(([k]) => k !== 'more');
  const link = ([k, ic, label]) => html`<a class="nav-a ${cur === k ? 'on' : ''}" href="${APP}/${k}" data-link><span class="ic">${ic}</span>${label}</a>`;
  const u = state.user;
  return html`<div class="shell">
    <aside class="side" aria-label="Main navigation">
      <a class="brand" href="${APP}/home" data-link>${logo(true)} Learn Fast Academy</a>
      ${main.map(link)}
      ${menuGroups().map(([title, links]) => html`<div class="nav-sep">${title}</div>${links.map(link)}`)}
      <div class="nav-sep">App</div>${visibleAppLinks().map(link)}
      <a class="nav-a" href="#" data-logout><span class="ic">🚪</span>Log out</a>
      <div style="flex:1"></div>
      <div class="li" style="padding:10px 8px"><div class="bub sm royal">${(u?.name || '?').slice(0, 1).toUpperCase()}</div>
        <div class="grow"><div class="t ellipsis">${u?.name}</div><div class="s">${roleLabel(u)}</div></div></div>
    </aside>
    <div class="main">
      <header class="topbar" id="topbar"></header>
      <main class="content" id="page" tabindex="-1"></main>
    </div>
    <nav class="bottom-nav" aria-label="Main navigation">
      ${tabs().map(([k, ic, label]) => html`<a href="${APP}/${k === 'more' ? 'more' : k}" data-link class="${cur === k || (k === 'more' && !tabs().some(([x]) => x === cur)) ? 'on' : ''}"><span class="ic">${ic}</span>${label}</a>`)}
    </nav>
  </div>`;
}
export const roleLabel = (u) => !u ? '' : u.role === 'admin' || u.is_main_admin ? 'Admin' : u.is_admin ? 'Teacher · Co-admin' : u.role === 'teacher' ? 'Teacher' : 'Student';
export const isMainAdmin = () => !!(state.user && (state.user.is_main_admin || state.user.role === 'admin'));

/** Page header: gradient bar with title, optional back link, batch picker and action buttons (html). */
export function header({ title, sub = '', back = null, actions = '', batchPicker = false }) {
  const b = batch();
  mount($('#topbar'), html`<div class="spread" style="position:relative;z-index:1">
      <div class="row grow" style="align-items:flex-start">
        ${back === '/' ? html`<a class="icon-btn back" href="/" aria-label="Back to the home page">←</a>` : back ? html`<a class="icon-btn back" href="${APP}${back}" data-link aria-label="Back">←</a>` : ''}
        <div class="grow"><h1>${title}</h1>${sub ? html`<div class="sub">${sub}</div>` : ''}</div>
      </div>
      <div class="actions">
        ${batchPicker && state.batches.length ? html`<select class="pill-sel" id="batchSel" aria-label="Batch">
          ${state.batches.map((x) => html`<option value="${x.id}" ${b && x.id === b.id ? 'selected' : ''}>👥 ${x.name}</option>`)}</select>` : ''}
        ${actions}
        <a class="icon-btn bell" href="${APP}/notifications" data-link title="Notifications" aria-label="Notifications${state.unread ? ' (' + state.unread + ' unread)' : ''}">🔔${state.unread ? html`<span class="dot-count">${state.unread > 99 ? '99+' : state.unread}</span>` : ''}</a>
        <button class="icon-btn" data-sync title="Sync now" aria-label="Sync now">⟳</button>
      </div></div>`);
  $('#batchSel')?.addEventListener('change', (e) => selectBatch(e.target.value));
  document.title = `${title} · Learn Fast Academy`;
}

// ------------------------------------------------------------------ page helpers shared by modules
export const loading = (n = 4) => html`${Array.from({ length: n }, () => html`<div class="skel"></div>`)}`;
export const empty = (ic, title, msg = '', action = '') => html`<div class="empty card"><span class="ic">${ic}</span><h3>${title}</h3>${msg ? html`<p>${msg}</p>` : ''}${action}</div>`;
export const errorBox = (e, retry = true) => e?.code === 'approval_pending'
  ? html`<div class="empty card"><span class="ic">🔒</span><h3>Opens after approval</h3><p>${e.message}</p></div>` : html`<div class="empty card"><span class="ic">⚠️</span><h3>Couldn't load this</h3><p>${e.message}</p>
  ${retry ? html`<button class="btn" data-retry>Try again</button>` : ''}</div>`;
export const needBatch = () => isAdmin() ? empty('👥', 'No batch yet', 'Create your first class to start adding students and content.', html`<a class="btn" href="${APP}/batches" data-link>Create a class</a>`)
  : isTeacher() ? empty('👥', 'No class yet', 'The academy admin has not given you a class or subject yet. Ask them to assign you as a subject teacher.')
  : empty('🏫', 'Join a class to begin', 'Choose your class and send a request. Your lessons, homework and tests open here as soon as the academy approves it.',
    html`<a class="btn" href="${APP}/classes" data-link>✋ Choose a class</a>`);

let current = 0;
export async function route() {
  const root = $('#root');
  let path = location.pathname.replace(/\/+$/, '');
  if (!path.startsWith(APP)) return;
  path = path.slice(APP.length) || '/home';
  if (path === '/' || path === '') path = '/home';
  const signedIn = !!session.get()?.refresh_token;
  if (!signedIn && !PUBLIC.has(path)) { location.href = '/?next=' + encodeURIComponent(location.pathname + location.search); return; }

  if (signedIn && state.user?.must_change_password) { renderPasswordGate(); return; } // v2.1
  // v2.1: About & Credits can be hidden for this person by the main admin
  if (signedIn && path === '/about' && state.user?.show_credits === false) { history.replaceState(null, '', APP + '/home'); path = '/home'; }
  if (path === '/more') { renderMore(); return; }
  const m = match(path);
  if (!$('.shell') || !signedIn || $('.shell').dataset.u !== String(state.user?.id) || root.dataset.path?.split('/')[1] !== path.split('/')[1]) {
    if (signedIn) { mount(root, shell()); $('.shell').dataset.u = String(state.user?.id); }
    else mount(root, html`<div class="main"><header class="topbar" id="topbar"></header><main class="content" id="page"></main></div>`);
  }
  root.dataset.path = path;
  const el = $('#page');
  const id = ++current;
  if (!m) { header({ title: 'Page not found' }); mount(el, empty('🧭', 'Page not found', 'This link does not exist.', html`<a class="btn" href="${APP}/home" data-link>Go home</a>`)); return; }
  mount(el, loading());
  try {
    const mod = await import(`./pages/${m.mod}.js?v=31`);
    if (id !== current) return;
    el.className = 'content enter';
    await mod[m.fn]({ el, params: m.params, query: Object.fromEntries(new URLSearchParams(location.search)), isCurrent: () => id === current });
  } catch (e) {
    if (id !== current) return;
    console.error(e);
    mount(el, errorBox(e));
    $('[data-retry]', el)?.addEventListener('click', route);
  }
  window.scrollTo({ top: 0 });
}

/** v2.1: after signing in with a temporary password from the academy, the person chooses their own first. */
function renderPasswordGate() {
  const u = state.user;
  mount($('#root'), html`<div class="landing" style="min-height:100vh;display:flex;align-items:center;justify-content:center;padding:16px">
    <form class="card stack" id="pwgate" style="max-width:420px;width:100%" novalidate>
      <div class="row">${logo(true)}<b>Learn Fast Academy</b></div>
      <h2 style="margin:0">Choose your own password</h2>
      <p class="muted" style="margin:0">Assalam-o-Alaikum ${u.name}! You signed in with a temporary password from the academy.
        Please choose your own password to continue.${u.username ? html` Your username is <b class="mono">${u.username}</b>.` : ''}</p>
      <div class="form-err"></div>
      <label class="field"><span>New password (at least 8 characters)</span><input class="input" type="password" name="new_password" minlength="8" required autocomplete="new-password"></label>
      <label class="field"><span>Type it again</span><input class="input" type="password" name="again" minlength="8" required autocomplete="new-password"></label>
      <button class="btn">Save and continue</button>
      <a href="#" data-logout class="small muted" style="text-align:center">Sign out</a>
    </form></div>`);
  const f = $('#pwgate');
  f.addEventListener('submit', async (e) => {
    e.preventDefault(); $('.form-err', f).innerHTML = '';
    if (f.new_password.value.length < 8) { $('.form-err', f).textContent = 'Use at least 8 characters.'; return; }
    if (f.new_password.value !== f.again.value) { $('.form-err', f).textContent = 'The two passwords are different.'; return; }
    try {
      await post('/me/password', { new_password: f.new_password.value, refresh_token: session.get()?.refresh_token });
      state.user.must_change_password = false;
      await loadSession(true); toast('Password saved. Welcome!'); route();
    } catch (err) { $('.form-err', f).textContent = err.message; }
  });
}

function renderMore() {
  mount($('#root'), shell());
  $('.shell').dataset.u = String(state.user?.id);
  $('#root').dataset.path = '/more';
  header({ title: state.user?.name || 'More', sub: roleLabel(state.user) + (state.user?.phone ? ' · ' + state.user.phone : '') });
  const item = ([k, ic, label]) => html`<a class="li" href="${APP}/${k}" data-link><span class="bub sm royal">${ic}</span><span class="grow t">${label}</span>›</a>`;
  mount($('#page'), html`${menuGroups().map(([title, links]) => html`<div class="sec">${title}</div><div class="card flush">${links.map(item)}</div>`)}
    <div class="sec">App</div><div class="card flush">${visibleAppLinks().map(item)}
    <a class="li" href="#" data-logout><span class="bub sm rose">🚪</span><span class="grow t">Log out</span></a></div>`);
}

// ------------------------------------------------------------------ global events
document.addEventListener('click', async (e) => {
  const a = e.target.closest('a[data-link]');
  if (a && !e.metaKey && !e.ctrlKey && !e.shiftKey && a.target !== '_blank') { e.preventDefault(); nav(a.getAttribute('href')); return; }
  if (e.target.closest('[data-logout]')) {
    e.preventDefault();
    await signOut(); localStorage.removeItem('lfa.batch'); location.href = '/?msg=' + encodeURIComponent('You have been logged out.');
    return;
  }
  if (e.target.closest('[data-sync]')) { e.preventDefault(); await loadSession(true); toast('Everything is up to date'); route(); }
});
window.addEventListener('popstate', route);
matchMedia('(prefers-color-scheme: dark)').addEventListener?.('change', applyTheme);

export async function loadSession(force = false) {
  if (!session.get()?.refresh_token) return;
  try {
    const me = await get('/me');
    state.user = me; session.setUser(me);
    if (me.must_change_password) { state.batches = []; return; } // v2.1: the password screen comes first
    const [batches, inbox] = await Promise.all([get('/batches'), get('/notifications', { limit: 1 }).catch(() => ({ unread: 0 }))]);
    state.batches = batches;
    state.unread = inbox.unread || 0;
  } catch (e) {
    if (e.code === 'password_change_required') { if (state.user) state.user.must_change_password = true; return; }
    if (e.status === 403) { await signOut(); location.href = '/?msg=' + encodeURIComponent(e.message); return; }
    if (!force) toast(e.message, true);
  }
}

(async () => {
  await loadSession();
  route();
})();
