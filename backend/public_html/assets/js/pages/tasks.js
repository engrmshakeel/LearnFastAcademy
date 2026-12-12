import { html, mount, $, $$, get, post, patch, put, del, fileUrl, uploadFile, toast, confirmBox, fmtDate, pct, showFormError, clearFormErrors, toLocalInput, fromLocalInput, size } from '../core.js?v=17';
import { header, batch, isTeacher, needBatch, empty, nav, route } from '../app.js?v=17';
import { urlTabs, scopePicker, scopeFields, input, toggle, progressBar, setProgress, citations } from './_ui.js?v=17';

const A = '/app';
const STATUS = { pending: ['To do', 'info'], overdue: ['Overdue', 'bad'], submitted: ['Submitted', 'ok'], late: ['Submitted late', 'warn'], reviewed: ['Checked', 'ok'] };
export const statusBadge = (s) => { const [l, c] = STATUS[s] || [s, '']; return html`<span class="badge ${c}">${l}</span>`; };

export async function tasks({ el, query }) {
  const tab = query.tab === 'tests' ? 'tests' : 'homework';
  const b = batch();
  header({ title: 'Tasks', sub: 'Homework, tests & MCQs', batchPicker: true,
    actions: isTeacher() ? html`<a class="btn tonal sm" href="${A}/${tab === 'tests' ? 'tests' : 'assignments'}/new" data-link>＋ ${tab === 'tests' ? 'Test' : 'Homework'}</a>` : '' });
  if (!b) { mount(el, needBatch()); return; }
  const list = await get(tab === 'tests' ? '/tests' : '/assignments', { batch_id: b.id });
  const rows = tab === 'tests' ? list.map(testRow) : list.map(assignmentRow);
  mount(el, html`${urlTabs([['homework', '📝 Homework'], ['tests', '❓ Tests & MCQs']], tab)}
    ${list.length ? html`<div class="card flush">${rows}</div>` : empty(tab === 'tests' ? '❓' : '📝', tab === 'tests' ? 'No tests yet' : 'No homework yet',
      isTeacher() ? 'Use the ＋ button to create one.' : 'Nothing to do right now 🎉')}`);
}

const assignmentRow = (a) => html`<a class="li" href="${A}/assignments/${a.id}${isTeacher() ? '/submissions' : ''}" data-link><div class="bub sunset">📝</div>
  <div class="grow"><div class="t">${a.title}</div><div class="s">Due ${fmtDate(a.due_at, true)}${a.subject_name ? ' · ' + a.subject_name : ''}${a.max_marks ? ' · ' + a.max_marks + ' marks' : ''}</div></div>
  ${isTeacher() ? html`<span class="badge info">${a.submitted_count}/${a.student_count} submitted</span>` : html`${statusBadge(a.my_status)}${a.my_marks != null ? html` <span class="badge">${a.my_marks}</span>` : ''}`}</a>`;

const STATE = { draft: ['Draft', ''], upcoming: ['Upcoming', 'info'], open: ['Open', 'ok'], closed: ['Closed', 'bad'] };
const testRow = (t) => html`<a class="li" href="${A}/tests/${t.id}" data-link><div class="bub grape">✍️</div>
  <div class="grow"><div class="t">${t.title}</div><div class="s">${t.question_count} questions · ${t.duration_min} min${t.subject_name ? ' · ' + t.subject_name : ''}${t.available_from ? ' · opens ' + fmtDate(t.available_from, true) : ''}</div></div>
  ${!isTeacher() && t.my_status === 'submitted' ? html`<span class="badge ok">${pct(t.my_percent)}</span>` : html`<span class="badge ${(STATE[t.state] || [])[1]}">${(STATE[t.state] || [t.state])[0]}</span>`}
  ${isTeacher() ? html`<span class="small muted">${t.attempt_count} attempts</span>` : ''}</a>`;

// ------------------------------------------------------------------ assignment (student view + teacher summary)
export async function assignment({ el, params }) {
  const a = await get(`/assignments/${params.id}`);
  header({ title: a.title, sub: `Due ${fmtDate(a.due_at, true)}${a.max_marks ? ' · ' + a.max_marks + ' marks' : ''}`, back: '/tasks',
    actions: isTeacher() ? html`<a class="btn tonal sm" href="${A}/assignments/${a.id}/edit" data-link>Edit</a><a class="btn tonal sm" href="${A}/assignments/${a.id}/submissions" data-link>Submissions</a>` : '' });
  const sub = !isTeacher() && a.my_submission_id ? await get(`/submissions/${a.my_submission_id}`).catch(() => null) : null;
  mount(el, html`<div class="card">${!isTeacher() ? html`<div style="margin-bottom:8px">${statusBadge(a.my_status)}</div>` : ''}
      ${a.instructions ? html`<div class="prose">${a.instructions}</div>` : html`<p class="muted">No written instructions.</p>`}
      ${a.prompt_file_id ? html`<button class="btn outline sm" id="prompt" style="margin-top:10px">📎 Open attached question paper</button>` : ''}${citations(a.citations)}</div>
    ${sub ? submissionCard(sub) : ''}
    ${!isTeacher() && a.my_status !== 'reviewed' ? html`<div class="sec">${sub ? 'Submit again' : 'Submit your work'}</div>
      <form class="card stack" id="submit" novalidate>
        ${!a.allow_late && a.my_status === 'overdue' ? html`<div class="banner error">The due date has passed and late work is not accepted.</div>` : ''}
        ${input('files', 'Photos or PDF of your work (in page order)', '', { type: 'file', accept: 'image/*,application/pdf' })}
        ${input('note', 'Note for your teacher (optional)', '', { textarea: true, rows: 2 })}
        ${progressBar()}<div class="form-err"></div><button class="btn">Submit</button></form>` : ''}`);
  const f = $('[name=files]', el); if (f) f.multiple = true;
  $('#prompt')?.addEventListener('click', async () => window.open(await fileUrl(a.prompt_file_id), '_blank', 'noopener'));
  bindFileLinks(el);
  const form = $('#submit', el);
  form?.addEventListener('submit', async (e) => {
    e.preventDefault(); clearFormErrors(form); $('.form-err', form).innerHTML = '';
    const files = [...f.files];
    if (!files.length) { showFormError(form, { fields: { files: 'Choose at least one photo or PDF.' } }); return; }
    const btn = $('button.btn', form); btn.disabled = true;
    try {
      const ids = [];
      for (let i = 0; i < files.length; i++) { ids.push((await uploadFile(files[i], 'submission', (p) => setProgress(form, (i + p) / files.length))).id); }
      await put(`/assignments/${a.id}/submission`, { file_ids: ids, note: form.note.value || null });
      toast('Submitted ✔'); route();
    } catch (err) { showFormError(form, err); btn.disabled = false; }
  });
}

function submissionCard(s) {
  return html`<div class="sec">Your submission</div><div class="card stack">
    <div class="spread"><span>${statusBadge(s.status)} <span class="small muted">${fmtDate(s.submitted_at, true)}</span></span>
      ${s.marks != null ? html`<span class="badge ok" style="font-size:1rem">${s.marks}${s.max_marks ? ' / ' + s.max_marks : ''}${s.grade ? ' · ' + s.grade : ''}</span>` : ''}</div>
    ${s.note ? html`<div class="small"><b>Note:</b> ${s.note}</div>` : ''}
    ${s.feedback ? html`<div class="banner info"><span><b>Teacher feedback:</b><br><span class="prose">${s.feedback}</span></span></div>` : ''}
    <div class="chips">${s.files.map((x, i) => html`<button class="chip" data-file="${x.id}">📎 Page ${i + 1} · ${size(x.size_bytes)}</button>`)}</div></div>`;
}
function bindFileLinks(el) {
  $$('[data-file]', el).forEach((b) => b.addEventListener('click', async () => window.open(await fileUrl(b.dataset.file), '_blank', 'noopener')));
}

// ------------------------------------------------------------------ teacher: submissions & review
export async function submissions({ el, params }) {
  const [a, rows] = await Promise.all([get(`/assignments/${params.id}`), get(`/assignments/${params.id}/submissions`)]);
  header({ title: a.title, sub: `Submissions · due ${fmtDate(a.due_at, true)}`, back: '/tasks',
    actions: html`<a class="btn tonal sm" href="${A}/assignments/${a.id}" data-link>Details</a><a class="btn tonal sm" href="${A}/assignments/${a.id}/edit" data-link>Edit</a>` });
  const done = rows.filter((r) => r.submission_id).length;
  mount(el, html`<div class="stats"><div class="stat ocean"><div class="v">${done}/${rows.length}</div><div class="l">Submitted</div></div>
      <div class="stat mint"><div class="v">${rows.filter((r) => r.status === 'reviewed').length}</div><div class="l">Checked</div></div>
      <div class="stat sunset"><div class="v">${rows.filter((r) => r.status === 'late').length}</div><div class="l">Late</div></div></div>
    <div class="sec">Students</div>
    <div class="card flush">${rows.length ? rows.map((r) => html`<a class="li ${r.submission_id ? '' : 'disabled'}" ${r.submission_id ? html`href="${A}/submissions/${r.submission_id}" data-link` : ''}>
        <div class="bub sm ${r.submission_id ? 'mint' : 'rose'}">${r.name.slice(0, 1)}</div>
        <div class="grow"><div class="t">${r.name}${r.roll_no ? html` <span class="small muted">#${r.roll_no}</span>` : ''}</div>
        <div class="s">${r.submitted_at ? fmtDate(r.submitted_at, true) + ' · ' + r.file_count + ' file(s)' : 'Not submitted'}</div></div>
        ${r.marks != null ? html`<span class="badge">${r.marks}</span>` : ''}${statusBadge(r.status)}</a>`) : html`<div class="li s">No students in this batch.</div>`}</div>`);
}

export async function submission({ el, params }) {
  const s = await get(`/submissions/${params.id}`);
  header({ title: s.student_name, sub: s.assignment_title, back: `/assignments/${s.assignment_id}/submissions` });
  const urls = await Promise.all(s.files.map((f) => fileUrl(f.id).catch(() => null)));
  mount(el, html`<div class="card stack"><div class="spread"><span>${statusBadge(s.status)} <span class="small muted">${fmtDate(s.submitted_at, true)}</span></span></div>
      ${s.note ? html`<div><b>Student note:</b> ${s.note}</div>` : ''}</div>
    <div class="sec">Work (${s.files.length} page${s.files.length === 1 ? '' : 's'})</div>
    <div class="stack">${s.files.map((f, i) => f.mime.startsWith('image/') && urls[i]
      ? html`<a href="${urls[i]}" target="_blank" rel="noopener"><img src="${urls[i]}" alt="Page ${i + 1}" style="width:100%;border-radius:16px;background:var(--c-high)"></a>`
      : html`<a class="btn outline" href="${urls[i] || '#'}" target="_blank" rel="noopener">📎 Open page ${i + 1} (${f.name})</a>`)}</div>
    <div class="sec">Check & give marks</div>
    <form class="card stack" id="review" novalidate><div class="form-grid">
      ${input('marks', `Marks${s.max_marks ? ' (out of ' + s.max_marks + ')' : ''}`, s.marks, { type: 'number', step: '0.5', min: 0 })}
      ${input('grade', 'Grade (optional)', s.grade, { ph: 'A+' })}</div>
      ${input('feedback', 'Feedback', s.feedback, { textarea: true, rows: 3 })}
      <div class="form-err"></div><button class="btn">${s.status === 'reviewed' ? 'Update review' : 'Save review'}</button></form>`);
  const form = $('#review', el);
  form.addEventListener('submit', async (e) => {
    e.preventDefault(); clearFormErrors(form);
    try {
      await post(`/submissions/${s.id}/review`, { marks: form.marks.value === '' ? null : Number(form.marks.value), grade: form.grade.value || null, feedback: form.feedback.value || null });
      toast('Review saved — the student can see it now'); nav(`/assignments/${s.assignment_id}/submissions`);
    } catch (err) { showFormError(form, err); }
  });
}

// ------------------------------------------------------------------ teacher: create / edit homework
export async function assignmentEditor({ el, params }) {
  const b = batch();
  const a = params.id ? await get(`/assignments/${params.id}`) : { batch_id: b?.id, allow_late: true };
  header({ title: params.id ? 'Edit homework' : 'New homework', back: params.id ? `/assignments/${params.id}/submissions` : '/tasks' });
  if (!b && !params.id) { mount(el, needBatch()); return; }
  const due = a.due_at || new Date(Date.now() + 2 * 864e5).toISOString().slice(0, 10) + ' 20:00:00';
  mount(el, html`<form class="card stack" novalidate>
    ${input('title', 'Title', a.title, { required: true })}
    ${input('instructions', 'Instructions', a.instructions, { textarea: true, rows: 5 })}
    ${scopeFields()}
    <div class="form-grid">${input('due_at', 'Due', toLocalInput(due), { type: 'datetime-local', required: true })}
      ${input('max_marks', 'Total marks (optional)', a.max_marks, { type: 'number', step: '0.5', min: 0 })}</div>
    ${toggle('allow_late', 'Accept late submissions', a.allow_late)}
    ${input('prompt', a.prompt_file_id ? 'Replace question paper (optional)' : 'Attach question paper (optional, PDF or photo)', '', { type: 'file', accept: 'application/pdf,image/*' })}
    ${progressBar()}<div class="form-err"></div>
    <div class="row" style="justify-content:flex-end">${params.id ? html`<button type="button" class="btn ghost" id="delete" style="color:var(--error)">Delete</button>` : ''}<button class="btn">Save</button></div></form>`);
  const form = $('form', el);
  await scopePicker(form, a.batch_id, { subjectId: a.subject_id, chapterId: a.chapter_id });
  $('#delete')?.addEventListener('click', async () => {
    if (await confirmBox('Delete this homework?', 'Submissions are deleted too.')) { await del(`/assignments/${a.id}`); toast('Deleted'); nav('/tasks'); }
  });
  form.addEventListener('submit', async (e) => {
    e.preventDefault(); clearFormErrors(form); $('.form-err', form).innerHTML = '';
    const btn = $('button.btn:not(.ghost)', form); btn.disabled = true;
    try {
      const fd = new FormData(form);
      const body = { batch_id: a.batch_id, title: fd.get('title'), instructions: fd.get('instructions') || null, due_at: fromLocalInput(fd.get('due_at')),
        max_marks: fd.get('max_marks') ? Number(fd.get('max_marks')) : null, allow_late: fd.get('allow_late') === 'on',
        subject_id: fd.get('subject_id') ? Number(fd.get('subject_id')) : null, chapter_id: fd.get('chapter_id') ? Number(fd.get('chapter_id')) : null };
      const file = fd.get('prompt');
      if (file && file.size) body.prompt_file_id = (await uploadFile(file, 'assignment_prompt', (p) => setProgress(form, p))).id;
      const saved = params.id ? await patch(`/assignments/${a.id}`, body) : await post('/assignments', body);
      toast('Homework saved'); nav(`/assignments/${saved.id}/submissions`);
    } catch (err) { showFormError(form, err); btn.disabled = false; }
  });
}
