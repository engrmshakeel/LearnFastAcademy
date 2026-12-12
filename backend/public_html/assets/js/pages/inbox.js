// v1.6 notification inbox: approvals, rejections, live classes, requests and new sign-ups (for admins).
import { html, mount, get, post, ago, toast } from '../core.js?v=20';
import { header, empty, state, nav, route } from '../app.js?v=20';
import { onClick } from './_ui.js?v=20';

const ICON = { enrollment_approved: '✅', enrollment_rejected: '⚠️', course_enrolled: '🎓', enrollment_request: '✋', class_join_request: '🏫',
  live_class: '🎥', teacher_request: '🧑‍🏫', teacher_request_approved: '✅', teacher_request_rejected: '⚠️', new_student: '🎓', new_teacher: '🧑‍🏫',
  account_approved: '👋' };

/** /app/notifications */
export async function inbox({ el }) {
  header({ title: 'Notifications', sub: 'Approvals, classes, requests and updates', actions: html`<button class="btn tonal sm" id="readAll">Mark all read</button>` });
  const r = await get('/notifications', { limit: 100 });
  mount(el, r.items.length ? html`<div class="card flush">${r.items.map((n) => html`<a class="li ${n.read ? '' : 'unread'}" href="#" data-open="${n.id}">
      <span class="bub sm ${n.read ? 'royal' : 'sunset'}">${ICON[n.kind] || '🔔'}</span>
      <span class="grow"><span class="t">${n.title}</span>${n.body ? html`<br><span class="small muted">${n.body}</span>` : ''}<br><span class="small muted">${ago(n.created_at)}</span></span>
      ${n.read ? '' : html`<span class="badge warn">New</span>`}</a>`)}</div>`
    : empty('🔔', 'No notifications yet', 'Approvals, live classes and other updates will appear here.'));
  document.getElementById('readAll')?.addEventListener('click', async () => {
    const x = await post('/notifications/read', {}); state.unread = x.unread; toast('All marked as read'); route();
  });
  onClick(el, '[data-open]', async (d) => {
    const n = r.items.find((x) => String(x.id) === d.open);
    if (!n.read) { const x = await post('/notifications/read', { ids: [n.id] }); state.unread = x.unread; }
    if (n.link && n.link.startsWith('/app/')) nav(n.link.slice(4)); else route();
  });
}
