// v2.0 Education updates: headlines from English and Urdu news feeds (jobs, admissions, tests, scholarships, results,
// education policy, tech). Review is mandatory: students see only what an admin approved. Tapping opens the source website.
import { html, mount, $, get, post, patch, put, del, toast, fmtDate, ago, confirmBox, modal } from '../core.js?v=29';
import { header, empty, route, nav, isAdmin, can } from '../app.js?v=29';
import { onClick, input } from './_ui.js?v=29';

const A = '/app';
const canReview = () => isAdmin() && can('news.manage');
const when = (i) => i.published_at ? ago(i.published_at) : ago(i.created_at);
const LANGS = [['', 'All'], ['en', 'English'], ['ur', 'اردو']];
const qs = (o) => new URLSearchParams(Object.entries(o).filter(([, v]) => v)).toString();

const card = (i, admin = false) => html`<div class="card edu-card" data-id="${i.id}">
  ${admin ? html`<label class="edu-check"><input type="checkbox" data-pick="${i.id}" aria-label="Select"></label>` : ''}
  ${i.image_url ? html`<img class="edu-img" src="${i.image_url}" alt="" loading="lazy" referrerpolicy="no-referrer" onerror="this.remove()">` : ''}
  <div class="grow" style="min-width:0">
    <div class="small muted">${i.is_pinned ? '📌 ' : ''}<span class="badge info">${i.category_label}</span> · ${i.source_name || ''} · ${when(i)}</div>
    <a class="t edu-title" href="${i.url}" target="_blank" rel="noopener nofollow" dir="auto" lang="${i.lang}">${i.title}</a>
    ${i.summary ? html`<div class="small" dir="auto" lang="${i.lang}" style="margin-top:4px">${i.summary}</div>` : ''}
    ${admin ? html`<div class="row wrap" style="margin-top:8px">
      ${i.status === 'pending' ? html`<select class="input sm" data-cat="${i.id}" aria-label="Category" style="max-width:170px">${state.cats.map((c) => html`<option value="${c.key}" ${c.key === i.category ? 'selected' : ''}>${c.label}</option>`)}</select>
        <button class="btn sm" data-ok="${i.id}">✓ Approve</button><button class="btn ghost sm" data-no="${i.id}" style="color:var(--error)">Reject</button>`
        : i.status === 'approved' ? html`<button class="btn ghost sm" data-pin="${i.id}">${i.is_pinned ? 'Unpin' : '📌 Pin'}</button><button class="btn ghost sm" data-no="${i.id}" style="color:var(--error)">Remove</button>`
        : html`<button class="btn ghost sm" data-ok="${i.id}">Approve after all</button>`}
      <a class="btn ghost sm" href="${i.url}" target="_blank" rel="noopener nofollow">Open ↗</a></div>` : ''}
  </div></div>`;
const state = { cats: [] };

/** News → "Education updates" tab (inside pages/news.js). */
export async function eduList(el, query) {
  const cat = query.category || '', lang = query.lang || '', q = query.q || '';
  const r = await get('/edu-news', { category: cat, lang, q, page: query.page || 1 });
  state.cats = r.categories;
  const link = (o) => `${A}/news?${qs({ tab: 'edu', category: cat, lang, q, ...o })}`;
  mount(el, html`${canReview() ? html`<div class="row wrap" style="margin-bottom:10px"><a class="btn tonal sm" href="${A}/news/review" data-link>🗂 Review queue</a>
      <a class="btn ghost sm" href="${A}/news/sources" data-link>⚙ Sources</a></div>` : ''}
    <form class="row wrap" id="eduq" style="margin-bottom:10px"><input class="input grow" type="search" name="q" value="${q}" placeholder="Search jobs, admissions, tests…" aria-label="Search education updates"><button class="btn tonal">Search</button></form>
    <div class="chips" style="margin-bottom:6px"><a class="chip ${!cat ? 'on' : ''}" href="${link({ category: '' })}" data-link>All</a>
      ${r.categories.map((c) => html`<a class="chip ${c.key === cat ? 'on' : ''}" href="${link({ category: c.key })}" data-link>${c.label}</a>`)}</div>
    <div class="chips" style="margin-bottom:12px">${LANGS.map(([k, l]) => html`<a class="chip ${k === lang ? 'on' : ''}" href="${link({ lang: k })}" data-link>${l}</a>`)}</div>
    ${r.items.length ? html`<div class="stack">${r.items.map((i) => card(i))}</div>
      ${r.has_more ? html`<div style="text-align:center;margin-top:12px"><a class="btn tonal" href="${link({ page: String(r.page + 1) })}" data-link>More</a></div>` : ''}
      <p class="small muted" style="margin-top:12px">Headlines from news websites, checked by the academy. Tap one to read the full story on its website.</p>`
      : empty('🗞', 'No education updates yet', cat || lang || q ? 'Try another category, language or search.' : 'Approved news about jobs, admissions, tests and scholarships will appear here.')}`);
  $('#eduq', el).addEventListener('submit', (e) => { e.preventDefault(); nav(link({ q: e.target.q.value.trim(), page: '' }).replace(A, '')); });
}

/** /app/news/review — the admin approves or rejects collected headlines. */
export async function eduReview({ el, query }) {
  header({ title: 'Review education updates', sub: 'Only approved items are shown to students and teachers', back: '/news?tab=edu',
    actions: html`<a class="btn ghost sm" href="${A}/news/sources" data-link style="color:#fff">⚙ Sources</a>` });
  if (!canReview()) { mount(el, empty('🔒', 'Not allowed', 'You need the "Post News" permission.')); return; }
  const status = ['pending', 'approved', 'rejected'].includes(query.status) ? query.status : 'pending';
  const r = await get('/admin/edu-news', { status, category: query.category || '', lang: query.lang || '', q: query.q || '' });
  state.cats = r.categories;
  const c = r.counts;
  mount(el, html`<nav class="tabs" style="margin-bottom:6px">${[['pending', `Waiting (${c.pending})`], ['approved', `Approved (${c.approved})`], ['rejected', `Rejected (${c.rejected})`]]
      .map(([k, l]) => html`<a href="${A}/news/review?status=${k}" data-link class="${k === status ? 'on' : ''}">${l}</a>`)}</nav>
    <div class="row wrap" style="margin:10px 0">
      ${status === 'pending' && r.items.length ? html`<label class="check"><input type="checkbox" id="all"> Select all</label>
        <button class="btn sm" id="okSel">✓ Approve selected</button><button class="btn ghost sm" id="noSel" style="color:var(--error)">Reject selected</button>` : ''}
      <button class="btn tonal sm" id="fetch">⟳ Check sources now</button>
      ${status !== 'pending' && c[status] ? html`<button class="btn ghost sm" id="clear" style="color:var(--error)">🗑 Delete all ${status} (${c[status]})…</button>` : ''}
      <span class="small muted grow" id="fst"></span></div>
    <p class="small muted" style="margin:0 0 10px">${autoLine(r)}${status === 'approved' ? html` · ${keepLine(r.keep_approved_days)} · <a href="${A}/news/sources#cleanup" data-link>Change</a>` : ''}${status === 'rejected' ? ' · Rejected items are deleted automatically after 30 days.' : ''}</p>
    ${r.items.length ? html`<div class="stack">${r.items.map((i) => card(i, true))}</div>`
      : empty(status === 'pending' ? '✅' : '🗂', status === 'pending' ? 'Nothing waiting' : 'Nothing here', status === 'pending' ? `New headlines are collected automatically every ${r.auto_check_minutes || 30} minutes. Use "Check sources now" to look straight away.` : '')}`);
  const picked = () => [...el.querySelectorAll('[data-pick]:checked')].map((x) => Number(x.dataset.pick));
  const cats = (ids) => Object.fromEntries(ids.map((id) => [id, el.querySelector(`[data-cat="${id}"]`)?.value]).filter(([, v]) => v));
  const decide = async (approve, reject) => {
    if (!approve.length && !reject.length) { toast('Select items first', true); return; }
    const res = await post('/admin/edu-news/decide', { approve, reject, categories: cats([...approve, ...reject]) });
    toast(`${res.approved} approved, ${res.rejected} rejected${res.approved ? ' — everyone sees an in-app notification' : ''}`); route();
  };
  $('#all', el)?.addEventListener('change', (e) => el.querySelectorAll('[data-pick]').forEach((x) => { x.checked = e.target.checked; }));
  $('#okSel', el)?.addEventListener('click', () => decide(picked(), []));
  $('#noSel', el)?.addEventListener('click', () => decide([], picked()));
  onClick(el, '[data-ok]', (d) => decide([Number(d.ok)], []));
  onClick(el, '[data-no]', (d) => decide([], [Number(d.no)]));
  onClick(el, '[data-pin]', async (d) => { const i = r.items.find((x) => String(x.id) === d.pin); await patch(`/admin/edu-news/${i.id}`, { is_pinned: !i.is_pinned }); route(); });
  $('#clear', el)?.addEventListener('click', () => clearAll(status, c));
  $('#fetch', el).addEventListener('click', async (e) => {
    e.target.disabled = true; $('#fst', el).textContent = 'Reading the news sources… (up to a minute)';
    try { const f = await post('/admin/edu-fetch', {}); toast(`${f.new} new item(s) from ${f.sources} source(s)${f.errors.length ? ` · ${f.errors.length} source(s) had a problem` : ''}`); route(); }
    catch (err) { toast(err.message, true); e.target.disabled = false; $('#fst', el).textContent = ''; }
  });
}

// v2.3 automatic collection and clean-up
const autoLine = (r) => `Checked automatically every ${r.auto_check_minutes || 30} minutes${r.last_check_at ? ` · last check ${ago(r.last_check_at)}` : ''}`;
const keepLabel = (d) => (d === 0 ? 'Keep them (never delete)' : d === 7 ? '7 days (1 week)' : d === 365 ? '365 days (1 year)' : `${d} days`);
const keepLine = (d) => (d === 0 ? 'Approved updates are kept until you delete them' : `Approved updates are deleted automatically ${d} days after approval (pinned ones stay)`);

/** v2.3 "Delete all approved / rejected": typed confirmation; the links are remembered so they are not collected again. */
function clearAll(status, c) {
  const pinned = status === 'approved' ? c.approved_pinned || 0 : 0;
  modal({ title: `Delete all ${status} updates?`, submit: 'Delete', danger: true,
    body: html`<p>This removes <b>${status === 'approved' ? c.approved - pinned : c[status]}</b> ${status} item(s)${status === 'approved' ? ' from News for everyone' : ''}. It cannot be undone.
        The same headlines will not be collected again.</p>
      ${pinned ? html`<label class="check"><input type="checkbox" name="include_pinned"> Also delete the ${pinned} pinned item(s)</label>` : ''}
      <label class="field"><span>Type <b>DELETE</b> to confirm</span><input class="input" name="confirm" autocomplete="off" required pattern="DELETE"></label>`,
    onSubmit: async (fd) => {
      const res = await post('/admin/edu-news/clear', { status, confirm: fd.get('confirm'), include_pinned: fd.get('include_pinned') === 'on' });
      toast(`${res.deleted} ${status} item(s) deleted`); route();
    } });
}

/** /app/news/sources — news feeds, Google News searches and blocked words. */
export async function eduSources({ el }) {
  header({ title: 'Education update sources', sub: 'English and Urdu news feeds, read every 30 minutes', back: '/news/review' });
  if (!canReview()) { mount(el, empty('🔒', 'Not allowed', 'You need the "Post News" permission.')); return; }
  const r = await get('/admin/edu-sources');
  const catName = (k) => r.categories.find((c) => c.key === k)?.label || 'Automatic';
  mount(el, html`<div class="row wrap" style="margin-bottom:12px"><button class="btn" id="addS">＋ Add a source</button><span class="small muted">${autoLine(r)}</span></div>
    <div class="card flush">${r.sources.map((s) => html`<div class="li" style="align-items:flex-start">
      <div class="bub sm ${s.is_active ? (s.last_status?.startsWith('error') ? 'rose' : 'mint') : ''}">${s.lang === 'ur' ? 'اردو' : 'EN'}</div>
      <div class="grow" style="min-width:0"><div class="t" dir="auto">${s.name}${s.is_active ? '' : html` <span class="badge">Off</span>`}</div>
        <div class="s">${s.is_google ? 'Google News search' : 'News feed'} · ${catName(s.category)}${s.education_only ? ' · education stories only' : ''}${s.pending ? ` · ${s.pending} waiting` : ''}</div>
        <div class="s ellipsis">${s.last_fetched_at ? `Last read ${ago(s.last_fetched_at)}: ${s.last_status} · ${s.last_new} new` : 'Not read yet'}</div></div>
      <div class="row wrap" style="justify-content:flex-end"><button class="btn ghost sm" data-flip="${s.id}">${s.is_active ? 'Switch off' : 'Switch on'}</button>
        <button class="btn ghost sm" data-del="${s.id}" style="color:var(--error)">Delete</button></div></div>`)}</div>
    <div class="sec">Blocked words</div>
    <form class="card stack" id="bw"><label class="field"><span>Headlines containing any of these words are never collected</span>
      <textarea class="input" name="blocked_words" rows="3" placeholder="e.g. betting, casino">${r.blocked_words || ''}</textarea>
      <div class="hint">Separate with commas or new lines. English or Urdu.</div></label><div><button class="btn tonal">Save</button></div></form>
    <div class="sec" id="cleanup">Automatic clean-up</div>
    <form class="card stack" id="keep"><label class="field"><span>Delete approved updates after</span>
      <select class="input" name="days">${(r.keep_choices || [7, 15, 30, 60, 90, 120, 180, 365, 0]).map((d) => html`<option value="${d}" ${d === r.keep_approved_days ? 'selected' : ''}>${keepLabel(d)}</option>`)}</select>
      <div class="hint">Counted from the day an item was approved. Pinned items always stay. Waiting and rejected items are deleted after 30 days.</div></label>
      <div><button class="btn tonal">Save</button></div></form>`);
  $('#keep', el).addEventListener('submit', async (e) => {
    e.preventDefault();
    const res = await put('/admin/edu-settings', { keep_approved_days: Number(e.target.days.value) });
    toast(`Saved · ${keepLine(res.keep_approved_days)}${res.removed ? ` · ${res.removed} older item(s) deleted now` : ''}`);
  });
  onClick(el, '[data-flip]', async (d) => { const s = r.sources.find((x) => String(x.id) === d.flip); await patch(`/admin/edu-sources/${s.id}`, { is_active: !s.is_active }); route(); });
  onClick(el, '[data-del]', async (d) => {
    const s = r.sources.find((x) => String(x.id) === d.del);
    if (!(await confirmBox(`Delete "${s.name}"?`, 'Its waiting items are removed. Items already approved stay.'))) return;
    await del(`/admin/edu-sources/${s.id}`); toast('Source deleted'); route();
  });
  $('#bw', el).addEventListener('submit', async (e) => { e.preventDefault(); await put('/admin/edu-settings', { blocked_words: e.target.blocked_words.value }); toast('Blocked words saved'); });
  $('#addS', el).addEventListener('click', () => modal({ title: 'Add a news source', submit: 'Check & add', wide: true,
    body: html`${input('name', 'Name', '', { required: true, ph: 'e.g. Daily Dunya — education' })}
      ${input('google_query', 'Google News search words', '', { ph: 'e.g. PPSC lecturer jobs  —  or Urdu words', hint: 'Easiest way: type what to search for. Or paste a feed address below instead.' })}
      ${input('url', 'Or a news feed address (RSS)', '', { ph: 'https://example.com/feed' })}
      <div class="form-grid">${input('lang', 'Language', 'en', { options: [['en', 'English'], ['ur', 'Urdu (اردو)']] })}
        ${input('category', 'Category', 'auto', { options: [['auto', 'Automatic (by keywords)'], ...r.categories.map((c) => [c.key, c.label])] })}</div>
      <label class="check"><input type="checkbox" name="education_only"> Only education stories (for general newspapers)</label>
      <div class="small muted">The feed is read once now to check it works; new headlines go to the review queue.</div>`,
    onSubmit: async (fd) => {
      const body = { name: fd.get('name'), lang: fd.get('lang'), category: fd.get('category'), education_only: fd.get('education_only') === 'on' };
      if (String(fd.get('google_query')).trim()) body.google_query = fd.get('google_query'); else body.url = fd.get('url');
      const res = await post('/admin/edu-sources', body);
      toast(`Source added · ${res.new} new item(s) waiting for review`); route();
    } }));
}

/**
 * v2.1 Home carousel: approved Education updates, ONE headline at a time, sliding every 6 seconds (paused while the
 * pointer or a finger is on it, and never moving when the device asks for reduced motion). Neutral style on purpose,
 * so it is clearly different from the highlighted Academy News.
 */
export async function eduCarousel() {
  let r;
  try { r = await get('/edu-news', { limit: 10 }); } catch { return null; }
  if (!r.items.length) return null;
  const box = document.createElement('section');
  box.className = 'edu-carousel';
  box.setAttribute('aria-label', 'Education updates');
  box.innerHTML = String(html`<div class="ec-head"><span>🗞 Education updates</span><a href="${A}/news?tab=edu" data-link>See all ›</a></div>
    <div class="ec-track" tabindex="0">${r.items.map((i) => html`<a class="ec-slide" href="${i.url}" target="_blank" rel="noopener nofollow">
      ${i.image_url ? html`<img src="${i.image_url}" alt="" loading="lazy" referrerpolicy="no-referrer" onerror="this.remove()">` : ''}
      <div class="ec-body"><div class="small muted"><span class="badge info">${i.category_label}</span> ${i.source_name || ''} · ${when(i)}</div>
        <div class="ec-title" dir="auto" lang="${i.lang}">${i.title}</div><div class="small muted">Opens the news website ↗</div></div></a>`)}</div>
    <div class="ec-nav">${r.items.length > 1 ? html`<button type="button" class="icon-btn" data-ec="-1" aria-label="Previous">‹</button>
      <span class="ec-dots">${r.items.map((_, k) => html`<i class="${k === 0 ? 'on' : ''}"></i>`)}</span>
      <button type="button" class="icon-btn" data-ec="1" aria-label="Next">›</button>` : ''}</div>`);
  const track = box.querySelector('.ec-track');
  const dots = [...box.querySelectorAll('.ec-dots i')];
  const n = r.items.length;
  let idx = 0, paused = false;
  const go = (k, smooth = true) => { idx = (k + n) % n; track.scrollTo({ left: idx * track.clientWidth, behavior: smooth ? 'smooth' : 'auto' }); };
  track.addEventListener('scroll', () => {
    const k = Math.round(track.scrollLeft / Math.max(1, track.clientWidth));
    if (k !== idx) idx = k;
    dots.forEach((d, j) => d.classList.toggle('on', j === idx));
  }, { passive: true });
  box.querySelectorAll('[data-ec]').forEach((b) => b.addEventListener('click', () => go(idx + Number(b.dataset.ec))));
  for (const ev of ['pointerenter', 'touchstart', 'focusin']) box.addEventListener(ev, () => { paused = true; }, { passive: true });
  for (const ev of ['pointerleave', 'touchend', 'focusout']) box.addEventListener(ev, () => { paused = false; }, { passive: true });
  const still = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
  if (n > 1 && !still) {
    const t = setInterval(() => { if (!box.isConnected) { clearInterval(t); return; } if (!paused && !document.hidden) go(idx + 1); }, 6000);
  }
  return box;
}
