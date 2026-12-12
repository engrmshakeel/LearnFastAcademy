// v1.8 public page for links sent to parents on WhatsApp: one invoice, receipt or progress report, printable / saveable
// as PDF. The link carries a server signature and an expiry; nothing here needs signing in and no phone numbers are shown.
const esc = (v) => String(v ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const rs = (n) => 'Rs ' + Number(n || 0).toLocaleString('en-PK', { maximumFractionDigits: 2 });
const day = (s) => { if (!s) return ''; const d = new Date(String(s).replace(' ', 'T')); return isNaN(d) ? esc(s) : d.toLocaleDateString('en-PK', { day: 'numeric', month: 'short', year: 'numeric' }); };
const month = (p) => { if (!p) return ''; const [y, m] = String(p).split('-'); return new Date(Number(y), Number(m) - 1, 1).toLocaleDateString('en-PK', { month: 'long', year: 'numeric' }); };
const kv = (rows) => `<dl class="kv">${rows.filter(([, v]) => v !== null && v !== undefined && v !== '').map(([k, v]) => `<dt>${esc(k)}</dt><dd>${v}</dd>`).join('')}</dl>`;
const root = document.getElementById('doc');

function page(title, body, a) {
  const wa = a.whatsapp ? `WhatsApp ${esc(a.whatsapp)}` : '';
  document.title = `${title} — Learn Fast Academy`;
  root.innerHTML = `<div class="card print-sheet">
    <div class="spread" style="align-items:flex-start"><div><div class="t" style="font-size:1.3rem">Learn Fast Academy</div>
      <div class="small muted">${esc(a.website || 'learnfastacademy.site')}${wa ? ' · ' + wa : ''}</div></div>
      <div style="text-align:right"><div class="t">${esc(title.toUpperCase())}</div></div></div>${body}
    <div class="row wrap no-print" style="justify-content:flex-end;margin-top:16px">
      ${a.whatsapp_intl ? `<a class="btn ghost" href="https://wa.me/${esc(a.whatsapp_intl)}" rel="noopener">💬 Message the academy</a>` : ''}
      <button class="btn tonal" id="print">🖨 Print / save as PDF</button></div></div>
    <p class="small muted no-print" style="text-align:center">This page was shared by Learn Fast Academy. The link stops working after 60 days.</p>`;
  document.getElementById('print').addEventListener('click', () => window.print());
}

const student = (s) => [['Student', esc(s.name)], ['Student ID', esc(s.student_code)], ['Roll no.', esc(s.roll_no)], ['Class', esc(s.class)],
  ['Batch', esc(s.batch)], ['Parent / Guardian', esc(s.parent_name)]];

function invoice(d) {
  const i = d.invoice, st = { due: 'Unpaid', paid: 'Paid ✅', waived: 'Waived' }[i.status] || i.status;
  const accounts = i.status === 'due' && d.academy.payment_accounts?.length
    ? `<div class="sec">How to pay</div>${d.academy.payment_accounts.map((x) => kv([[x.label, `<span class="mono">${esc(x.number)}</span>`], ['Account title', esc(x.title)]])).join('')}
       <p class="small muted">After paying, send the payment screenshot in the Learn Fast Academy app (Fees &amp; Payments).</p>` : '';
  const pays = d.payments?.length ? `<div class="sec">Payments received</div><table><tr><th>Date</th><th>Receipt</th><th>Method</th><th>Amount</th></tr>
      ${d.payments.map((p) => `<tr><td>${day(p.paid_on)}</td><td>${esc(p.receipt_no)}</td><td>${esc(p.method)}</td><td>${rs(p.amount)}</td></tr>`).join('')}</table>` : '';
  page('Fee invoice', kv([['Invoice no.', esc(i.invoice_no)], ['Issued', day(i.issued_at)], ...student(d.student), ['Month', month(i.period)],
    ['Class / batch', esc(i.batch_name)], ['Amount', rs(i.amount)], ['Paid', rs(i.paid_amount)],
    ['Balance due', `<span class="share-total">${rs(i.balance)}</span>`], ['Due date', day(i.due_date)], ['Status', esc(st)]]) + pays + accounts, d.academy);
}

function receipt(d) {
  const p = d.payment;
  page('Payment receipt', kv([['Receipt no.', esc(p.receipt_no)], ['Payment reference', esc(p.ref)], ['Date verified', day(p.approved_at)], ...student(d.student),
    ['Invoice', esc(p.invoice_no)], ['Month', month(p.period)], ['Amount received', `<span class="share-total">${rs(p.amount)}</span>`],
    ['Payment method', esc(p.method)], ['Transaction ID', esc(p.txn_ref)], ['Payment date', day(p.paid_on)],
    ['Remaining balance', p.invoice_balance === null ? '' : p.invoice_balance > 0 ? rs(p.invoice_balance) : 'Nothing — invoice fully paid ✅']]), d.academy);
}

function report(d) {
  const r = d.report, a = r.attendance;
  const tests = r.tests.length ? `<table><tr><th>Test</th><th>Date</th><th>Score</th><th>%</th></tr>${r.tests.map((t) => `<tr><td>${esc(t.title)}</td><td>${day(t.date)}</td>
      <td>${t.score === null ? '—' : esc(+t.score.toFixed(2)) + ' / ' + esc(+Number(t.max_score).toFixed(2))}</td><td>${t.percent === null ? '—' : Math.round(t.percent) + '%'}${t.passed === false ? ' ⚠️' : ''}</td></tr>`).join('')}</table>`
    : '<p class="small muted">No tests taken yet.</p>';
  page('Progress report', kv([...student(d.student), ['Report period', esc(r.period)], ['Prepared', day(r.generated_at)]])
    + `<div class="sec">Attendance</div>` + kv([['Classes', a.total ? `${a.present} present out of ${a.total} (${a.percent}%)` : 'No classes marked yet'], ['Absent', a.total ? String(a.absent) : '']])
    + `<div class="sec">Recent tests</div>${tests}`
    + `<div class="sec">Fees</div>` + kv([['Balance due', r.fee_balance > 0 ? `${rs(r.fee_balance)} (${r.invoices_due} invoice${r.invoices_due === 1 ? '' : 's'})` : 'Nothing due ✅']]), d.academy);
}

async function main() {
  const q = new URLSearchParams(location.search);
  const kind = q.get('k'), id = q.get('id');
  if (!['invoice', 'receipt', 'report'].includes(kind) || !/^\d+$/.test(id || '')) throw new Error('This link is not complete. Ask the academy to send it again.');
  const res = await fetch(`/api/share/${kind}/${id}?e=${encodeURIComponent(q.get('e') || '')}&t=${encodeURIComponent(q.get('t') || '')}`, { headers: { Accept: 'application/json' } });
  const body = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(body?.error?.message || (res.status === 404 ? 'This document was not found. Ask the academy to send the link again.' : 'Could not load the document. Please try again.'));
  const a = body.academy || {};
  a.whatsapp_intl = (() => { let n = String(a.whatsapp || '').replace(/\D/g, ''); if (n.startsWith('03') && n.length === 11) n = '92' + n.slice(1); return n.length >= 10 ? n : ''; })();
  ({ invoice, receipt, report })[kind](body);
}
main().catch((e) => { root.innerHTML = `<div class="card"><div class="t">Learn Fast Academy</div><p>${esc(e.message)}</p></div>`; });
