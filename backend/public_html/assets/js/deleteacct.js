// v2.5 public /delete-account page: request form for people who cannot sign in (Google Play account deletion rule).
import { $, api, showFormError, clearFormErrors } from './core.js?v=30';

const f = $('#delreq');
f?.addEventListener('submit', async (e) => {
  e.preventDefault(); clearFormErrors(f); $('.form-err', f).innerHTML = '';
  const btn = $('button', f); btn.disabled = true;
  try {
    const r = await api('POST', '/account-deletion-requests', { name: f.name.value.trim(), phone: f.phone.value.trim(), note: f.note.value.trim() || undefined });
    f.innerHTML = `<div class="banner ok" role="status">✅ <span></span></div>`;
    f.querySelector('span').textContent = r.message;
  } catch (err) { showFormError(f, err); btn.disabled = false; }
});
