// Small building blocks shared by page modules.
import { html, $, $$, get } from '../core.js?v=18';

/** Tabs that are part of the URL (?tab=…) so every tab has its own permalink. */
export function urlTabs(tabs, current) {
  return html`<nav class="tabs" style="margin-bottom:14px">${tabs.map(([k, label]) => html`<a href="?tab=${k}" data-link class="${current === k ? 'on' : ''}">${label}</a>`)}</nav>`;
}

/** Subject + chapter pickers for a batch. Fills <select name=subject_id> / <select name=chapter_id> inside `root`. */
export async function scopePicker(root, batchId, { subjectId = null, chapterId = null } = {}) {
  const sSel = $('[name=subject_id]', root), cSel = $('[name=chapter_id]', root);
  const subjects = await get(`/batches/${batchId}/subjects`).catch(() => []);
  sSel.innerHTML = String(html`<option value="">— Any subject —</option>${subjects.map((s) => html`<option value="${s.id}" ${s.id === subjectId ? 'selected' : ''}>${s.name}</option>`)}`);
  async function loadChapters() {
    const sid = Number(sSel.value);
    if (!sid) { cSel.innerHTML = '<option value="">— Any chapter —</option>'; return; }
    const ch = await get(`/subjects/${sid}/chapters`).catch(() => []);
    cSel.innerHTML = String(html`<option value="">— Any chapter —</option>${ch.map((c) => html`<option value="${c.id}" ${c.id === chapterId ? 'selected' : ''}>${c.title}</option>`)}`);
  }
  sSel.addEventListener('change', () => { chapterId = null; loadChapters(); });
  await loadChapters();
}
export const scopeFields = () => html`<div class="form-grid">
  <label class="field"><span>Subject</span><select class="input" name="subject_id"><option value="">Loading…</option></select></label>
  <label class="field"><span>Chapter</span><select class="input" name="chapter_id"><option value="">— Any chapter —</option></select></label></div>`;

export const input = (name, label, value = '', opts = {}) => html`<label class="field"><span>${label}</span>
  ${opts.textarea ? html`<textarea class="input" name="${name}" rows="${opts.rows || 4}" ${opts.required ? 'required' : ''}>${value ?? ''}</textarea>`
  : opts.options ? html`<select class="input" name="${name}">${opts.options.map(([v, l]) => html`<option value="${v}" ${String(v) === String(value ?? '') ? 'selected' : ''}>${l}</option>`)}</select>`
  : html`<input class="input" name="${name}" type="${opts.type || 'text'}" value="${value ?? ''}" ${opts.required ? 'required' : ''} step="${opts.step || ''}" min="${opts.min ?? ''}" accept="${opts.accept || ''}" placeholder="${opts.ph || ''}">`}
  ${opts.hint ? html`<div class="hint">${opts.hint}</div>` : ''}</label>`;

export const toggle = (name, label, on, hint = '') => html`<label class="row" style="justify-content:space-between;cursor:pointer">
  <span><span class="t">${label}</span>${hint ? html`<br><span class="small muted">${hint}</span>` : ''}</span>
  <span class="switch"><input type="checkbox" name="${name}" ${on ? 'checked' : ''}><i></i></span></label>`;

export const progressBar = () => html`<div class="bar hidden" data-progress><i style="width:0%"></i></div>`;
export function setProgress(root, f) { const b = $('[data-progress]', root); if (!b) return; b.classList.remove('hidden'); $('i', b).style.width = Math.round(f * 100) + '%'; }

export function onClick(root, sel, fn) { $$(sel, root).forEach((b) => b.addEventListener('click', (e) => { e.preventDefault(); fn(b.dataset, b, e); })); }
export const citations = (list = []) => list.length ? html`<div class="chips" style="margin-top:8px">${list.map((c) => html`<a class="chip" ${c.material_id ? html`href="/app/library/books/${c.material_id}${c.page ? '?page=' + c.page : ''}" data-link` : ''}>📖 ${[c.book_title, c.author].filter(Boolean).join(', ')}${c.chapter_label ? ' — ' + c.chapter_label : ''}${c.page ? ', p. ' + c.page : ''}</a>`)}</div>` : '';
