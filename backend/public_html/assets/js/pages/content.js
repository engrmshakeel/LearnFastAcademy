import { html, mount, $, get, post, patch, del, modal, toast, confirmBox, ago, fmtDate } from '../core.js?v=27';
import { header, batch, isTeacher, isAdmin, needBatch, empty, route, state } from '../app.js?v=27';
import { onClick, input } from './_ui.js?v=27';

const A = '/app';
const COLORS = ['ocean', 'grape', 'sunset', 'mint', 'rose', 'royal'];

export async function content({ el }) {
  const b = batch();
  header({ title: 'Syllabus', sub: 'Subjects and chapters', batchPicker: true,
    actions: isTeacher() && b ? html`<button class="btn tonal sm" id="addSubject">＋ Subject</button>` : '' });
  if (!b) { mount(el, needBatch()); return; }
  const subjects = await get(`/batches/${b.id}/subjects`);
  const chapters = await Promise.all(subjects.map((s) => get(`/subjects/${s.id}/chapters`).catch(() => [])));
  mount(el, html`
    ${isTeacher() ? html`<div class="row wrap" style="margin-bottom:12px">
      <a class="btn outline sm" href="${A}/library" data-link>📚 Books & videos</a><a class="btn outline sm" href="${A}/batches/${b.id}" data-link>🗂️ Batch details</a></div>` : ''}
    ${subjects.length ? subjects.map((s, i) => html`<div class="card" style="margin-top:12px">
      <div class="spread"><div class="row"><div class="bub ${COLORS[i % COLORS.length]}">${s.name.slice(0, 1)}</div>
        <div><div class="t">${s.name}</div><div class="small muted">${chapters[i].length} chapter(s)${s.teacher_name ? ' · 🧑‍🏫 ' + s.teacher_name : ''}</div></div></div>
        ${isTeacher() ? html`<div class="row">${isAdmin() ? html`<button class="btn ghost sm" data-tch="${s.id}">🧑‍🏫 Teacher</button>` : ''}<button class="btn ghost sm" data-addch="${s.id}">＋ Chapter</button>
          <button class="btn ghost sm" data-delsub="${s.id}" data-name="${s.name}" style="color:var(--error)">Delete</button></div>` : ''}</div>
      <div style="margin-top:8px">${chapters[i].map((c, j) => html`<a class="li" href="${A}/chapters/${c.id}" data-link style="padding-left:4px">
          <span class="badge">${j + 1}</span><div class="grow"><div class="t">${c.title}</div>
          <div class="s">${c.material_count} book(s) · ${c.video_count} video(s)${c.tags?.length ? ' · ' + c.tags.join(', ') : ''}</div></div>›</a>`)}
        ${chapters[i].length ? '' : html`<p class="small muted" style="margin:8px 0 0">No chapters yet.</p>`}</div></div>`)
    : empty('📚', 'No subjects yet', isTeacher() ? 'Add subjects (e.g. Physics) and their chapters.' : 'Your teacher has not set up the syllabus yet.')}`);

  // v1.4: each subject has a usual teacher; the admin confirms or changes it per student when approving join requests.
  const teachers = isAdmin() ? await get('/admin/teachers').catch(() => []) : [];
  // v1.5: every subject has a teacher (the person who adds it, unless the admin picks someone else).
  const teacherSel = (cur) => html`<label class="field"><span>Teacher</span><select class="input" name="teacher_id" required>
    ${teachers.map((t) => html`<option value="${t.id}" ${t.id === (cur ?? state.user?.id) ? 'selected' : ''}>${t.name}${t.is_admin ? ' (admin)' : ''}</option>`)}</select>
    <div class="hint">New students in this class get this teacher. You can choose another teacher per student when you approve them.</div></label>`;
  $('#addSubject')?.addEventListener('click', () => modal({ title: 'New subject', body: html`${input('name', 'Subject name', '', { required: true, ph: 'e.g. Physics' })}${isAdmin() ? teacherSel(null) : ''}`,
    onSubmit: async (fd) => {
      const body = { name: fd.get('name') };
      if (isAdmin() && fd.get('teacher_id')) body.teacher_id = Number(fd.get('teacher_id'));
      await post(`/batches/${b.id}/subjects`, body); toast('Subject added'); route();
    } }));
  onClick(el, '[data-tch]', (d) => {
    const s = subjects.find((x) => String(x.id) === d.tch);
    modal({ title: `${s.name} teacher`, body: html`${teacherSel(s.teacher_id)}<div class="small muted">Students who already joined keep their own teacher; change those on each student's page in Admin.</div>`,
      onSubmit: async (fd) => { await patch(`/subjects/${s.id}`, { teacher_id: Number(fd.get('teacher_id')) }); toast('Teacher saved'); route(); } });
  });
  onClick(el, '[data-addch]', (d) => modal({ title: 'New chapter', body: html`${input('title', 'Chapter title', '', { required: true })}
      ${input('tags', 'Topics (comma separated, optional)', '', { ph: 'units, vectors' })}`,
    onSubmit: async (fd) => {
      await post(`/subjects/${d.addch}/chapters`, { title: fd.get('title'), tags: String(fd.get('tags') || '').split(',').map((t) => t.trim()).filter(Boolean) });
      toast('Chapter added'); route();
    } }));
  onClick(el, '[data-delsub]', async (d) => {
    if (await confirmBox(`Delete ${d.name}?`, 'Its chapters are deleted too. Books and videos stay in the library.')) { await del(`/subjects/${d.delsub}`); toast('Subject deleted'); route(); }
  });
}

export async function chapter({ el, params }) {
  const [c, doubts] = await Promise.all([get(`/chapters/${params.id}/content`), get(`/chapters/${params.id}/doubts`).catch(() => [])]);
  const ch = c.chapter;
  header({ title: ch.title, sub: (ch.tags || []).join(' · '), back: '/content',
    actions: isTeacher() ? html`<button class="btn tonal sm" id="rename">Edit</button><button class="btn tonal sm" id="delch">Delete</button>` : '' });
  const list = (items, ic, g, href) => items.length ? items.map((x) => html`<a class="li" href="${A}/${href}/${x.id}" data-link><div class="bub sm ${g}">${ic}</div><div class="grow t">${x.title}</div>›</a>`)
    : html`<div class="li s">Nothing yet.</div>`;
  mount(el, html`
    <div class="grid">
      <div><div class="sec">📚 Books</div><div class="card flush">${list(c.materials, '📘', 'royal', 'library/books')}</div></div>
      <div><div class="sec">🎬 Videos</div><div class="card flush">${list(c.videos, '▶', 'rose', 'library/videos')}</div></div>
      <div><div class="sec">📝 Homework</div><div class="card flush">${list(c.assignments, '📝', 'sunset', 'assignments')}</div></div>
      <div><div class="sec">❓ Tests</div><div class="card flush">${list(c.tests, '✍️', 'grape', 'tests')}</div></div>
    </div>
    <div class="sec">💡 Doubts <button class="btn tonal sm" id="ask">Ask a doubt</button></div>
    <div class="card flush">${doubts.length ? doubts.map((d) => html`<a class="li" href="${A}/doubts/${d.id}" data-link><div class="bub sm ${d.is_resolved ? 'mint' : 'sunset'}">${d.is_resolved ? '✔' : '?'}</div>
        <div class="grow"><div class="t">${d.title}</div><div class="s">${d.author_name} · ${ago(d.created_at)} · ${d.reply_count} repl${d.reply_count === 1 ? 'y' : 'ies'}</div></div>›</a>`)
      : html`<div class="li s">No doubts yet. Stuck on something? Ask here.</div>`}</div>`);
  $('#ask').addEventListener('click', () => modal({ title: 'Ask a doubt', submit: 'Post', body: html`${input('title', 'Short question', '', { required: true })}${input('body', 'Details', '', { textarea: true, required: true })}`,
    onSubmit: async (fd) => { const d = await post(`/chapters/${ch.id}/doubts`, { title: fd.get('title'), body: fd.get('body') }); toast('Doubt posted'); history.pushState(null, '', `${A}/doubts/${d.id}`); route(); } }));
  $('#rename')?.addEventListener('click', () => modal({ title: 'Edit chapter', body: html`${input('title', 'Title', ch.title, { required: true })}${input('tags', 'Topics (comma separated)', (ch.tags || []).join(', '))}`,
    onSubmit: async (fd) => { await patch(`/chapters/${ch.id}`, { title: fd.get('title'), tags: String(fd.get('tags') || '').split(',').map((t) => t.trim()).filter(Boolean) }); toast('Saved'); route(); } }));
  $('#delch')?.addEventListener('click', async () => {
    if (await confirmBox('Delete this chapter?', 'Doubts in it are deleted too.')) { await del(`/chapters/${ch.id}`); toast('Chapter deleted'); history.pushState(null, '', `${A}/content`); route(); }
  });
}

export async function doubt({ el, params }) {
  const d = await get(`/doubts/${params.id}`);
  const mine = d.author_name === state.user?.name;
  header({ title: d.title, sub: `${d.author_name} · ${fmtDate(d.created_at, true)}`, back: d.chapter_id ? `/chapters/${d.chapter_id}` : '/content',
    actions: html`${(isTeacher() || mine) && !d.is_resolved ? html`<button class="btn tonal sm" id="resolve">Mark solved</button>` : ''}
      ${isTeacher() || mine ? html`<button class="btn tonal sm" id="del">Delete</button>` : ''}` });
  const bubble = (x) => html`<div class="msg ${x.author_name === state.user?.name ? 'me' : ''}" style="max-width:100%">
    ${x.author_name === state.user?.name ? '' : html`<div class="who">${x.author_name}${x.author_role !== 'student' ? ' · Teacher' : ''}</div>`}
    <div class="prose">${x.body}</div><div class="time">${ago(x.created_at)}</div></div>`;
  mount(el, html`${d.is_resolved ? html`<div class="banner ok" style="margin-bottom:12px">✔ This doubt is solved.</div>` : ''}
    <div class="chat">${bubble(d)}${(d.replies || []).map(bubble)}</div>
    <form class="composer" id="reply"><textarea class="input grow" name="body" rows="2" placeholder="Write a reply…" required></textarea><button class="btn">Send</button></form>`);
  $('#reply').addEventListener('submit', async (e) => {
    e.preventDefault(); const t = e.target.body.value.trim(); if (!t) return;
    await post(`/doubts/${d.id}/replies`, { body: t }); route();
  });
  $('#resolve')?.addEventListener('click', async () => { await patch(`/doubts/${d.id}`, { is_resolved: true }); toast('Marked as solved'); route(); });
  $('#del')?.addEventListener('click', async () => { if (await confirmBox('Delete this doubt?', 'Replies are deleted too.')) { await del(`/doubts/${d.id}`); history.back(); } });
}
