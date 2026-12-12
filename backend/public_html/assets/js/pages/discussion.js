import { html, mount, $, $$, get, post, del, toast, fmtTime, fmtDate } from '../core.js?v=21';
import { header, batch, isTeacher, needBatch, empty } from '../app.js?v=21';

/** Students discussion room: one chat per batch. New messages every 8 s while the page is open. */
export async function discussion({ el, isCurrent }) {
  const b = batch();
  header({ title: 'Discussion room', sub: b ? b.name : 'Choose a batch', batchPicker: true });
  if (!b) { mount(el, needBatch()); return; }
  let page;
  try { page = await get('/discussions', { batch_id: b.id }); }
  catch (e) { mount(el, empty('🔒', e.message)); return; }
  let msgs = page.messages, canPost = page.can_post, hasOlder = msgs.length >= 60, replyTo = null, round = 0;

  mount(el, html`<div id="pinned"></div><div id="older"></div><div class="chat" id="chat" aria-live="polite"></div>
    <div id="replybar"></div>
    ${canPost ? html`<form class="composer" id="composer"><textarea class="input grow" name="body" rows="1" maxlength="2000" placeholder="Message your class…" aria-label="Message"></textarea><button class="btn">Send ➤</button></form>`
      : html`<div class="banner info" style="margin-top:12px">🔒 Only teachers can write here right now.</div>`}`);

  const bubble = (m) => html`<div class="msg ${m.is_mine ? 'me' : ''}" data-id="${m.id}" tabindex="0">
    ${m.is_mine ? '' : html`<div class="who">${m.author_name}${m.author_role !== 'student' ? html` <span class="badge info">${m.author_role === 'admin' ? 'Admin' : 'Teacher'}</span>` : ''}</div>`}
    ${m.reply_preview ? html`<div class="quote"><b>${m.reply_author}</b><br>${m.reply_preview}</div>` : ''}
    ${m.is_deleted ? html`<i class="small" style="opacity:.75">Message removed</i>` : html`<div class="prose">${m.body}</div>`}
    <div class="time">${m.is_pinned ? '📌 ' : ''}${fmtTime(m.created_at)}</div>
    ${m.is_deleted ? '' : html`<div class="acts"><button data-act="reply" title="Reply">↩</button><button data-act="copy" title="Copy">⧉</button>
      ${isTeacher() ? html`<button data-act="pin" title="${m.is_pinned ? 'Unpin' : 'Pin'}">📌</button>` : ''}
      ${isTeacher() || m.is_mine ? html`<button data-act="del" title="Delete">🗑</button>` : ''}</div>`}</div>`;

  const draw = (scroll = true) => {
    let lastDay = '';
    mount($('#chat', el), msgs.length ? html`${msgs.map((m) => { const day = fmtDate(m.created_at); const sep = day !== lastDay; lastDay = day;
      return html`${sep ? html`<div class="small muted" style="text-align:center;margin:8px 0">${day}</div>` : ''}${bubble(m)}`; })}`
      : empty('💬', 'Say hello 👋', 'Ask questions, share tips and help your classmates. Be kind — teachers can see every message.'));
    const pin = [...msgs].reverse().find((m) => m.is_pinned && !m.is_deleted);
    mount($('#pinned', el), pin ? html`<div class="banner ok" style="margin-bottom:10px">📌 <span><b>${pin.author_name}:</b> ${pin.body}</span></div>` : '');
    mount($('#older', el), hasOlder ? html`<button class="btn ghost block" id="loadOlder">Load earlier messages</button>` : '');
    $('#loadOlder', el)?.addEventListener('click', async () => {
      const p = await get('/discussions', { batch_id: b.id, before_id: msgs[0]?.id });
      msgs = dedupe([...p.messages, ...msgs]); hasOlder = p.messages.length >= 60; draw(false);
    });
    if (scroll) window.scrollTo({ top: document.body.scrollHeight, behavior: 'smooth' });
  };
  const dedupe = (list) => [...new Map(list.map((m) => [m.id, m])).values()].sort((a, c) => a.id - c.id);
  const drawReply = () => mount($('#replybar', el), replyTo ? html`<div class="banner info" style="margin-top:8px">↩ <span class="grow ellipsis">Replying to <b>${replyTo.author_name}</b>: ${replyTo.body}</span><button class="icon-btn" id="cancelReply" aria-label="Cancel reply">✕</button></div>` : '');

  $('#chat', el).addEventListener('click', async (e) => {
    const btn = e.target.closest('[data-act]'); if (!btn) return;
    const m = msgs.find((x) => x.id === Number(btn.closest('.msg').dataset.id));
    if (btn.dataset.act === 'reply') { replyTo = m; drawReply(); $('#cancelReply', el)?.addEventListener('click', () => { replyTo = null; drawReply(); }); $('#composer textarea', el)?.focus(); }
    if (btn.dataset.act === 'copy') { try { await navigator.clipboard.writeText(m.body); toast('Copied'); } catch { /* ignore */ } }
    if (btn.dataset.act === 'pin') { const r = await post(`/discussions/${m.id}/pin`); msgs = dedupe([...msgs.filter((x) => x.id !== r.id), r]); draw(false); }
    if (btn.dataset.act === 'del') { await del(`/discussions/${m.id}`); m.is_deleted = true; m.body = ''; draw(false); toast('Message removed'); }
  });

  const form = $('#composer', el);
  if (form) {
    const ta = form.body;
    ta.addEventListener('keydown', (e) => { if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); form.requestSubmit(); } });
    ta.addEventListener('input', () => { ta.style.height = 'auto'; ta.style.height = Math.min(160, ta.scrollHeight) + 'px'; });
    form.addEventListener('submit', async (e) => {
      e.preventDefault(); const text = ta.value.trim(); if (!text) return;
      const btn = $('button', form); btn.disabled = true;
      try { const m = await post('/discussions', { batch_id: b.id, body: text, reply_to: replyTo?.id ?? null }); msgs = dedupe([...msgs, m]); ta.value = ''; ta.style.height = ''; replyTo = null; drawReply(); draw(); }
      catch (err) { toast(err.message, true); }
      finally { btn.disabled = false; ta.focus(); }
    });
  }
  draw();

  const timer = setInterval(async () => {
    if (!isCurrent()) { clearInterval(timer); return; }
    if (document.hidden) return;
    try {
      if (++round % 4 === 0) { const p = await get('/discussions', { batch_id: b.id }); msgs = dedupe([...msgs.filter((m) => m.id < (p.messages[0]?.id ?? Infinity)), ...p.messages]); canPost = p.can_post; draw(false); return; }
      const last = msgs[msgs.length - 1]?.id;
      const p = await get('/discussions', { batch_id: b.id, after_id: last });
      if (p.messages.length) { const nearBottom = innerHeight + scrollY > document.body.scrollHeight - 200; msgs = dedupe([...msgs, ...p.messages]); draw(nearBottom); }
    } catch { /* offline — try again next round */ }
  }, 8000);
}
