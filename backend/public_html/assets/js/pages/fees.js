// v1.6 stage 3: Fees & Payments for students (invoices, payment form with screenshot, history), printable invoice and
// receipt pages, and the admin's payment verification list. Only an admin approval marks an invoice paid.
import { html, mount, $, get, post, modal, toast, fmtDate, ago, fileUrl } from '../core.js?v=23';
import { header, state, isAdmin, empty, route, nav, can } from '../app.js?v=23';
import { input, onClick } from './_ui.js?v=23';
import { payAccounts, wireCopy, paymentFields, wirePayment, PAY_METHODS, academy } from './payment.js?v=23';
import { waBtn, wireWhatsApp } from './whatsapp.js?v=23';

const A = '/app';
export const rs = (n) => 'Rs ' + Number(n || 0).toLocaleString('en-PK', { maximumFractionDigits: 2 });
const monthName = (p) => { const [y, m] = String(p).split('-'); return new Date(Number(y), Number(m) - 1, 1).toLocaleDateString('en-PK', { month: 'long', year: 'numeric' }); };
const INV = { due: ['Unpaid', 'bad'], paid: ['Paid', 'ok'], waived: ['Waived', 'info'] };
const PAY = { pending: ['Pending Verification', 'warn'], approved: ['Approved', 'ok'], rejected: ['Rejected', 'bad'] };
const today = () => new Date().toISOString().slice(0, 10);

/** /app/fees for students */
export async function studentFees({ el }) {
  header({ title: 'Fees & Payments', sub: 'Invoices, payment options and history' });
  const [m, site] = await Promise.all([get('/me/fees'), get('/site/config').catch(() => ({}))]);
  const open = m.invoices.filter((i) => i.status === 'due');
  const st = m.student;
  mount(el, html`<div class="stats" style="margin-bottom:12px">
      <div class="stat ${m.outstanding > 0 ? 'rose' : 'mint'}"><div class="ic">💳</div><div class="v">${rs(m.outstanding)}</div><div class="l">Pending fee</div></div>
      <div class="stat ocean"><div class="ic">🧾</div><div class="v">${open.length}</div><div class="l">Unpaid invoice${open.length === 1 ? '' : 's'}</div></div>
      <div class="stat sunset"><div class="ic">⏳</div><div class="v">${m.payments.filter((p) => p.status === 'pending').length}</div><div class="l">Waiting for verification</div></div></div>
    <div class="row wrap" style="justify-content:flex-end"><button class="btn" id="pay">＋ Submit a payment</button></div>
    <div class="sec">Invoices</div>
    ${m.invoices.length ? html`<div class="card flush">${m.invoices.map((i) => html`<div class="li">
        <div class="bub ${i.status === 'paid' ? 'mint' : i.status === 'waived' ? 'ocean' : 'rose'}">🧾</div>
        <div class="grow"><div class="t">${monthName(i.period)} · ${i.batch_name}</div>
          <div class="s">${i.invoice_no || ''} · ${rs(i.amount)}${i.paid_amount > 0 && i.status === 'due' ? ` · paid ${rs(i.paid_amount)} · balance ${rs(i.balance)}` : ''}${i.due_date && i.status === 'due' ? ' · due ' + fmtDate(i.due_date) : ''}${i.paid_at ? ' · paid ' + fmtDate(i.paid_at) : ''}</div>
          ${i.pending_payment ? html`<div class="small" style="color:var(--warning)">A payment is waiting for verification</div>` : ''}</div>
        <span class="badge ${INV[i.status][1]}">${INV[i.status][0]}</span>
        ${i.status === 'due' ? html`<button class="btn tonal sm" data-payinv="${i.id}">Pay</button>` : ''}
        <a class="btn ghost sm" href="${A}/invoice/${i.id}" data-link>View</a></div>`)}</div>` : html`<div class="card small muted">No invoices yet. When the academy issues your fee invoice it appears here.</div>`}
    <div class="sec">Payment options</div><div class="card">${payAccounts(site.payment_accounts || [], site.payment_instructions)}</div>
    <div class="sec">My payments</div>
    ${m.payments.length ? html`<div class="card flush">${m.payments.map((p) => html`<div class="li">
        <div class="bub ${p.status === 'approved' ? 'mint' : p.status === 'rejected' ? 'rose' : 'sunset'}">${p.status === 'approved' ? '✓' : p.status === 'rejected' ? '✕' : '⏳'}</div>
        <div class="grow"><div class="t">${rs(p.amount)} · ${p.method_label}</div>
          <div class="s">Ref ${p.ref} · TID ${p.txn_ref} · paid ${fmtDate(p.paid_on)}${p.invoice_no ? ' · ' + p.invoice_no : ''}</div>
          ${p.status === 'rejected' && p.admin_note ? html`<div class="small" style="color:var(--error)">Reason: ${p.admin_note} — you can send a corrected payment.</div>` : ''}</div>
        <span class="badge ${PAY[p.status][1]}">${PAY[p.status][0]}</span>
        ${p.status === 'approved' ? html`<a class="btn ghost sm" href="${A}/receipt/${p.id}" data-link>Receipt</a>` : ''}</div>`)}</div>`
      : html`<div class="card small muted">No payments yet.</div>`}`);
  wireCopy(el);
  $('#pay', el).addEventListener('click', () => payForm(m, open[0] || null));
  onClick(el, '[data-payinv]', (d) => payForm(m, m.invoices.find((i) => String(i.id) === d.payinv)));
}

/** The payment submission form: student details (read only), invoice, amount, method, transaction ID, date, screenshot. */
function payForm(m, inv) {
  const st = m.student;
  const open = m.invoices.filter((i) => i.status === 'due');
  let busy = false;
  modal({ title: 'Submit a payment', submit: 'Submit payment', wide: true,
    body: html`<div class="card tonal-card"><dl class="kv" style="margin:0">
        <dt>Student</dt><dd>${st.name}</dd><dt>Student ID</dt><dd>${st.student_code}</dd>${st.roll_no ? html`<dt>Roll no.</dt><dd>${st.roll_no}</dd>` : ''}
        ${st.class ? html`<dt>Class</dt><dd>${st.class}</dd>` : ''}${st.batch ? html`<dt>Batch</dt><dd>${st.batch}</dd>` : ''}
        ${st.parent_name ? html`<dt>Parent / Guardian</dt><dd>${st.parent_name}</dd>` : ''}</dl></div>
      ${input('fee_id', 'Invoice', inv ? String(inv.id) : '', { options: [['', 'General payment (no invoice)'], ...open.map((i) => [String(i.id), `${monthName(i.period)} · ${i.batch_name} · balance ${rs(i.balance)}`])] })}
      ${paymentFields(inv ? inv.balance : null, null)}
      ${input('paid_on', 'Payment date', today(), { type: 'date', required: true })}
      ${input('note', 'Message (optional)', '', { textarea: true, rows: 2 })}
      <div class="small muted">Your payment stays <b>Pending Verification</b> until the academy checks it. You will get a notification when it is approved.</div>`,
    onOpen: (f) => {
      wirePayment(f, inv ? inv.balance : null);
      f.paid_on.max = today();
      f.fee_id.addEventListener('change', () => { const i = open.find((x) => String(x.id) === f.fee_id.value); if (i) f.amount.value = i.balance; });
    },
    onSubmit: async (fd) => {
      if (busy) return false;
      const errors = {};
      if (!fd.get('proof_file_id')) errors.proof_file_id = 'Add a screenshot of your payment. It is required.';
      if (!(Number(fd.get('amount')) > 0)) errors.amount = 'Enter the amount you paid.';
      if (!/^[A-Za-z0-9][A-Za-z0-9\-/ ]{4,}$/.test(String(fd.get('txn_ref') || '').trim())) errors.txn_ref = 'Enter the transaction ID from your receipt.';
      if (Object.keys(errors).length) { const e = new Error('Please check the highlighted fields.'); e.fields = errors; throw e; }
      busy = true;
      try {
        const p = await post('/payments', { fee_id: fd.get('fee_id') ? Number(fd.get('fee_id')) : null, amount: Number(fd.get('amount')), method: fd.get('method'),
          txn_ref: String(fd.get('txn_ref')).trim(), paid_on: fd.get('paid_on'), proof_file_id: Number(fd.get('proof_file_id')),
          ocr_text: fd.get('ocr_text') || null, note: fd.get('note') || null });
        toast(`Payment submitted — reference ${p.ref}. Waiting for verification.`); route();
      } finally { busy = false; }
    } });
}

// ------------------------------------------------------------------ printable invoice and receipt
const sheet = (title, rows, extra = '', wa = '') => html`<div class="card print-sheet">
  <div class="spread" style="align-items:flex-start"><div><div class="t" style="font-size:1.3rem">Learn Fast Academy</div>
    <div class="small muted">learnfastacademy.site · ${academy.whatsapp}</div></div><div style="text-align:right"><div class="t">${title}</div></div></div>
  <dl class="kv">${rows.filter(([, v]) => v != null && v !== '').map(([k, v]) => html`<dt>${k}</dt><dd>${v}</dd>`)}</dl>${extra}
  <div class="row wrap no-print" style="justify-content:flex-end;margin-top:16px">${wa}<button class="btn tonal" onclick="window.print()">🖨 Print / save as PDF</button></div></div>`;

/** /app/invoice/:id */
export async function invoicePage({ el, params }) {
  header({ title: 'Invoice', back: '/fees' });
  const i = await get(`/invoices/${params.id}`);
  const s = i.student;
  header({ title: i.invoice_no || 'Invoice', sub: `${monthName(i.period)} · ${INV[i.status][0]}`, back: '/fees' });
  mount(el, sheet('FEE INVOICE', [['Invoice no.', i.invoice_no], ['Issued', i.issued_at ? fmtDate(i.issued_at) : ''], ['Student', s.name], ['Student ID', s.student_code],
    ['Roll no.', s.roll_no], ['Class', s.class], ['Batch', i.batch_name], ['Parent / Guardian', s.parent_name], ['Month', monthName(i.period)],
    ['Amount', rs(i.amount)], ['Paid', rs(i.paid_amount)], ['Balance', rs(i.balance)], ['Due date', i.due_date ? fmtDate(i.due_date) : ''], ['Status', INV[i.status][0]]],
    i.payments.length ? html`<div class="sec">Payments</div><div class="small">${i.payments.map((p) => html`<div>${fmtDate(p.paid_on)} · ${rs(p.amount)} · ${p.method_label} · ${p.ref} · ${PAY[p.status][0]}${p.receipt_no ? ' · ' + p.receipt_no : ''}</div>`)}</div>` : '',
    isAdmin() && can('fees.manage') ? waBtn('invoice', i.id, 'Send to parent on WhatsApp') : ''));
  wireWhatsApp(el);
}

/** /app/receipt/:id */
export async function receiptPage({ el, params }) {
  header({ title: 'Receipt', back: '/fees' });
  const p = await get(`/payments/${params.id}`);
  const s = p.student;
  header({ title: p.receipt_no || p.ref, sub: PAY[p.status][0], back: isAdmin() ? '/admin?tab=payments' : '/fees' });
  if (p.status !== 'approved') { mount(el, empty('⏳', PAY[p.status][0], p.status === 'rejected' ? `Reason: ${p.admin_note || '—'}` : 'A receipt is issued once the academy verifies this payment.')); return; }
  mount(el, sheet('PAYMENT RECEIPT', [['Receipt no.', p.receipt_no], ['Payment reference', p.ref], ['Date verified', fmtDate(p.decided_at)], ['Student', s.name],
    ['Student ID', s.student_code], ['Roll no.', s.roll_no], ['Class', s.class], ['Batch', p.batch_name || s.batch], ['Parent / Guardian', s.parent_name],
    ['Invoice', p.invoice_no], ['Month', p.period ? monthName(p.period) : ''], ['Amount received', rs(p.amount)], ['Payment method', p.method_label],
    ['Transaction ID', p.txn_ref], ['Payment date', fmtDate(p.paid_on)], ['Verified by', p.decided_by_name]], '',
    isAdmin() && can('fees.manage') ? waBtn('receipt', p.id, 'Send receipt on WhatsApp') : ''));
  wireWhatsApp(el);
}

// ------------------------------------------------------------------ admin: payment verification
const CHECKS = [['amount_matches', 'Amount equals the invoice balance', 'Amount differs from the invoice balance'],
  ['receipt_amount_matches', 'Screenshot shows the same amount', 'Screenshot shows a different amount'],
  ['account_matches', 'Paid to the academy account', 'Academy account number not found on the screenshot'],
  ['ref_on_receipt', 'Transaction ID is on the screenshot', 'Transaction ID not found on the screenshot']];
const chips = (c) => {
  if (!c) return '';
  const l = [];
  if (c.duplicate_image) l.push(['bad', '⛔ Same screenshot used on another payment']);
  if (c.duplicate_ref) l.push(['bad', '⛔ Transaction ID used before']);
  for (const [k, ok, no] of CHECKS) if (c[k] === true) l.push(['ok', '✓ ' + ok]); else if (c[k] === false) l.push(['warn', '⚠️ ' + no]);
  return html`<div class="chips" style="margin-top:6px">${l.map(([k, t]) => html`<span class="chip chip-${k}">${t}</span>`)}</div>`;
};

export async function paymentsTab(box, query) {
  if (!can('fees.manage')) { mount(box, empty('🔒', 'Not allowed', 'The main admin has not given you permission to verify payments.')); return; }
  const status = ['pending', 'approved', 'rejected', 'all'].includes(query.status) ? query.status : 'pending';
  mount(box, html`<form class="row wrap" id="pf" style="margin-bottom:12px">
      <input class="input grow" type="search" name="q" value="${query.q || ''}" placeholder="Search student, phone, roll no, transaction ID or reference…" aria-label="Search payments">
      <select class="input" name="status" aria-label="Status" style="max-width:220px">${[['pending', 'Pending Verification'], ['approved', 'Approved'], ['rejected', 'Rejected'], ['all', 'All']].map(([v, l]) => html`<option value="${v}" ${v === status ? 'selected' : ''}>${l}</option>`)}</select>
      <button class="btn tonal">Filter</button></form><div id="pl"><div class="skel"></div></div>`);
  $('#pf', box).addEventListener('submit', (e) => { e.preventDefault(); const p = new URLSearchParams({ tab: 'payments' }); for (const [k, v] of new FormData(e.target)) if (v) p.set(k, v); nav('/admin?' + p); });
  const list = await get('/payments', { status: status === 'all' ? '' : status, q: query.q || '' });
  const el = $('#pl', box);
  if (!list.length) { mount(el, empty('💳', status === 'pending' ? 'No payments waiting' : 'No payments', 'Fee payments students submit appear here for you to verify.')); return; }
  mount(el, html`<div class="stack">${list.map((p) => html`<div class="card">
    <div class="row" style="align-items:flex-start"><div class="bub ${p.status === 'pending' ? 'sunset' : p.status === 'approved' ? 'mint' : 'rose'}">💳</div>
      <div class="grow"><div class="spread"><div class="t">${p.student_name}${p.roll_no ? html` <span class="small muted">${p.roll_no}</span>` : ''}</div><span class="badge ${PAY[p.status][1]}">${PAY[p.status][0]}</span></div>
        <div class="small muted">Submitted ${ago(p.created_at)} · ref ${p.ref}</div>
        <dl class="kv">${[['Amount', rs(p.amount)], ['Method', p.method_label], ['Transaction ID', p.txn_ref], ['Payment date', fmtDate(p.paid_on)],
          ['Invoice', p.invoice_no ? `${p.invoice_no} · balance ${rs(p.invoice_balance)}` : 'General payment'], ['Batch', p.batch_name], ['Phone', p.student_phone],
          ['Message', p.note], ['Receipt', p.receipt_no], ['Admin note', p.admin_note]].filter(([, v]) => v).map(([k, v]) => html`<dt>${k}</dt><dd>${v}</dd>`)}</dl>
        ${p.proof_file_id ? html`<div style="margin-top:8px"><img class="proof-img" data-proof-img="${p.proof_file_id}" alt="Payment screenshot" title="Open full size"></div>` : ''}
        ${chips(p.checks)}
        <div class="row wrap" style="justify-content:flex-end;margin-top:10px">
          ${p.status === 'approved' ? html`${waBtn('receipt', p.id, 'Send receipt')}<a class="btn ghost sm" href="${A}/receipt/${p.id}" data-link>Receipt</a>` : ''}
          ${p.status === 'pending' ? html`<button class="btn ghost sm" data-prej="${p.id}" style="color:var(--error)">Reject</button><button class="btn sm" data-pok="${p.id}">✓ Verify &amp; approve</button>` : ''}</div></div></div></div>`)}</div>`);
  el.querySelectorAll('[data-proof-img]').forEach(async (img) => {
    try { const u = await fileUrl(img.dataset.proofImg); img.src = u; img.addEventListener('click', () => window.open(u, '_blank', 'noopener')); }
    catch { img.replaceWith(Object.assign(document.createElement('span'), { className: 'small muted', textContent: 'Screenshot unavailable' })); }
  });
  wireWhatsApp(el);
  const find = (id) => list.find((x) => String(x.id) === String(id));
  onClick(el, '[data-pok]', async (d) => {
    const p = find(d.pok);
    modal({ title: `Approve ${rs(p.amount)} from ${p.student_name}?`, submit: 'Approve payment',
      body: html`<p class="muted" style="margin:0">Check that ${rs(p.amount)} (TID ${p.txn_ref}) reached the academy ${p.method_label} account. Approving updates the invoice and issues a receipt.</p>
        ${chips(p.checks)}
        ${!p.fee_id ? input('fee_id', 'Apply to invoice ID (optional)', '', { type: 'number', min: 1, hint: "The student's invoice number in Fee records, or leave empty." }) : ''}
        ${input('admin_note', 'Note (optional)', '', { ph: 'e.g. Checked in JazzCash app' })}`,
      onSubmit: async (fd) => {
        await post(`/admin/payments/${p.id}/approve`, { admin_note: fd.get('admin_note') || null, fee_id: fd.get('fee_id') ? Number(fd.get('fee_id')) : null });
        toast('Payment approved — receipt issued'); route();
      } });
  });
  onClick(el, '[data-prej]', (d) => {
    const p = find(d.prej);
    modal({ title: `Reject ${p.student_name}'s payment?`, submit: 'Reject', danger: true,
      body: html`${input('admin_note', 'Reason shown to the student', '', { required: true, ph: 'e.g. Amount not received — please check the transaction ID' })}
        <div class="small muted">The payment and screenshot are kept. The student can send a corrected payment.</div>`,
      onSubmit: async (fd) => { await post(`/admin/payments/${p.id}/reject`, { admin_note: fd.get('admin_note') }); toast('Payment rejected'); route(); } });
  });
}
