// Learn Fast Academy web — shared core: safe HTML, API client, session, UI helpers.
export const API = '/api';
export const APP = '/app';
export const VERSION = '1.4';

// ------------------------------------------------------------------ safe HTML
// Everything interpolated into html`` is escaped unless wrapped in raw(). Arrays are joined.
const ESC = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' };
export const esc = (v) => String(v ?? '').replace(/[&<>"']/g, (c) => ESC[c]);
class Raw { constructor(s) { this.s = s; } toString() { return this.s; } }
export const raw = (s) => new Raw(String(s ?? ''));
const part = (v) => v instanceof Raw ? v.s : Array.isArray(v) ? v.map(part).join('') : (v === false || v == null) ? '' : esc(v);
export function html(strings, ...vals) {
  let out = strings[0];
  vals.forEach((v, i) => { out += part(v) + strings[i + 1]; });
  return new Raw(out);
}
export const $ = (sel, root = document) => root.querySelector(sel);
export const $$ = (sel, root = document) => [...root.querySelectorAll(sel)];
export function mount(el, content) { el.innerHTML = String(content); return el; }

// ------------------------------------------------------------------ session
const KEY = 'lfa.session';
export const session = {
  get() { try { return JSON.parse(localStorage.getItem(KEY)) || null; } catch { return null; } },
  save(tokens) {
    const cur = session.get() || {};
    localStorage.setItem(KEY, JSON.stringify({ ...cur, ...tokens }));
  },
  user() { return session.get()?.user || null; },
  setUser(user) { const s = session.get(); if (s) { s.user = { ...s.user, ...user }; localStorage.setItem(KEY, JSON.stringify(s)); } },
  clear() { localStorage.removeItem(KEY); },
};

export class ApiError extends Error {
  constructor(status, code, message, fields = {}) { super(message); this.status = status; this.code = code; this.fields = fields; }
}

let refreshing = null;
async function refreshTokens() {
  const s = session.get();
  if (!s?.refresh_token) throw new ApiError(401, 'unauthenticated', 'Please sign in again.');
  refreshing ??= fetch(API + '/auth/refresh', {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ refresh_token: s.refresh_token }),
  }).then(async (r) => {
    const j = await r.json().catch(() => ({}));
    if (!r.ok) throw new ApiError(r.status, j.error?.code, j.error?.message || 'Please sign in again.');
    session.save({ access_token: j.access_token, refresh_token: j.refresh_token, user: j.user ?? s.user });
  }).finally(() => { refreshing = null; });
  return refreshing;
}

/** api('GET', '/batches') — JSON in/out, bearer token, one automatic refresh on 401. */
export async function api(method, path, body, opts = {}) {
  const doFetch = () => {
    const s = session.get();
    const headers = { Accept: 'application/json' };
    if (s?.access_token) headers.Authorization = 'Bearer ' + s.access_token;
    let payload = body;
    if (body !== undefined && !(body instanceof FormData) && !(body instanceof Blob)) {
      headers['Content-Type'] = 'application/json'; payload = JSON.stringify(body);
    }
    return fetch(API + path, { method, headers, body: payload, signal: opts.signal });
  };
  let r;
  try { r = await doFetch(); } catch (e) {
    if (e.name === 'AbortError') throw e;
    throw new ApiError(0, 'offline', "Can't reach learnfastacademy.site. Check your internet connection.");
  }
  if (r.status === 401 && session.get()?.refresh_token && !path.startsWith('/auth/')) {
    try { await refreshTokens(); r = await doFetch(); } catch (e) { signedOut(e.message); throw e; }
  }
  if (r.status === 204) return null;
  if (opts.raw) { if (!r.ok) throw new ApiError(r.status, 'error', 'Download failed.'); return r; }
  const j = await r.json().catch(() => null);
  if (!r.ok) {
    const e = j?.error || {};
    if (r.status === 401 && !path.startsWith('/auth/')) signedOut(e.message);
    throw new ApiError(r.status, e.code || 'error', e.message || `Something went wrong (${r.status}).`, e.fields || {});
  }
  return j;
}
export const get = (p, q) => api('GET', p + qs(q));
export const post = (p, b) => api('POST', p, b ?? {});
export const put = (p, b) => api('PUT', p, b ?? {});
export const patch = (p, b) => api('PATCH', p, b ?? {});
export const del = (p) => api('DELETE', p);
export function qs(q) {
  if (!q) return '';
  const e = Object.entries(q).filter(([, v]) => v !== undefined && v !== null && v !== '');
  return e.length ? '?' + new URLSearchParams(e).toString() : '';
}

let onSignedOut = null;
export function setSignedOutHandler(fn) { onSignedOut = fn; }
function signedOut(msg) {
  session.clear();
  if (onSignedOut) onSignedOut(msg);
}

export async function signIn(identifier, password) {
  const t = await api('POST', '/auth/login', { identifier: identifier.trim(), password });
  session.save(t);
  return t.user;
}
export async function signOut() {
  const s = session.get();
  if (s?.refresh_token) { try { await api('POST', '/auth/logout', { refresh_token: s.refresh_token }); } catch { /* ignore */ } }
  session.clear();
}

/** Upload one file (≤ 16 MB) or, for big files, through the resumable chunked API. Returns the file record. */
export async function uploadFile(file, purpose, onProgress = () => {}) {
  const mime = file.type || guessMime(file.name);
  if (file.size <= 12 * 1024 * 1024) {
    const fd = new FormData(); fd.append('purpose', purpose); fd.append('file', file, file.name);
    onProgress(0.1);
    const r = await api('POST', '/files', fd);
    onProgress(1); return r;
  }
  const s = await post('/uploads', { purpose, file_name: file.name, mime, total_bytes: file.size });
  const n = Number(s.total_chunks), cb = Number(s.chunk_bytes);
  for (let i = 0; i < n; i++) {
    if (!s.missing_chunks.includes(i)) continue;
    const blob = file.slice(i * cb, Math.min(file.size, (i + 1) * cb));
    for (let attempt = 0; ; attempt++) {
      try { await api('PUT', `/uploads/${s.upload_id}/chunks/${i}`, blob); break; }
      catch (e) { if (attempt >= 3 || e.status >= 400 && e.status < 500) throw e; await sleep(1500 * (attempt + 1)); }
    }
    onProgress((i + 1) / n);
  }
  const done = await post(`/uploads/${s.upload_id}/complete`);
  return done.file ?? done;
}
function guessMime(n) {
  const ext = n.split('.').pop().toLowerCase();
  return { pdf: 'application/pdf', mp4: 'video/mp4', mov: 'video/quicktime', webm: 'video/webm', mkv: 'video/x-matroska',
    jpg: 'image/jpeg', jpeg: 'image/jpeg', png: 'image/png', webp: 'image/webp', csv: 'text/csv', json: 'application/json' }[ext] || 'application/octet-stream';
}
export const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

/** Signed, short-lived URL for streaming a file in <video>/<iframe>. */
export async function fileUrl(fileId, download = false) {
  const r = await get(`/files/${fileId}/url`);
  return r.url + (download ? '&download=1' : '');
}

// ------------------------------------------------------------------ UI helpers
export function toast(msg, isErr = false) {
  let box = $('.toasts');
  if (!box) { box = document.createElement('div'); box.className = 'toasts'; box.setAttribute('role', 'status'); document.body.append(box); }
  const t = document.createElement('div');
  t.className = 'toast' + (isErr ? ' err' : ''); t.textContent = msg;
  box.append(t);
  setTimeout(() => { t.style.transition = 'opacity .3s'; t.style.opacity = '0'; setTimeout(() => t.remove(), 300); }, 3600);
}

/** Modal dialog. `body` is html``; returns {el, close}. onSubmit receives FormData; return false to keep open. */
export function modal({ title, body, submit = 'Save', cancel = 'Cancel', wide = false, danger = false, onSubmit, onOpen }) {
  const back = document.createElement('div');
  back.className = 'modal-back';
  back.innerHTML = String(html`<form class="modal ${wide ? 'wide' : ''}" role="dialog" aria-modal="true" aria-label="${title}" novalidate>
      <h3>${title}</h3><div class="mbody stack">${body}</div><div class="merr"></div>
      <div class="foot">${cancel ? html`<button type="button" class="btn ghost" data-x>${cancel}</button>` : ''}
        ${submit ? html`<button class="btn ${danger ? 'danger' : ''}" type="submit">${submit}</button>` : ''}</div></form>`);
  document.body.append(back);
  const form = $('form', back);
  const close = () => { back.remove(); document.removeEventListener('keydown', onKey); };
  const onKey = (e) => { if (e.key === 'Escape') close(); };
  document.addEventListener('keydown', onKey);
  back.addEventListener('mousedown', (e) => { if (e.target === back) close(); });
  $$('[data-x]', back).forEach((b) => b.addEventListener('click', close));
  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    if (!onSubmit) return close();
    const btn = $('button[type=submit]', form); btn.disabled = true;
    $('.merr', form).innerHTML = '';
    $$('.ferr', form).forEach((x) => x.remove());
    try { const keep = await onSubmit(new FormData(form), form); if (keep !== false) close(); }
    catch (err) { showFormError(form, err, '.merr'); }
    finally { btn.disabled = false; }
  });
  setTimeout(() => ($('input:not([type=hidden]),select,textarea', form) || $('button[type=submit]', form))?.focus(), 30);
  onOpen?.(form);
  return { el: form, close };
}
export function confirmBox(title, text, ok = 'Delete', danger = true) {
  return new Promise((resolve) => {
    const m = modal({ title, body: html`<p class="muted">${text}</p>`, submit: ok, danger, onSubmit: () => { resolve(true); } });
    $('[data-x]', m.el)?.addEventListener('click', () => resolve(false));
  });
}

/** Show a server error on a form: field messages under inputs, the rest in a banner. */
export function showFormError(form, err, bannerSel = '.form-err') {
  const fields = err?.fields || {};
  let placed = 0;
  for (const [k, msg] of Object.entries(fields)) {
    const input = form.querySelector(`[name="${CSS.escape(k)}"]`) || form.querySelector(`[data-field="${CSS.escape(k)}"]`);
    if (!input) continue;
    placed++;
    input.classList?.add('err');
    const holder = input.closest('label.field') || input.closest('[data-field]') || input.parentElement;
    const p = document.createElement('div'); p.className = 'ferr'; p.textContent = msg;
    holder.append(p);
  }
  const banner = form.querySelector(bannerSel);
  if (banner) {
    const msg = placed ? 'Please check the highlighted fields.' : (err?.message || 'Something went wrong.');
    banner.innerHTML = String(html`<div class="banner error shake" role="alert">⚠️ <span>${msg}</span></div>`);
  }
}
export function clearFormErrors(form) {
  $$('.ferr', form).forEach((x) => x.remove());
  $$('.err', form).forEach((x) => x.classList.remove('err'));
}
export function formJson(fd, { numbers = [], bools = [], drop = true } = {}) {
  const o = {};
  for (const [k, v] of fd.entries()) {
    if (v instanceof File) continue;
    if (drop && String(v).trim() === '') continue;
    o[k] = numbers.includes(k) ? Number(v) : v;
  }
  bools.forEach((b) => { o[b] = fd.get(b) === 'on' || fd.get(b) === '1'; });
  return o;
}

// ------------------------------------------------------------------ formatting
export const fmtDate = (s, withTime = false) => {
  if (!s) return '';
  const d = new Date(String(s).replace(' ', 'T'));
  if (isNaN(d)) return s;
  return d.toLocaleDateString('en-PK', { day: 'numeric', month: 'short', year: 'numeric' }) +
    (withTime ? ' · ' + d.toLocaleTimeString('en-PK', { hour: 'numeric', minute: '2-digit' }) : '');
};
export const fmtTime = (s) => { const d = new Date(String(s).replace(' ', 'T')); return isNaN(d) ? '' : d.toLocaleTimeString('en-PK', { hour: 'numeric', minute: '2-digit' }); };
export const ago = (s) => {
  const d = new Date(String(s).replace(' ', 'T')); const m = Math.round((Date.now() - d) / 60000);
  if (isNaN(m)) return ''; if (m < 1) return 'just now'; if (m < 60) return `${m} min ago`;
  const h = Math.round(m / 60); if (h < 24) return `${h} h ago`; return fmtDate(s);
};
export const pct = (v) => v == null ? '—' : `${Math.round(v)}%`;
export const size = (b) => !b ? '' : b > 1048576 ? `${(b / 1048576).toFixed(1)} MB` : `${Math.max(1, Math.round(b / 1024))} KB`;
export const dur = (sec) => { sec = Math.max(0, Math.floor(sec || 0)); const h = Math.floor(sec / 3600), m = Math.floor(sec / 60) % 60, s = sec % 60;
  return (h ? h + ':' + String(m).padStart(2, '0') : m) + ':' + String(s).padStart(2, '0'); };
export const toLocalInput = (s) => { if (!s) return ''; const d = new Date(String(s).replace(' ', 'T')); if (isNaN(d)) return '';
  const p = (n) => String(n).padStart(2, '0'); return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}`; };
export const fromLocalInput = (v) => v ? v.replace('T', ' ') + ':00' : null;

export const LOGO = raw(`<svg viewBox="0 0 48 48" aria-hidden="true"><path d="M8 12c5-2 10-2 16 2v24c-6-4-11-4-16-2z" fill="#4F46E5"/><path d="M40 12c-5-2-10-2-16 2v24c6-4 11-4 16-2z" fill="#7C3AED"/><path d="M27 18h8M27 23h8M27 28h6" stroke="#fff" stroke-width="2" stroke-linecap="round"/><path d="M36 3l-5 9h4l-3 8 7-10h-4l3-7z" fill="#F59E0B"/></svg>`);
export const logo = (small = false) => html`<div class="logo ${small ? 'sm' : ''}"><div class="tile">${LOGO}</div></div>`;

export function applyTheme() {
  const t = localStorage.getItem('lfa.theme') || 'system';
  const dark = t === 'dark' || (t === 'system' && matchMedia('(prefers-color-scheme: dark)').matches);
  document.documentElement.dataset.theme = dark ? 'dark' : 'light';
}
applyTheme();
