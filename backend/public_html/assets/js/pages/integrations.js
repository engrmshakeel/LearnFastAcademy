// v1.8 Admin → Integrations: the main admin pastes API keys of third-party services. Saved keys are encrypted on the
// server and never shown again (masked only); an empty box keeps what is saved.
import { html, mount, $, get, put, post, del, toast, fmtDate, confirmBox, showFormError, clearFormErrors } from '../core.js?v=25';
import { empty, route } from '../app.js?v=25';
import { onClick } from './_ui.js?v=25';

const SOURCE = { admin: 'Saved here', server: 'Set on the server' };

export async function integrationsTab(box) {
  let data;
  try { data = await get('/admin/integrations'); } catch (e) { mount(box, empty('🔒', 'Main admin only', e.message)); return; }
  const fieldHtml = (f) => {
    const status = f.is_set ? html`<span class="badge ok">✓ ${SOURCE[f.source] || 'Saved'}</span>` : html`<span class="badge">Not set</span>`;
    const current = f.is_set ? (f.secret ? f.masked : f.value) : '';
    const ph = f.is_set ? (f.secret ? 'Saved — paste a new value to replace it' : 'Type a new value to replace it') : (f.placeholder || '');
    return html`<label class="field"><span class="spread"><span>${f.label}</span>${status}</span>
      ${f.multiline ? html`<textarea class="input mono" rows="4" name="${f.key}" placeholder="${ph}" autocomplete="off" spellcheck="false"></textarea>`
        : html`<input class="input mono" type="${f.secret ? 'password' : 'text'}" name="${f.key}" placeholder="${ph}" autocomplete="off" spellcheck="false">`}
      ${current ? html`<div class="hint">Current: <span class="mono">${current}</span></div>` : ''}</label>`;
  };
  mount(box, html`<div class="banner info" style="margin-bottom:12px">🔐 <span>Only you (the main admin) can see this page. Keys are stored encrypted on the server,
      never shown again in full, and never sent to the apps. Leave a box empty to keep the saved value.</span></div>
    <div class="stack">${data.integrations.map((it) => html`<form class="card stack" data-int="${it.name}" novalidate>
      <div class="spread"><div><div class="t">${it.label}</div><div class="small muted">${it.hint}</div></div>
        ${it.configured ? html`<span class="badge ok">Connected</span>` : html`<span class="badge">Not set up</span>`}</div>
      <div class="form-err"></div>
      ${it.fields.map(fieldHtml)}
      ${it.updated_at ? html`<div class="small muted">Last changed ${fmtDate(it.updated_at, true)}${it.updated_by_name ? ' by ' + it.updated_by_name : ''}</div>` : ''}
      <div class="row wrap"><button class="btn tonal">Save keys</button>
        ${it.testable ? html`<button type="button" class="btn ghost sm" data-test="${it.name}">Test keys</button>` : ''}
        ${it.fields.some((f) => f.source === 'admin') ? html`<button type="button" class="btn ghost sm" data-clear="${it.name}" style="color:var(--error)">Remove saved keys</button>` : ''}</div>
    </form>`)}</div>`);
  box.querySelectorAll('form[data-int]').forEach((f) => f.addEventListener('submit', async (e) => {
    e.preventDefault(); clearFormErrors(f); $('.form-err', f).innerHTML = '';
    const body = {};
    f.querySelectorAll('[name]').forEach((i) => { if (i.value.trim()) body[i.name] = i.value; });
    if (!Object.keys(body).length) { toast('Nothing to save — paste a key first.', true); return; }
    try {
      const r = await put(`/admin/integrations/${f.dataset.int}`, body);
      toast(`Saved: ${r.changed.join(', ')}`); route();
    } catch (err) { showFormError(f, err); }
  }));
  onClick(box, '[data-test]', async (d) => {
    try { const r = await post(`/admin/integrations/${d.test}/test`); toast(r.message, !r.ok); } catch (e) { toast(e.message, true); }
  });
  onClick(box, '[data-clear]', async (d) => {
    const it = data.integrations.find((x) => x.name === d.clear);
    if (!(await confirmBox(`Remove the saved ${it.label} keys?`, d.clear === 'jaas' ? 'Live classes go back to the keys on the server (if any).' : 'The service stops working until keys are saved again.', 'Remove'))) return;
    try { await del(`/admin/integrations/${d.clear}`); toast('Keys removed'); route(); } catch (e) { toast(e.message, true); }
  });
}
