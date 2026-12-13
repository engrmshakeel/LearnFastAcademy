// v1.8 WhatsApp to parents (free "one tap" route, no WhatsApp API): the server writes the message with a signed link to
// a printable invoice / receipt / report and picks the parent's number; WhatsApp opens with the chat and text ready,
// and the admin presses Send. Nothing is sent automatically.
import { html, post, toast } from '../core.js?v=26';
import { onClick } from './_ui.js?v=26';

const KIND = { invoice: 'invoice', receipt: 'receipt', report: 'progress report' };

/** A small green button; wire it with wireWhatsApp(root). */
export const waBtn = (kind, id, label = 'WhatsApp') =>
  html`<button type="button" class="btn ghost sm wa-btn" data-wa="${kind}:${id}" title="Send the ${KIND[kind]} to the parent on WhatsApp">🟢 ${label}</button>`;

export async function sendWhatsApp(kind, id) {
  // Open the tab first so pop-up blockers allow it; point it at WhatsApp when the message is ready.
  const w = window.open('', '_blank');
  try {
    const r = await post('/admin/whatsapp/prepare', { kind, id: Number(id) });
    if (w) { w.opener = null; w.location.href = r.wa_url; } else location.href = r.wa_url;
    toast(r.to ? `WhatsApp opened for ${r.to_label.toLowerCase()} +${r.to}. Press Send in WhatsApp.`
      : `No parent number saved for ${r.student_name}. Choose the chat in WhatsApp.`, !r.to);
  } catch (e) {
    w?.close();
    toast(e.message, true);
  }
}

export function wireWhatsApp(root) {
  onClick(root, '[data-wa]', (d) => { const [kind, id] = d.wa.split(':'); sendWhatsApp(kind, id); });
}
