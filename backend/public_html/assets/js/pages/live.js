// v1.4 live online classes: teachers schedule or start a class, students join the video room.
import { html, mount, $, get, post, patch, del, modal, toast, confirmBox, fmtDate, fmtTime, toLocalInput, fromLocalInput } from '../core.js?v=30';
import { header, state, batch, isTeacher, needBatch, empty, route, nav, can } from '../app.js?v=30';
import { input, onClick, toggle, urlTabs } from './_ui.js?v=30';

const A = '/app';
const when = (l) => {
  const d = new Date(String(l.starts_at).replace(' ', 'T'));
  const today = new Date(); const tmr = new Date(Date.now() + 864e5);
  const day = d.toDateString() === today.toDateString() ? 'Today' : d.toDateString() === tmr.toDateString() ? 'Tomorrow' : fmtDate(l.starts_at);
  return `${day} · ${fmtTime(l.starts_at)} · ${l.duration_min} min`;
};
const badge = (l) => l.status === 'live' ? html`<span class="badge bad live-dot">● LIVE</span>`
  : l.status === 'scheduled' ? html`<span class="badge info">Scheduled</span>`
  : l.status === 'cancelled' ? html`<span class="badge">Cancelled</span>` : html`<span class="badge ok">Ended</span>`;

/**
 * v1.5: with JaaS set up on the server the room opens inside the web app (full screen); otherwise in a new tab.
 * The tab is opened before the request so pop-up blockers allow it, and closed again when the room is embedded.
 */
export async function joinLive(id) {
  let w = null;
  try {
    const r = await post(`/live-classes/${id}/join`);
    if (r.embed) { openRoom(r); return r; }
    w = window.open(r.url, '_blank', 'noopener');
    if (!w) location.href = r.url;
    toast(r.is_moderator ? 'Class room opened in a new tab. Students can join now.' : 'Joining the class in a new tab…');
    return r;
  } catch (e) {
    toast(e.message, true);
    return null;
  }
}

let jitsiLoad = null;
function loadJitsi(src) {
  if (window.JitsiMeetExternalAPI) return Promise.resolve();
  jitsiLoad ??= new Promise((ok, fail) => {
    const s = document.createElement('script'); s.src = src; s.async = true;
    s.onload = ok; s.onerror = () => { jitsiLoad = null; fail(new Error('Could not load the class room. Check your internet and try again.')); };
    document.head.append(s);
  });
  return jitsiLoad;
}

/** Full-screen class room inside the web app (JaaS). */
async function openRoom(r) {
  const e = r.embed;
  const ov = document.createElement('div');
  ov.className = 'meet-overlay';
  ov.innerHTML = String(html`<div class="meet-bar"><span class="live-dot" style="color:#f87171">●</span><span class="t">${r.live_class?.title || 'Live class'}</span>
    <a class="btn ghost sm" style="color:#fff" href="${e.url}" target="_blank" rel="noopener" title="Open in a new tab">↗</a>
    <button class="btn danger sm" data-leave>Leave</button></div><div class="meet-frame" id="meetFrame">
    <div class="meet-wait"><div class="spin"></div><div>Opening the class room…</div>
      <div class="small" data-slow hidden>Taking long? <a href="${e.url}" target="_blank" rel="noopener">Open the class in a new tab</a></div></div></div>`);
  document.body.append(ov);
  document.body.style.overflow = 'hidden';
  let api = null;
  const slow = setTimeout(() => { const s = ov.querySelector('[data-slow]'); if (s) s.hidden = false; }, 15000);
  const close = () => { clearTimeout(slow); try { api?.dispose(); } catch { /* ignore */ } ov.remove(); document.body.style.overflow = ''; route(); };
  ov.querySelector('[data-leave]').addEventListener('click', () => { if (api) api.executeCommand('hangup'); close(); });
  try {
    await loadJitsi(e.script_url);
    api = new window.JitsiMeetExternalAPI(e.domain, {
      roomName: e.room, jwt: e.jwt, parentNode: ov.querySelector('#meetFrame'), width: '100%', height: '100%',
      userInfo: { displayName: e.display_name },
      configOverwrite: { subject: e.subject, prejoinConfig: { enabled: true }, disableDeepLinking: true, startWithAudioMuted: !e.is_moderator },
      interfaceConfigOverwrite: { MOBILE_APP_PROMO: false, SHOW_JITSI_WATERMARK: false },
    });
    api.addListener('readyToClose', close);
    api.addListener('videoConferenceJoined', () => clearTimeout(slow));
    toast(e.is_moderator ? 'Your class room is open. Students can join now.' : 'Joining the class…');
  } catch (err) {
    close(); toast(err.message, true);
  }
}

export function liveCard(l) {
  if (!l) return '';
  const live = l.status === 'live';
  return html`<div class="card live-card ${live ? 'is-live' : ''}">
    <div class="row"><div class="bub ${live ? 'rose' : 'royal'}">🎥</div>
      <div class="grow"><div class="small ${live ? '' : 'muted'}">${live ? '🔴 Live class now' : 'Next live online class'}</div>
        <a class="t" href="${A}/live/${l.id}" data-link style="color:inherit">${l.title}</a>
        <div class="small muted">${when(l)}${l.batch_name ? ' · ' + l.batch_name : ''}</div></div>
      ${l.can_join ? html`<button class="btn ${live ? 'danger' : ''}" data-join="${l.id}">${isTeacher() && !live ? 'Start' : 'Join'} ▶</button>`
        : html`<a class="btn tonal sm" href="${A}/live" data-link>All classes</a>`}</div></div>`;
}
export function wireJoin(root) { onClick(root, '[data-join]', (d) => joinLive(d.join).then((r) => r && isTeacher() && route())); }

export async function live({ el, query }) {
  const b = batch();
  const tab = query.tab === 'past' ? 'past' : 'upcoming';
  header({ title: 'Live classes', sub: 'Online video classes', batchPicker: true,
    actions: isTeacher() && b && can('teacher.live_classes') ? html`<button class="btn tonal sm" id="new">＋ Schedule</button><button class="btn sm" id="now">● Go live now</button>` : '' });
  if (!b) { mount(el, needBatch()); return; }
  if (isTeacher()) {
    $('#new')?.addEventListener('click', () => editor(b));
    $('#now')?.addEventListener('click', () => editor(b, null, true));
  }
  let list;
  try { list = await get('/live-classes', { batch_id: b.id, scope: tab }); }
  catch (e) { mount(el, empty('🔒', e.message)); return; }
  const off = isTeacher() && state.user?.settings?.live_classes_enabled === false;
  mount(el, html`${off ? html`<div class="banner error" style="margin-bottom:12px">⚠️ <span>Live classes are turned off for students in the admin's access rules. Students cannot see or join them.</span></div>` : ''}
    ${urlTabs([['upcoming', 'Live & upcoming'], ['past', 'Past classes']], tab)}
    ${list.length ? html`<div class="stack">${list.map((l) => html`<div class="card">
      <div class="row" style="align-items:flex-start"><div class="bub ${l.status === 'live' ? 'rose' : tab === 'past' ? 'mint' : 'royal'}">🎥</div>
        <div class="grow"><div class="spread"><a class="t" href="${A}/live/${l.id}" data-link style="color:inherit">${l.title}</a>${badge(l)}</div>
          <div class="small muted">${when(l)} · ${l.teacher_name}</div>
          ${l.description ? html`<div class="small" style="margin-top:6px">${l.description}</div>` : ''}
          <div class="row" style="justify-content:flex-end;margin-top:8px;flex-wrap:wrap">
            ${isTeacher() && l.joined_count != null ? html`<span class="small muted grow">👥 ${l.joined_count} joined</span>` : ''}
            ${!isTeacher() && l.i_joined ? html`<span class="small muted grow">✓ You attended</span>` : ''}
            <a class="btn ghost sm" href="${A}/live/${l.id}" data-link>Details</a>
            ${l.can_join ? html`<button class="btn sm ${l.status === 'live' ? 'danger' : ''}" data-join="${l.id}">${isTeacher() && l.status !== 'live' ? 'Start class' : 'Join'} ▶</button>` : ''}
          </div></div></div></div>`)}</div>`
    : empty('🎥', tab === 'past' ? 'No past classes' : 'No live classes planned',
      isTeacher() ? 'Schedule a class or go live now; students get a notice and a Join button.' : 'When your teacher starts an online class, a Join button appears here and on your home page.')}
    ${tab === 'upcoming' ? help() : ''}`);
  wireJoin(el);
}

const help = () => html`<details class="card" style="margin-top:14px"><summary class="t" style="cursor:pointer">How live classes work</summary>
  <ul class="small" style="line-height:1.7;margin:10px 0 0;padding-left:20px">
    ${isTeacher() ? html`<li>Press <b>Go live now</b> or <b>Start class</b>. The video room opens in a new tab (or the Jitsi Meet app on phones).</li>
      <li>The first time, Jitsi may ask the teacher to sign in with Google, GitHub or Facebook to open the room. This is free.</li>
      <li>Students in the batch see a red <b>Join</b> button. Who joined is recorded on the class page.</li>
      <li>Press <b>End class</b> when you finish. Forgotten classes end automatically an hour after their planned end.</li>`
    : html`<li>Press <b>Join</b> when your teacher has started the class. It opens in a new tab or the Jitsi Meet app.</li>
      <li>Allow the camera and microphone when the browser asks. Use headphones for the best sound.</li>
      <li>Your name and roll number are filled in for you, so your teacher knows you attended.</li>`}
  </ul></details>`;

export async function liveClass({ el, params }) {
  header({ title: 'Live class', back: '/live' });
  const l = await get(`/live-classes/${params.id}`);
  header({ title: l.title, sub: `${l.batch_name} · ${l.teacher_name}`, back: '/live',
    actions: l.can_manage && ['scheduled', 'live'].includes(l.status) ? html`<button class="btn tonal sm" id="edit">Edit</button>` : '' });
  const live = l.status === 'live';
  mount(el, html`<div class="card"><div class="row"><div class="bub ${live ? 'rose' : 'royal'}">🎥</div>
      <div class="grow"><div class="t">${when(l)}</div><div class="small muted">${l.started_at ? 'Started ' + fmtTime(l.started_at) : ''}${l.ended_at ? ' · ended ' + fmtTime(l.ended_at) : ''}</div></div>${badge(l)}</div>
    ${l.description ? html`<p style="margin:12px 0 0">${l.description}</p>` : ''}
    <div class="row" style="justify-content:flex-end;margin-top:14px;flex-wrap:wrap">
      ${l.can_manage && ['scheduled', 'live'].includes(l.status) ? html`<button class="btn ghost sm" id="end" style="color:var(--error)">${live ? '■ End class' : 'Cancel class'}</button>` : ''}
      ${l.can_manage ? html`<button class="btn ghost sm" id="delete">Delete</button>` : ''}
      ${l.can_join ? html`<button class="btn ${live ? 'danger' : ''}" data-join="${l.id}">${l.can_manage && !live ? 'Start class' : live && l.can_manage ? 'Open room' : 'Join'} ▶</button>` : ''}
    </div></div>
    ${!l.can_join && l.status === 'scheduled' && !l.can_manage ? html`<div class="banner info" style="margin-top:12px">⏳ <span>The Join button appears here when your teacher starts the class.</span></div>` : ''}
    ${l.attendees ? html`<div class="sec">Joined (${l.attendees.length})</div>
      <div class="card flush">${l.attendees.length ? l.attendees.filter((a) => a.role === 'student').concat(l.attendees.filter((a) => a.role !== 'student')).map((a) => html`<div class="li"><div class="bub sm mint">✓</div>
        <div class="grow"><div class="t">${a.name}${a.roll_no ? html` <span class="small muted">${a.roll_no}</span>` : ''}</div><div class="s">Joined ${fmtTime(a.first_joined_at)}${a.joins > 1 ? ` · ${a.joins} times` : ''}</div></div></div>`)
        : html`<div class="li s">No one has joined yet.</div>`}</div>
      ${l.absent.length ? html`<div class="sec">Not joined (${l.absent.length})</div><div class="card flush">${l.absent.map((s) => html`<div class="li"><div class="bub sm rose">–</div><div class="grow t">${s.name}${s.roll_no ? html` <span class="small muted">${s.roll_no}</span>` : ''}</div></div>`)}</div>` : ''}` : ''}`);
  wireJoin(el);
  $('#edit')?.addEventListener('click', () => editor(null, l));
  $('#end', el)?.addEventListener('click', async () => {
    if (!(await confirmBox(live ? 'End this class?' : 'Cancel this class?', live ? 'Students can no longer join from the app. Close the video tab too.' : 'Students will see it as cancelled.', live ? 'End class' : 'Cancel class'))) return;
    await post(`/live-classes/${l.id}/end`); toast(live ? 'Class ended' : 'Class cancelled'); route();
  });
  $('#delete', el)?.addEventListener('click', async () => {
    if (!(await confirmBox('Delete this class?', 'Its attendance record is deleted too.'))) return;
    await del(`/live-classes/${l.id}`); toast('Deleted'); nav('/live', true);
  });
}

function editor(b, l = null, now = false) {
  const soon = new Date(Date.now() + 36e5); soon.setMinutes(0, 0, 0);
  modal({ title: l ? 'Edit live class' : now ? 'Go live now' : 'Schedule a live class', submit: l ? 'Save' : now ? 'Start & open room' : 'Schedule',
    body: html`${!l ? html`<div class="small muted">Batch: <b>${b.name}</b></div>` : ''}
      ${input('title', 'Topic', l?.title || '', { required: true, ph: 'e.g. Chapter 3 — Forces revision' })}
      ${input('description', 'Notes for students (optional)', l?.description || '', { textarea: true, rows: 2 })}
      ${now ? '' : html`<div class="form-grid">${input('starts_at', 'Date & time', toLocalInput(l?.starts_at) || toLocalInput(soon.toISOString().replace('T', ' ')), { type: 'datetime-local', required: true })}
        ${input('duration_min', 'Duration', String(l?.duration_min || 60), { options: [['30', '30 min'], ['45', '45 min'], ['60', '1 hour'], ['90', '1½ hours'], ['120', '2 hours']] })}</div>`}
      ${now ? input('duration_min', 'Duration', '60', { options: [['30', '30 min'], ['45', '45 min'], ['60', '1 hour'], ['90', '1½ hours'], ['120', '2 hours']] }) : ''}
      ${!l ? toggle('post_notice', 'Post a notice to the batch', true, 'Students also get it in the app’s notices.') : ''}`,
    onSubmit: async (fd) => {
      const body = { title: fd.get('title'), description: fd.get('description') || null, duration_min: Number(fd.get('duration_min')) };
      if (!now) body.starts_at = fromLocalInput(fd.get('starts_at'));
      if (l) { await patch(`/live-classes/${l.id}`, body); toast('Saved'); route(); return; }
      body.batch_id = b.id; body.post_notice = fd.get('post_notice') === 'on'; body.start_now = now;
      if (now) {
        const w = window.open('', '_blank');
        try {
          const c = await post('/live-classes', body);
          const j = await post(`/live-classes/${c.id}/join`);
          if (w) { w.opener = null; w.location.href = j.url; } else location.href = j.url;
          toast('You are live! Students can join now.'); nav(`/live/${c.id}`);
        } catch (e) { w?.close(); throw e; }
        return;
      }
      await post('/live-classes', body); toast('Class scheduled'); route();
    } });
}
