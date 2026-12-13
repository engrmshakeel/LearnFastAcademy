// v1.5 payment screenshots: a paid join / enrolment request needs a picture of the payment. The browser reads the text
// in the picture (Tesseract.js, on this device, nothing is sent to a third party) and the server turns it into fields:
// method, amount, transaction ID, date. They fill the form; the admin sees the picture and the checks.
import { html, $, $$, get, post, uploadFile, fmtDate, toast } from '../core.js?v=24';
import { input } from './_ui.js?v=24';

// v1.6: the academy's official methods are JazzCash and Bank Al Habib. Older requests may still say Easypaisa / Other.
export const PAY_METHODS = [['jazzcash', 'JazzCash'], ['bank', 'Bank Al Habib']];
const OLD_METHODS = [['easypaisa', 'Easypaisa'], ['other', 'Other']];

// v1.8: the academy's WhatsApp number is set by the admin (Admin → Access rules → Payment accounts).
export const academy = { whatsapp: '0300-4097608', intl: '923004097608' };
let academyLoad = null;
export function loadAcademy(force = false) {
  if (force || !academyLoad) {
    academyLoad = get('/site/config').then((c) => {
      if (c.academy_whatsapp) academy.whatsapp = c.academy_whatsapp;
      if (c.academy_whatsapp_intl) academy.intl = c.academy_whatsapp_intl;
      return academy;
    }).catch(() => academy);
  }
  return academyLoad;
}
loadAcademy();

/** Copies text; works on desktop browsers and Android Chrome / WebView (falls back to a hidden textarea). */
export async function copyText(text) {
  try {
    if (navigator.clipboard && window.isSecureContext) { await navigator.clipboard.writeText(text); return true; }
  } catch { /* fall back below */ }
  const t = document.createElement('textarea');
  t.value = text; t.setAttribute('readonly', ''); t.style.cssText = 'position:fixed;top:-1000px;opacity:0';
  document.body.append(t); t.select(); t.setSelectionRange(0, text.length);
  let ok = false; try { ok = document.execCommand('copy'); } catch { ok = false; }
  t.remove();
  return ok;
}

/**
 * v1.6 Fees & Payments: the academy's JazzCash and Bank Al Habib accounts with copy buttons, the five payment steps
 * and (if the admin wrote them) extra instructions. `accounts` comes from the API (payment_accounts).
 */
export const payAccounts = (accounts = [], extra = '', formBelow = true) => html`<div class="pay-accounts">
  ${accounts.map((a) => html`<div class="pay-acc ${a.method}">
    <div class="pay-brand ${a.method}" aria-hidden="true">${a.method === 'jazzcash' ? 'JazzCash' : '🏦 ' + (a.bank || 'Bank')}</div>
    <dl class="kv">${a.bank ? html`<dt>Bank</dt><dd>${a.bank}</dd>` : ''}<dt>Account title</dt><dd>${a.title}</dd>
      <dt>${a.method === 'jazzcash' ? 'Account / mobile no.' : 'Account number'}</dt><dd class="mono">${a.number}</dd></dl>
    <div class="row wrap">
      <button type="button" class="btn tonal sm" data-copy="${a.number}">📋 Copy ${a.method === 'jazzcash' ? 'JazzCash number' : 'account number'}</button>
      ${a.method === 'bank' ? html`<button type="button" class="btn ghost sm" data-copy="${a.title}">📋 Copy account title</button>` : ''}
    </div></div>`)}
  ${!accounts.length ? html`<div class="small muted">Ask the academy for payment details on WhatsApp ${academy.whatsapp}.</div>` : ''}
  ${extra ? html`<div class="pay-box">${extra}</div>` : ''}
  <ol class="pay-steps small">
    <li>Select your preferred payment method.</li><li>Transfer the fee to the account shown above.</li>
    <li>Save the payment receipt or screenshot.</li><li>${formBelow ? 'Submit your payment information below.' : html`Send the screenshot to the academy on WhatsApp <a href="https://wa.me/${academy.intl}" target="_blank" rel="noopener">${academy.whatsapp}</a>.`}</li><li>Wait for the admin to verify it.</li>
  </ol></div>`;

/** Wires every [data-copy] button inside root: copies and shows "Copied Successfully!". */
export function wireCopy(root) {
  $$('[data-copy]', root).forEach((b) => b.addEventListener('click', async (e) => {
    e.preventDefault();
    const ok = await copyText(b.dataset.copy);
    toast(ok ? 'Copied Successfully!' : 'Could not copy — please select and copy it manually.', !ok);
    if (ok) { const t = b.textContent; b.textContent = '✓ Copied'; setTimeout(() => { b.textContent = t; }, 1500); }
  }));
}
const TESSERACT = 'https://cdn.jsdelivr.net/npm/tesseract.js@5.1.1/dist/tesseract.min.js';
const rs = (n) => 'Rs ' + Number(n).toLocaleString('en-PK', { maximumFractionDigits: 2 });

let loading = null;
function loadTesseract() {
  if (window.Tesseract) return Promise.resolve(window.Tesseract);
  loading ??= new Promise((ok, fail) => {
    const s = document.createElement('script');
    s.src = TESSERACT; s.async = true; s.crossOrigin = 'anonymous';
    s.onload = () => ok(window.Tesseract); s.onerror = () => { loading = null; fail(new Error('Could not load the screenshot reader.')); };
    document.head.append(s);
  });
  return loading;
}

/** Reads the text in an image on this device. Returns '' when it cannot. */
export async function readImageText(file, onProgress = () => {}) {
  try {
    const T = await loadTesseract();
    const r = await T.recognize(file, 'eng', { logger: (m) => m.status === 'recognizing text' && onProgress(m.progress) });
    return r?.data?.text || '';
  } catch { return ''; }
}

/** Form fields: method, amount, transaction ID and the screenshot picker. `r` is a waiting request to prefill from. */
export const paymentFields = (expected, r = null) => html`
  <div class="proof-box" data-proof>
    <input type="hidden" name="proof_file_id" value="${r?.proof_file_id ?? ''}"><input type="hidden" name="ocr_text" value="">
    <div class="t">Payment screenshot <span class="req">*</span></div>
    <div class="small muted">A screenshot of the JazzCash or bank message or receipt. Choose it from your gallery or take a photo.</div>
    <label class="proof-pick"><input type="file" accept="image/*" data-proof-file hidden>
      <span class="proof-thumb" data-proof-thumb>${r?.proof_file_id ? '✅' : '📷'}</span>
      <span class="grow"><span class="t" data-proof-title>${r?.proof_file_id ? 'Screenshot added' : 'Add payment screenshot'}</span><br>
        <span class="small muted" data-proof-status>${r?.proof_file_id ? 'Choose another picture to replace it.' : 'JPG or PNG, up to 10 MB'}</span></span>
      <span class="btn tonal sm">${r?.proof_file_id ? 'Change' : 'Choose'}</span></label>
    <div class="proof-read hidden" data-proof-read></div>
  </div>
  <div class="form-grid">${input('method', 'Paid with', r?.method && [...PAY_METHODS, ...OLD_METHODS].some(([k]) => k === r.method) ? r.method : 'jazzcash',
      { options: r?.method && OLD_METHODS.some(([k]) => k === r.method) ? [...PAY_METHODS, ...OLD_METHODS.filter(([k]) => k === r.method)] : PAY_METHODS })}
    ${input('amount', 'Amount paid (Rs)', String(r?.amount ?? expected ?? ''), { type: 'number', min: 0 })}</div>
  ${input('txn_ref', 'Transaction ID / reference', r?.txn_ref || '', { ph: 'Filled in from the screenshot — check it', hint: 'Found automatically when the screenshot is clear.' })}`;

/** Wires the picker: upload as purpose "payment", read the text, fill empty fields and show what was found. */
export function wirePayment(form, expected) {
  const box = $('[data-proof]', form);
  if (!box) return;
  const file = $('[data-proof-file]', box), status = $('[data-proof-status]', box), title = $('[data-proof-title]', box);
  const thumb = $('[data-proof-thumb]', box), read = $('[data-proof-read]', box);
  const filled = new Set();
  const setField = (name, v) => {
    const f = form.elements[name];
    if (!f || v == null || v === '') return;
    if (f.value && !filled.has(name) && String(f.value) !== String(expected ?? '')) return; // keep what the user typed
    f.value = v; filled.add(name);
  };
  file.addEventListener('change', async () => {
    const f = file.files[0];
    if (!f) return;
    if (!/^image\//.test(f.type)) { status.textContent = 'Please choose a picture (JPG or PNG).'; return; }
    if (f.size > 10 * 1024 * 1024) { status.textContent = 'This picture is larger than 10 MB. Take a screenshot instead.'; return; }
    box.querySelectorAll('.ferr').forEach((x) => x.remove());
    const url = URL.createObjectURL(f);
    thumb.innerHTML = ''; const img = document.createElement('img'); img.src = url; img.alt = 'Payment screenshot'; thumb.append(img);
    title.textContent = f.name; status.textContent = 'Uploading…'; read.classList.add('hidden');
    form.elements.proof_file_id.value = ''; form.elements.ocr_text.value = '';
    const submit = form.querySelector('button[type=submit]'); if (submit) submit.disabled = true;
    try {
      const [up, text] = await Promise.all([
        uploadFile(f, 'payment'),
        readImageText(f, (p) => { status.textContent = `Reading the screenshot… ${Math.round(p * 100)}%`; }),
      ]);
      form.elements.proof_file_id.value = up.id;
      form.elements.ocr_text.value = text.slice(0, 6000);
      let found = null;
      if (text.trim()) { try { found = await post('/payments/read', { text: text.slice(0, 6000) }); } catch { /* reading is a help only */ } }
      status.textContent = 'Screenshot added ✓';
      showFound(read, found, expected);
      if (found) { setField('method', found.method); setField('amount', found.amount); setField('txn_ref', found.txn_ref); setField('paid_on', found.date); }
    } catch (e) {
      status.textContent = e.message || 'Upload failed. Try again.';
      thumb.textContent = '⚠️';
    } finally { if (submit) submit.disabled = false; }
  });
}

function showFound(box, f, expected) {
  box.classList.remove('hidden');
  if (!f || !f.looks_like_receipt) {
    box.innerHTML = String(html`<div class="banner warn">🔎 <span>We could not read the payment details from this picture. Type the transaction ID below. A clear, uncropped screenshot works best.</span></div>`);
    return;
  }
  const chips = [f.amount != null && ['💰', rs(f.amount)], f.txn_ref && ['#', f.txn_ref], f.date && ['📅', fmtDate(f.date)],
    f.method && ['💳', ([...PAY_METHODS, ...OLD_METHODS].find(([k]) => k === f.method) || [, f.method])[1]], f.receiver && ['➡️', f.receiver]].filter(Boolean);
  const off = expected && f.amount != null && Math.abs(f.amount - expected) > 0.01;
  box.innerHTML = String(html`<div class="small t" style="margin-bottom:4px">Found in the screenshot</div>
    <div class="chips">${chips.map(([i, v]) => html`<span class="chip">${i} ${v}</span>`)}</div>
    ${off ? html`<div class="small" style="color:var(--warn,#b45309);margin-top:6px">⚠️ The amount on the screenshot (${rs(f.amount)}) is not the fee (${rs(expected)}). The admin will check it.</div>` : ''}`);
}

/** Validates before sending: the screenshot is required. Returns the request body. */
export function paymentBody(fd) {
  if (!fd.get('proof_file_id')) {
    const e = new Error('Add a screenshot of your payment. It is required.');
    e.fields = { proof_file_id: 'Add a screenshot of your payment.' };
    throw e;
  }
  return { method: fd.get('method'), amount: fd.get('amount') || null, txn_ref: fd.get('txn_ref') || null,
    proof_file_id: Number(fd.get('proof_file_id')), ocr_text: fd.get('ocr_text') || null, note: fd.get('note') || null };
}

// ------------------------------------------------------------------ admin view
const CHECKS = [
  ['amount_matches', 'Amount matches the fee', 'Amount differs from the fee'],
  ['account_matches', 'Paid to the academy account', 'Academy account number not found'],
  ['ref_on_receipt', 'Transaction ID is on the screenshot', 'Transaction ID not found on the screenshot'],
];

/** Chips for the admin: what the screenshot shows and warnings (duplicates, mismatches). */
export function checkChips(e) {
  const c = e.checks;
  if (e.free_request) return html`<div class="chips" style="margin-top:6px"><span class="chip">🎁 Asks for free access</span></div>`;
  if (!c) return e.proof_file_id ? '' : html`<div class="chips" style="margin-top:6px"><span class="chip">No screenshot</span></div>`;
  const list = [];
  if (c.duplicate_image) list.push(['bad', '⛔ Same screenshot used on another request']);
  if (c.duplicate_ref) list.push(['bad', '⛔ Transaction ID used on another request']);
  for (const [k, ok, no] of CHECKS) if (c[k] === true) list.push(['ok', '✓ ' + ok]); else if (c[k] === false) list.push(['warn', '⚠️ ' + no]);
  if (c.receipt && !c.receipt.looks_like_receipt) list.push(['warn', '⚠️ Picture does not look like a receipt']);
  if (c.receipt?.date) list.push(['', '📅 Paid ' + fmtDate(c.receipt.date)]);
  if (c.amount_seen != null) list.push(['', '💰 Screenshot shows ' + rs(c.amount_seen)]);
  return list.length ? html`<div class="chips" style="margin-top:6px">${list.map(([k, t]) => html`<span class="chip ${k ? 'chip-' + k : ''}">${t}</span>`)}</div>` : '';
}
