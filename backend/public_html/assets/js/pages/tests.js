import { html, mount, $, $$, get, post, patch, put, del, api, modal, toast, confirmBox, fmtDate, pct, dur, showFormError, clearFormErrors, toLocalInput, fromLocalInput } from '../core.js?v=25';
import { header, batch, isTeacher, needBatch, empty, nav, route } from '../app.js?v=25';
import { scopePicker, scopeFields, input, toggle, onClick, citations } from './_ui.js?v=25';

const A = '/app';
const L = (i) => String.fromCharCode(65 + i);

// ------------------------------------------------------------------ test overview
export async function test({ el, params }) {
  const t = await get(`/tests/${params.id}`);
  const info = html`<div class="stats">
    <div class="stat grape"><div class="v">${t.question_count}</div><div class="l">Questions</div></div>
    <div class="stat ocean"><div class="v">${t.duration_min}′</div><div class="l">Minutes</div></div>
    <div class="stat sunset"><div class="v">${t.total_marks}</div><div class="l">Marks</div></div>
    <div class="stat mint"><div class="v">${t.pass_percent}%</div><div class="l">To pass</div></div></div>
    <div class="card" style="margin-top:12px">${t.instructions ? html`<div class="prose">${t.instructions}</div>` : ''}
      <div class="small muted">${t.available_from ? 'Opens ' + fmtDate(t.available_from, true) + '. ' : ''}${t.available_until ? 'Closes ' + fmtDate(t.available_until, true) + '. ' : ''}
      ${t.negative_marking ? `Wrong answers lose ${t.negative_marks} mark(s). ` : 'No negative marking. '}</div></div>`;
  if (!isTeacher()) {
    header({ title: t.title, sub: [t.subject_name, t.chapter_title].filter(Boolean).join(' · '), back: '/tasks?tab=tests' });
    const done = t.my_status === 'submitted';
    mount(el, html`${info}<div style="margin-top:16px">${done
      ? html`<a class="btn block" href="${A}/attempts/${t.my_attempt_id}" data-link>See my result (${pct(t.my_percent)})</a>`
      : t.state === 'open' ? html`<a class="btn block" href="${A}/tests/${t.id}/take" data-link>${t.my_status === 'in_progress' ? 'Continue test' : 'Start test'} →</a>
          <p class="small muted" style="text-align:center;margin-top:8px">The timer starts when you begin and keeps running if you leave.</p>`
      : html`<div class="banner info">${t.state === 'upcoming' ? 'This test is not open yet.' : 'This test is closed.'}</div>`}</div>`);
    return;
  }
  header({ title: t.title, sub: `${t.state === 'draft' ? 'Draft' : t.state} · ${t.attempt_count} attempt(s)`, back: '/tasks?tab=tests',
    actions: html`<a class="btn tonal sm" href="${A}/tests/${t.id}/edit" data-link>Settings</a><a class="btn tonal sm" href="${A}/tests/${t.id}/results" data-link>Results</a>` });
  const qs = await get(`/tests/${t.id}/questions`);
  mount(el, html`${info}
    <div class="card row wrap" style="margin-top:12px"><div class="grow">${t.is_published ? html`<b>Published</b> — students can see this test.` : html`<b>Draft</b> — students can't see it yet.`}</div>
      <button class="btn ${t.is_published ? 'outline' : ''}" id="pub">${t.is_published ? 'Unpublish' : 'Publish'}</button></div>
    <div class="sec">Questions (${qs.length})<span class="row"><button class="btn tonal sm" id="import">Import CSV / JSON</button><button class="btn tonal sm" id="export">Export</button><button class="btn sm" id="add">＋ Question</button></span></div>
    ${qs.length ? html`<div class="stack">${qs.map((q, i) => html`<div class="card">
      <div class="spread"><b>Q${i + 1}. <span class="badge">${q.qtype === 'mcq' ? 'MCQ' : 'Short answer'}</span> <span class="badge">${q.marks} mark(s)</span>${q.topic_tag ? html` <span class="badge info">${q.topic_tag}</span>` : ''}</b>
        <span><button class="btn ghost sm" data-edit="${i}">Edit</button><button class="btn ghost sm" data-del="${q.id}" style="color:var(--error)">Delete</button></span></div>
      <div class="prose" style="margin:8px 0">${q.body}</div>
      ${q.qtype === 'mcq' ? html`<div class="stack" style="gap:6px">${q.options.map((o, j) => html`<div class="opt ${j === q.correct_index ? 'right' : ''}" style="cursor:default"><span class="k">${L(j)}</span>${o}</div>`)}</div>`
        : html`<div class="small">Accepted answer: <b>${q.correct_text}</b></div>`}
      ${q.explanation ? html`<div class="small muted" style="margin-top:6px">💡 ${q.explanation}</div>` : ''}</div>`)}</div>`
    : empty('❓', 'No questions yet', 'Add questions one by one, or import a CSV / JSON file.')}`);
  $('#pub').addEventListener('click', async () => {
    if (!t.is_published && !qs.length) { toast('Add at least one question first', true); return; }
    await patch(`/tests/${t.id}`, { is_published: !t.is_published }); toast(t.is_published ? 'Unpublished' : 'Published — students can take it now'); route();
  });
  $('#add').addEventListener('click', () => questionModal(t.id));
  onClick(el, '[data-edit]', (d) => questionModal(t.id, qs[Number(d.edit)]));
  onClick(el, '[data-del]', async (d) => { if (await confirmBox('Delete this question?', 'This cannot be undone.')) { await del(`/questions/${d.del}`); route(); } });
  $('#import').addEventListener('click', () => importModal(t));
  $('#export').addEventListener('click', () => download(`/tests/${t.id}/export?format=csv&answers=1`, `${t.title}.csv`));
}

async function download(path, name) {
  const r = await api('GET', path, undefined, { raw: true });
  const blob = await r.blob();
  const a = document.createElement('a'); a.href = URL.createObjectURL(blob); a.download = name; a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 4000);
}

function questionModal(testId, q = null) {
  const opts = q?.options?.length ? q.options : ['', '', '', ''];
  const body = html`${input('qtype', 'Type', q?.qtype || 'mcq', { options: [['mcq', 'Multiple choice'], ['short', 'Short answer']] })}
    ${input('body', 'Question', q?.body, { textarea: true, rows: 3, required: true })}
    <div id="mcq" class="stack" style="gap:8px"><span class="small muted">Options — tick the correct one</span>
      ${[0, 1, 2, 3, 4, 5].map((i) => html`<div class="row"><input type="radio" name="correct" value="${i}" ${q?.correct_index === i || (!q && i === 0) ? 'checked' : ''} aria-label="Option ${L(i)} is correct" style="width:20px;height:20px;accent-color:var(--primary)">
        <input class="input" name="opt${i}" value="${opts[i] || ''}" placeholder="Option ${L(i)}${i > 1 ? ' (optional)' : ''}"></div>`)}</div>
    <div id="short" class="hidden">${input('correct_text', 'Accepted answer', q?.correct_text, { hint: 'Matching ignores capital letters and extra spaces.' })}</div>
    <div class="form-grid">${input('marks', 'Marks', q?.marks ?? 1, { type: 'number', step: '0.5', min: 0.5 })}${input('topic_tag', 'Topic (optional)', q?.topic_tag)}</div>
    ${input('explanation', 'Explanation shown after the test (optional)', q?.explanation, { textarea: true, rows: 2 })}`;
  modal({ title: q ? 'Edit question' : 'New question', body, wide: true,
    onOpen: (f) => { const sw = () => { const m = f.qtype.value === 'mcq'; $('#mcq', f).classList.toggle('hidden', !m); $('#short', f).classList.toggle('hidden', m); }; f.qtype.addEventListener('change', sw); sw(); },
    onSubmit: async (fd) => {
      const type = fd.get('qtype');
      const options = [0, 1, 2, 3, 4, 5].map((i) => String(fd.get('opt' + i) || '').trim());
      const correctIdx = Number(fd.get('correct'));
      const kept = options.filter(Boolean);
      const idx = kept.indexOf(options[correctIdx]);
      const payload = { type, qtype: type, body: fd.get('body'), marks: Number(fd.get('marks') || 1), topic_tag: fd.get('topic_tag') || null, topic: fd.get('topic_tag') || null, explanation: fd.get('explanation') || null };
      if (type === 'mcq') { if (idx < 0) throw { message: 'The ticked option is empty — tick an option that has text.' }; Object.assign(payload, { options: kept, correct: idx, correct_index: idx }); }
      else Object.assign(payload, { options: [], correct: fd.get('correct_text'), correct_text: fd.get('correct_text') });
      if (q) await patch(`/questions/${q.id}`, payload); else await post(`/tests/${testId}/questions`, payload);
      toast('Question saved'); route();
    } });
}

function importModal(t) {
  modal({ title: 'Import questions', wide: true, submit: 'Check file', body: html`
    <p class="small muted">CSV columns: <code>type, question, option_a … option_f, correct, marks, explanation, topic</code>. "correct" is a letter (A–F) for MCQs or the answer text for short questions. JSON: a list of objects with the same names (or <code>{"questions":[…]}</code>).</p>
    ${input('file', 'CSV or JSON file', '', { type: 'file', accept: '.csv,.json,text/csv,application/json' })}
    ${input('mode', 'Existing questions', 'append', { options: [['append', 'Keep them and add these'], ['replace', 'Replace them']] })}
    <div id="report"></div>`,
    onSubmit: async (fd, form) => {
      const f = fd.get('file');
      if (!f || !f.size) throw { fields: { file: 'Choose a file.' } };
      const content = await f.text();
      const format = f.name.toLowerCase().endsWith('.json') ? 'json' : 'csv';
      const btn = $('button[type=submit]', form);
      if (!form.dataset.checked) {
        const r = await post(`/tests/${t.id}/import`, { format, content, mode: fd.get('mode'), dry_run: true });
        mount($('#report', form), html`<div class="banner ${r.error_count ? 'error' : 'ok'}"><span><b>${r.valid_count}</b> question(s) ready${r.error_count ? html`, <b>${r.error_count}</b> row(s) with problems:` : '.'}
          ${r.errors.length ? html`<ul style="margin:6px 0 0 16px;padding:0">${r.errors.slice(0, 12).map((e) => html`<li>Row ${e.row}: ${e.message}</li>`)}</ul>` : ''}</span></div>`);
        if (!r.error_count && r.valid_count) { form.dataset.checked = '1'; btn.textContent = `Import ${r.valid_count} question(s)`; }
        return false;
      }
      const r = await post(`/tests/${t.id}/import`, { format, content, mode: fd.get('mode') });
      toast(`${r.imported} question(s) imported`); route();
    },
    onOpen: (form) => form.file.addEventListener('change', () => { delete form.dataset.checked; $('button[type=submit]', form).textContent = 'Check file'; $('#report', form).innerHTML = ''; }) });
}

// ------------------------------------------------------------------ settings editor
export async function testEditor({ el, params }) {
  const b = batch();
  const t = params.id ? await get(`/tests/${params.id}`) : { batch_id: b?.id, duration_min: 30, pass_percent: 40, negative_marks: 0.25, show_answers_after: true };
  header({ title: params.id ? 'Test settings' : 'New test', back: params.id ? `/tests/${params.id}` : '/tasks?tab=tests' });
  if (!b && !params.id) { mount(el, needBatch()); return; }
  mount(el, html`<form class="card stack" novalidate>
    ${input('title', 'Title', t.title, { required: true })}
    ${input('instructions', 'Instructions', t.instructions, { textarea: true, rows: 3 })}
    ${scopeFields()}
    <div class="form-grid">${input('duration_min', 'Duration (minutes)', t.duration_min, { type: 'number', min: 1 })}
      ${input('pass_percent', 'Pass mark (%)', t.pass_percent, { type: 'number', min: 0 })}
      ${input('available_from', 'Opens (optional)', toLocalInput(t.available_from), { type: 'datetime-local' })}
      ${input('available_until', 'Closes (optional)', toLocalInput(t.available_until), { type: 'datetime-local' })}</div>
    ${toggle('negative_marking', 'Negative marking', t.negative_marking)}
    ${input('negative_marks', 'Marks lost per wrong answer', t.negative_marks, { type: 'number', step: '0.05', min: 0 })}
    ${toggle('shuffle_questions', 'Shuffle questions for each student', t.shuffle_questions)}
    ${toggle('show_answers_after', 'Show correct answers after submitting', t.show_answers_after)}
    <div class="form-err"></div>
    <div class="row" style="justify-content:flex-end">${params.id ? html`<button type="button" class="btn ghost" id="delete" style="color:var(--error)">Delete test</button>` : ''}<button class="btn">${params.id ? 'Save' : 'Create & add questions'}</button></div></form>`);
  const form = $('form', el);
  await scopePicker(form, t.batch_id, { subjectId: t.subject_id, chapterId: t.chapter_id });
  $('#delete')?.addEventListener('click', async () => { if (await confirmBox('Delete this test?', 'All attempts and results are deleted too.')) { await del(`/tests/${t.id}`); toast('Test deleted'); nav('/tasks?tab=tests'); } });
  form.addEventListener('submit', async (e) => {
    e.preventDefault(); clearFormErrors(form); $('.form-err', form).innerHTML = '';
    const fd = new FormData(form), num = (k) => fd.get(k) === '' || fd.get(k) == null ? null : Number(fd.get(k));
    const body = { batch_id: t.batch_id, title: fd.get('title'), instructions: fd.get('instructions') || null, duration_min: num('duration_min'), pass_percent: num('pass_percent'),
      negative_marks: num('negative_marks') ?? 0, subject_id: num('subject_id'), chapter_id: num('chapter_id'),
      available_from: fromLocalInput(fd.get('available_from')), available_until: fromLocalInput(fd.get('available_until')),
      negative_marking: fd.get('negative_marking') === 'on', shuffle_questions: fd.get('shuffle_questions') === 'on', show_answers_after: fd.get('show_answers_after') === 'on' };
    try { const saved = params.id ? await patch(`/tests/${t.id}`, body) : await post('/tests', body); toast('Saved'); nav(`/tests/${saved.id}`); }
    catch (err) { showFormError(form, err); }
  });
}

// ------------------------------------------------------------------ exam (student)
export async function exam({ el, params, isCurrent }) {
  let s;
  try { s = await post(`/tests/${params.id}/attempts`); }
  catch (e) {
    header({ title: 'Test', back: `/tests/${params.id}` });
    mount(el, empty(e.code === 'time_over' ? '⏰' : 'ℹ️', e.message, '', html`<a class="btn" href="${A}/tests/${params.id}" data-link>Back to the test</a>`)); return;
  }
  const answers = new Map(s.saved_answers.map((a) => [Number(a.question_id), a]));
  let cur = 0, dirty = false, finished = false;
  const deadline = Date.now() + s.remaining_sec * 1000;
  header({ title: s.test.title, sub: `${s.questions.length} questions`, actions: html`<span class="timer" id="timer"></span>` });
  const ans = (q) => answers.get(Number(q.id)) || { question_id: Number(q.id), selected_index: null, answer_text: null, marked_review: false };
  const draw = () => {
    const q = s.questions[cur], a = ans(q);
    mount(el, html`<div class="qnav" style="margin-bottom:12px">${s.questions.map((x, i) => { const y = answers.get(Number(x.id));
      return html`<button data-go="${i}" class="${i === cur ? 'cur' : ''} ${y?.marked_review ? 'rev' : (y && (y.selected_index != null || y.answer_text)) ? 'ans' : ''}">${i + 1}</button>`; })}</div>
      <div class="card stack"><div class="spread"><b>Question ${cur + 1} of ${s.questions.length}</b><span class="badge">${q.marks} mark(s)</span></div>
        <div class="prose" style="font-size:1.08rem">${q.body}</div>
        ${q.qtype === 'mcq' ? q.options.map((o, i) => html`<div class="opt ${a.selected_index === i ? 'on' : ''}" data-pick="${i}" role="radio" tabindex="0" aria-checked="${a.selected_index === i}"><span class="k">${L(i)}</span><span>${o}</span></div>`)
          : html`<input class="input" id="short" value="${a.answer_text || ''}" placeholder="Type your answer">`}
        <label class="check small"><input type="checkbox" id="rev" ${a.marked_review ? 'checked' : ''}> Mark for review</label></div>
      <div class="spread" style="margin-top:14px"><button class="btn outline" id="prev" ${cur === 0 ? 'disabled' : ''}>← Previous</button>
        ${cur < s.questions.length - 1 ? html`<button class="btn" id="next">Next →</button>` : html`<button class="btn" id="finish">Submit test</button>`}</div>
      <p class="small muted" style="text-align:center;margin-top:12px">Answers save automatically.</p>`);
    const set = (patchA) => { answers.set(Number(q.id), { ...ans(q), ...patchA }); dirty = true; };
    $$('[data-pick]', el).forEach((o) => { const pick = () => { set({ selected_index: Number(o.dataset.pick) }); draw(); }; o.addEventListener('click', pick); o.addEventListener('keydown', (e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); pick(); } }); });
    $('#short', el)?.addEventListener('input', (e) => set({ answer_text: e.target.value }));
    $('#rev', el).addEventListener('change', (e) => { set({ marked_review: e.target.checked }); draw(); });
    $$('[data-go]', el).forEach((b) => b.addEventListener('click', () => { cur = Number(b.dataset.go); draw(); }));
    $('#prev', el).addEventListener('click', () => { cur--; draw(); });
    $('#next', el)?.addEventListener('click', () => { cur++; draw(); });
    $('#finish', el)?.addEventListener('click', async () => {
      const left = s.questions.filter((x) => { const y = answers.get(Number(x.id)); return !y || (y.selected_index == null && !y.answer_text); }).length;
      if (await confirmBox('Submit the test?', left ? `${left} question(s) are not answered.` : 'You answered every question.', 'Submit', false)) submit(false);
    });
  };
  const save = async () => { if (!dirty || finished) return; dirty = false; try { await put(`/attempts/${s.attempt_id}/answers`, { answers: [...answers.values()] }); } catch (e) { dirty = true; if (e.code === 'time_over') { finished = true; nav(`/attempts/${s.attempt_id}`, true); } } };
  const submit = async (auto) => {
    if (finished) return; finished = true;
    try { await post(`/attempts/${s.attempt_id}/submit`, { answers: [...answers.values()], auto }); toast(auto ? "Time's up — your test was submitted" : 'Test submitted ✔'); }
    catch (e) { toast(e.message, true); }
    nav(`/attempts/${s.attempt_id}`, true);
  };
  const tick = setInterval(() => {
    if (!isCurrent()) { clearInterval(tick); save(); return; }
    const left = Math.max(0, Math.round((deadline - Date.now()) / 1000));
    const tEl = $('#timer'); if (tEl) { tEl.textContent = '⏱ ' + dur(left); tEl.style.color = left < 60 ? '#FDE68A' : ''; }
    if (left <= 0) { clearInterval(tick); submit(true); }
  }, 1000);
  const autosave = setInterval(() => { if (!isCurrent() || finished) { clearInterval(autosave); return; } save(); }, 15000);
  window.addEventListener('beforeunload', save, { once: true });
  draw();
}

// ------------------------------------------------------------------ result review
export async function attempt({ el, params }) {
  const r = await get(`/attempts/${params.id}`);
  header({ title: r.test_title || r.test?.title || 'Result', sub: r.name ? `${r.name}${r.roll_no ? ' · #' + r.roll_no : ''}` : fmtDate(r.submitted_at, true),
    back: isTeacher() ? `/tests/${r.test_id}/results` : `/tests/${r.test_id}` });
  mount(el, html`<div class="card" style="text-align:center;background:var(--hero);color:#fff">
      <div style="font-size:3rem;font-weight:800">${pct(r.percent)}</div><div>${r.score} / ${r.max_score} marks · ${r.passed ? '🎉 Passed' : 'Not passed'}${r.auto_submitted ? ' · auto-submitted' : ''}</div>
      <div class="small" style="opacity:.9;margin-top:6px">Rank ${r.rank_in_test ?? '—'} of ${r.participants || '—'} · ⚡ ${r.xp} XP · ${dur(r.time_taken_sec)} taken</div></div>
    <div class="stats" style="margin-top:12px"><div class="stat mint"><div class="v">${r.correct}</div><div class="l">Correct</div></div>
      <div class="stat rose"><div class="v">${r.wrong}</div><div class="l">Wrong</div></div><div class="stat ocean"><div class="v">${r.skipped}</div><div class="l">Skipped</div></div></div>
    ${r.answers_revealed ? html`<div class="sec">Answers</div><div class="stack">${r.questions.map((q, i) => html`<div class="card">
      <div class="spread"><b>Q${i + 1}</b><span class="badge ${q.is_correct ? 'ok' : q.is_correct === false ? 'bad' : ''}">${q.is_correct ? '✔ ' : q.is_correct === false ? '✘ ' : ''}${q.marks_awarded} / ${q.marks}</span></div>
      <div class="prose" style="margin:8px 0">${q.body}</div>
      ${q.qtype === 'mcq' ? html`<div class="stack" style="gap:6px">${q.options.map((o, j) => html`<div class="opt ${j === q.correct_index ? 'right' : j === q.selected_index ? 'wrong' : ''}" style="cursor:default"><span class="k">${L(j)}</span>${o}${j === q.selected_index ? html` <span class="small muted">(your answer)</span>` : ''}</div>`)}</div>`
        : html`<div class="small">Your answer: <b>${q.answer_text || '—'}</b> · Accepted: <b>${q.correct_text}</b></div>`}
      ${q.explanation ? html`<div class="small muted" style="margin-top:6px">💡 ${q.explanation}</div>` : ''}${citations(q.citations)}</div>`)}</div>`
    : html`<div class="banner info" style="margin-top:12px">Answers will be shown when your teacher allows it.</div>`}`);
}

export async function results({ el, params }) {
  const r = await get(`/tests/${params.id}/results`);
  header({ title: r.test.title, sub: 'Results', back: `/tests/${params.id}`, actions: html`<button class="btn tonal sm" id="csv">⬇ CSV</button>` });
  const avg = r.attempts.length ? r.attempts.reduce((s, a) => s + a.percent, 0) / r.attempts.length : null;
  mount(el, html`<div class="stats"><div class="stat ocean"><div class="v">${r.attempts.length}</div><div class="l">Submitted</div></div>
      <div class="stat grape"><div class="v">${pct(avg)}</div><div class="l">Average</div></div>
      <div class="stat mint"><div class="v">${r.attempts.filter((a) => a.passed).length}</div><div class="l">Passed</div></div>
      <div class="stat rose"><div class="v">${r.not_attempted.length}</div><div class="l">Not attempted</div></div></div>
    <div class="card tbl-wrap" style="margin-top:12px;padding:0"><table class="tbl"><thead><tr><th>#</th><th>Student</th><th>Score</th><th>%</th><th>Time</th><th></th></tr></thead><tbody>
      ${r.attempts.map((a) => html`<tr><td>${a.rank_in_test ?? ''}</td><td>${a.name}${a.roll_no ? html` <span class="small muted">#${a.roll_no}</span>` : ''}</td>
        <td>${a.score}/${a.max_score}</td><td><span class="badge ${a.passed ? 'ok' : 'bad'}">${pct(a.percent)}</span></td><td>${dur(a.time_taken_sec)}</td>
        <td><a href="${A}/attempts/${a.attempt_id}" data-link>Answers</a></td></tr>`)}
      ${r.attempts.length ? '' : html`<tr><td colspan="6" class="muted">No submissions yet.</td></tr>`}</tbody></table></div>
    ${r.not_attempted.length ? html`<div class="sec">Not attempted</div><div class="chips">${r.not_attempted.map((u) => html`<span class="chip">${u.name}</span>`)}</div>` : ''}`);
  $('#csv').addEventListener('click', () => download(`/tests/${params.id}/results/export`, `${r.test.title}-results.csv`));
}
