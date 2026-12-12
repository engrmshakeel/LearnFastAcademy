import { html, mount, $, get, post, patch, put, del, fileUrl, uploadFile, toast, confirmBox, size, dur, showFormError, clearFormErrors } from '../core.js?v=15';
import { header, batch, isTeacher, needBatch, empty, nav } from '../app.js?v=15';
import { urlTabs, scopePicker, scopeFields, input, toggle, progressBar, setProgress, onClick, citations } from './_ui.js?v=15';

const A = '/app';

export async function library({ el, query }) {
  const tab = query.tab === 'videos' ? 'videos' : 'books';
  const b = batch();
  header({ title: isTeacher() ? 'Books & videos' : 'Library', sub: 'Study material for your batch', batchPicker: true,
    actions: isTeacher() ? html`<a class="btn tonal sm" href="${A}/library/${tab}/new" data-link>＋ ${tab === 'videos' ? 'Video' : 'Book / PDF'}</a>` : '' });
  if (!b) { mount(el, needBatch()); return; }
  const [list, subjects] = await Promise.all([get(tab === 'videos' ? '/videos' : '/materials', { batch_id: b.id }), get(`/batches/${b.id}/subjects`).catch(() => [])]);
  const draw = (q = '', subj = '') => {
    const f = list.filter((x) => (!q || (x.title + ' ' + (x.author || '') + ' ' + (x.chapter_title || '')).toLowerCase().includes(q.toLowerCase())) && (!subj || String(x.subject_id) === subj));
    mount($('#list', el), f.length ? html`<div class="grid">${f.map(tab === 'videos' ? videoCard : bookCard)}</div>`
      : empty(tab === 'videos' ? '🎬' : '📚', tab === 'videos' ? 'No video lessons yet' : 'No books yet', isTeacher() ? 'Use the ＋ button to add one.' : 'Your teacher has not added any yet.'));
  };
  mount(el, html`${urlTabs([['books', '📚 Books'], ['videos', '🎬 Videos']], tab)}
    <div class="row wrap" style="margin-bottom:12px"><input class="input grow" id="q" placeholder="Search title, author, chapter" style="min-width:200px">
      <select class="input" id="subj" style="width:auto"><option value="">All subjects</option>${subjects.map((s) => html`<option value="${s.id}">${s.name}</option>`)}</select></div>
    <div id="list"></div>`);
  const redraw = () => draw($('#q', el).value, $('#subj', el).value);
  $('#q', el).addEventListener('input', redraw); $('#subj', el).addEventListener('change', redraw);
  draw();
}

const bookCard = (m) => html`<a class="card row" href="${A}/library/books/${m.id}" data-link style="color:inherit;text-decoration:none;align-items:flex-start">
  <div class="bub ${m.kind === 'book' ? 'royal' : 'ocean'}">${m.kind === 'book' ? '📘' : '📄'}</div>
  <div class="grow"><div class="t">${m.title}</div><div class="s muted small">${[m.author, m.edition].filter(Boolean).join(' · ')}</div>
  <div class="small muted">${[m.subject_name, m.chapter_title, m.page_count ? m.page_count + ' pages' : '', size(m.size_bytes)].filter(Boolean).join(' · ')}</div></div></a>`;

const videoCard = (v) => {
  const p = v.duration_sec ? Math.min(1, (v.my_position_sec || 0) / v.duration_sec) : 0;
  return html`<a class="card" href="${A}/library/videos/${v.id}" data-link style="color:inherit;text-decoration:none">
    <div class="row" style="align-items:flex-start"><div class="bub rose">${v.my_completed ? '✔' : '▶'}</div>
    <div class="grow"><div class="t">${v.title}</div><div class="small muted">${[v.subject_name, v.chapter_title, v.duration_sec ? dur(v.duration_sec) : '', size(v.size_bytes)].filter(Boolean).join(' · ')}</div></div></div>
    ${p > 0 ? html`<div class="bar" style="margin-top:10px"><i style="width:${Math.round(p * 100)}%"></i></div>` : ''}</a>`;
};

// ------------------------------------------------------------------ PDF reader
export async function materialViewer({ el, params, query }) {
  const m = await get(`/materials/${params.id}`);
  header({ title: m.title, sub: [m.author, m.subject_name, m.chapter_title].filter(Boolean).join(' · '), back: '/library',
    actions: html`${isTeacher() ? html`<a class="btn tonal sm" href="${A}/library/books/${m.id}/edit" data-link>Edit</a>` : ''}<button class="btn tonal sm" id="dl">⬇ Download</button>` });
  const url = await fileUrl(m.file_id);
  mount(el, html`${m.description ? html`<p class="muted">${m.description}</p>` : ''}
    <iframe class="viewer" src="${url}#page=${Number(query.page) || 1}" title="${m.title}"></iframe>
    <p class="small muted" style="margin-top:8px">Can't see the book? <a href="${url}" target="_blank" rel="noopener">Open it in a new tab</a>.</p>
    ${citations(m.citations)}`);
  $('#dl').addEventListener('click', async () => { location.href = await fileUrl(m.file_id, true); });
}

// ------------------------------------------------------------------ video player
export async function videoPlayer({ el, params, isCurrent }) {
  const v = await get(`/videos/${params.id}`);
  header({ title: v.title, sub: [v.subject_name, v.chapter_title].filter(Boolean).join(' · '), back: '/library?tab=videos',
    actions: html`${isTeacher() ? html`<a class="btn tonal sm" href="${A}/library/videos/${v.id}/edit" data-link>Edit</a>` : ''}
      ${v.allow_download || isTeacher() ? html`<button class="btn tonal sm" id="dl">⬇ Download</button>` : ''}` });
  const url = await fileUrl(v.file_id);
  mount(el, html`<video class="player" controls playsinline preload="metadata" src="${url}" controlsList="${v.allow_download ? '' : 'nodownload'}"></video>
    ${v.markers?.length ? html`<div class="sec">Chapters in this video</div><div class="chips">${v.markers.map((mk) => html`<button class="chip" data-t="${mk.position_sec}">${dur(mk.position_sec)} · ${mk.title}</button>`)}</div>` : ''}
    ${v.description ? html`<div class="card prose" style="margin-top:12px">${v.description}</div>` : ''}${citations(v.citations)}`);
  const video = $('video', el);
  video.addEventListener('loadedmetadata', () => { if (v.my_position_sec > 5 && !v.my_completed) video.currentTime = v.my_position_sec; }, { once: true });
  onClick(el, '[data-t]', (d) => { video.currentTime = Number(d.t); video.play(); });
  $('#dl')?.addEventListener('click', async () => { location.href = await fileUrl(v.file_id, true); });
  if (isTeacher()) return;
  let last = -1;
  const save = (completed = false) => {
    const pos = Math.floor(video.currentTime || 0);
    if (!completed && Math.abs(pos - last) < 5) return;
    last = pos;
    put(`/videos/${v.id}/progress`, { position_sec: pos, completed }).catch(() => {});
  };
  const timer = setInterval(() => { if (!isCurrent()) { clearInterval(timer); save(); return; } if (!video.paused) save(); }, 15000);
  video.addEventListener('pause', () => save());
  video.addEventListener('ended', () => save(true));
}

// ------------------------------------------------------------------ editors (teacher)
export async function materialEditor({ el, params }) {
  const b = batch();
  const m = params.id ? await get(`/materials/${params.id}`) : { kind: 'book', batch_id: b?.id };
  header({ title: params.id ? 'Edit book' : 'Add a book or PDF', back: params.id ? `/library/books/${params.id}` : '/library' });
  if (!b && !params.id) { mount(el, needBatch()); return; }
  mount(el, html`<form class="card stack" novalidate>
    ${input('kind', 'Type', m.kind, { options: [['book', 'Textbook'], ['note', 'Notes'], ['pdf', 'Other PDF']] })}
    ${input('title', 'Title', m.title, { required: true })}
    <div class="form-grid">${input('author', 'Author', m.author)}${input('publisher', 'Publisher', m.publisher)}${input('edition', 'Edition', m.edition)}${input('page_count', 'Pages', m.page_count, { type: 'number' })}</div>
    ${scopeFields()}
    ${input('description', 'Description', m.description, { textarea: true, rows: 3 })}
    ${input('file', params.id ? 'Replace PDF (optional)' : 'PDF file', '', { type: 'file', accept: 'application/pdf' })}
    ${progressBar()}<div class="form-err"></div>
    <div class="row" style="justify-content:flex-end">${params.id ? html`<button type="button" class="btn ghost" id="delete" style="color:var(--error)">Delete</button>` : ''}<button class="btn">Save</button></div></form>`);
  const form = $('form', el);
  await scopePicker(form, m.batch_id, { subjectId: m.subject_id, chapterId: m.chapter_id });
  $('#delete')?.addEventListener('click', async () => {
    if (await confirmBox('Delete this book?', 'Students will no longer see it.')) { await del(`/materials/${m.id}`); toast('Book deleted'); nav('/library'); }
  });
  form.addEventListener('submit', async (e) => {
    e.preventDefault(); clearFormErrors(form); $('.form-err', form).innerHTML = '';
    const btn = $('button.btn:not(.ghost)', form); btn.disabled = true;
    try {
      const fd = new FormData(form), file = fd.get('file');
      const body = { batch_id: m.batch_id };
      for (const k of ['kind', 'title', 'author', 'publisher', 'edition', 'description']) body[k] = fd.get(k) || null;
      for (const k of ['page_count', 'subject_id', 'chapter_id']) body[k] = fd.get(k) ? Number(fd.get(k)) : null;
      if (file && file.size) body.file_id = (await uploadFile(file, 'material', (f) => setProgress(form, f))).id;
      else if (!params.id) throw { fields: { file: 'Choose a PDF file.' } };
      const saved = params.id ? await patch(`/materials/${m.id}`, body) : await post('/materials', body);
      toast('Saved'); nav(`/library/books/${saved.id}`);
    } catch (err) { showFormError(form, err); btn.disabled = false; }
  });
}

export async function videoEditor({ el, params }) {
  const b = batch();
  const v = params.id ? await get(`/videos/${params.id}`) : { batch_id: b?.id, allow_download: true };
  header({ title: params.id ? 'Edit video' : 'Upload a video lesson', back: params.id ? `/library/videos/${params.id}` : '/library?tab=videos' });
  if (!b && !params.id) { mount(el, needBatch()); return; }
  mount(el, html`<form class="card stack" novalidate>
    ${input('title', 'Title', v.title, { required: true })}
    ${scopeFields()}
    ${input('description', 'Description', v.description, { textarea: true, rows: 3 })}
    ${toggle('allow_download', 'Students can download', v.allow_download, 'For watching offline in the app')}
    ${input('file', params.id ? 'Replace video (optional)' : 'Video file (MP4 recommended, up to 2 GB)', '', { type: 'file', accept: 'video/*' })}
    ${progressBar()}<p class="small muted" id="upmsg"></p><div class="form-err"></div>
    <div class="row" style="justify-content:flex-end">${params.id ? html`<button type="button" class="btn ghost" id="delete" style="color:var(--error)">Delete</button>` : ''}<button class="btn">Save</button></div></form>`);
  const form = $('form', el);
  await scopePicker(form, v.batch_id, { subjectId: v.subject_id, chapterId: v.chapter_id });
  $('#delete')?.addEventListener('click', async () => {
    if (await confirmBox('Delete this video?', 'Students will no longer see it.')) { await del(`/videos/${v.id}`); toast('Video deleted'); nav('/library?tab=videos'); }
  });
  form.addEventListener('submit', async (e) => {
    e.preventDefault(); clearFormErrors(form); $('.form-err', form).innerHTML = '';
    const btn = $('button.btn:not(.ghost)', form); btn.disabled = true;
    try {
      const fd = new FormData(form), file = fd.get('file');
      const body = { batch_id: v.batch_id, title: fd.get('title'), description: fd.get('description') || null, allow_download: fd.get('allow_download') === 'on' };
      for (const k of ['subject_id', 'chapter_id']) body[k] = fd.get(k) ? Number(fd.get(k)) : null;
      if (file && file.size) {
        body.duration_sec = await videoDuration(file);
        $('#upmsg').textContent = `Uploading ${size(file.size)} — keep this page open…`;
        body.file_id = (await uploadFile(file, 'video', (f) => { setProgress(form, f); $('#upmsg').textContent = `Uploading… ${Math.round(f * 100)}%`; })).id;
      } else if (!params.id) throw { fields: { file: 'Choose a video file.' } };
      const saved = params.id ? await patch(`/videos/${v.id}`, body) : await post('/videos', body);
      toast('Video saved'); nav(`/library/videos/${saved.id}`);
    } catch (err) { showFormError(form, err); btn.disabled = false; $('#upmsg').textContent = ''; }
  });
}
function videoDuration(file) {
  return new Promise((res) => {
    const vid = document.createElement('video'); vid.preload = 'metadata';
    vid.onloadedmetadata = () => { URL.revokeObjectURL(vid.src); res(Math.round(vid.duration) || undefined); };
    vid.onerror = () => res(undefined);
    vid.src = URL.createObjectURL(file);
  });
}
