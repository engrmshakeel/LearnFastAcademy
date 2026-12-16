// Landing page: sign in / sign up in one hero card. Signing in opens the web app at /app/home.
import { html, mount, $, $$, api, session, signIn, logo, showFormError, clearFormErrors, applyTheme, VERSION } from './core.js?v=30';

// v1.7: the version shown on the page comes from the app itself, and the Android link points to the latest signed APK.
$$('[data-version]').forEach((e) => { e.textContent = VERSION; });
api('GET', '/app/version').then((v) => {
  const a = $('#apk');
  if (a && v.download_url) { a.href = v.download_url; a.textContent = `📱 Download the Android app (${v.latest_version_name})`; }
}).catch(() => {});

mount($('#navlogo'), logo(true));
mount($('#herologo'), logo());
$('#theme').addEventListener('click', () => {
  const dark = document.documentElement.dataset.theme === 'dark';
  localStorage.setItem('lfa.theme', dark ? 'light' : 'dark'); applyTheme();
});

const params = new URLSearchParams(location.search);
const next = (() => { const n = params.get('next') || ''; return n.startsWith('/app/') ? n : '/app/home'; })();
if (session.get()?.refresh_token) $('#continue').hidden = false;

// v1.6: class levels, subjects and teacher skills come from the admin's lists (GET /lookups); these are the fallbacks.
let SUBJECTS = [['General Academic Subjects', ['English', 'Mathematics', 'Physics', 'Chemistry', 'Biology', 'Computer Science', 'Urdu', 'Sindhi',
  'Pakistan Studies', 'Islamiat', 'General Science', 'Social Studies']],
  ['Arabic and Quran Education', ['Arabic', 'Nazra Quran', 'Hifz-ul-Quran', 'Tajweed', 'Quran Translation', 'Islamic Studies']]];
const TIMINGS = ['Morning', 'Afternoon', 'Evening', 'Night', 'Weekends'];
let CLASSES = ['KG', 'Nursery / Prep', 'Class 1', 'Class 2', 'Class 3', 'Class 4', 'Class 5', 'Class 6', 'Class 7', 'Class 8', 'Class 9', 'Class 10',
  'Class 11', 'Class 12', 'O Level', 'A Level'];
let SKILLS = ['Freelancing', 'Video Generation', 'AI Video Editing', 'Graphic Designing', 'Web Designing', 'WordPress Development', 'App Development',
  'Android Development', 'Software Development', 'IT Teacher', 'Computer Science Teacher', 'Digital Marketing', 'SEO Expert', 'Content Creator', 'Other Skills'];
// v2.1: freelancing & professional courses a student can pick at sign-up (the admin's "Freelancing categories" list)
let FREELANCE = ['Graphic Design', 'Web Development', 'App Development', 'Video Editing', 'AI Tools', 'Digital Marketing', 'Content Writing', 'SEO', 'E-commerce', 'Freelancing Basics'];
const lists = api('GET', '/lookups').then((l) => {
  if (l.freelance_category?.length) FREELANCE = l.freelance_category.map((x) => x.name);
  if (l.class_level?.length) CLASSES = l.class_level.map((x) => x.name);
  if (l.teacher_skill?.length) SKILLS = l.teacher_skill.map((x) => x.name);
  if (l.subject?.length) {
    const g = new Map();
    for (const x of l.subject) { const k = x.group || 'Subjects'; if (!g.has(k)) g.set(k, []); g.get(k).push(x.name); }
    SUBJECTS = [...g.entries()];
  }
}).catch(() => {});

const field = (name, label, opts = {}) => html`<label class="field"><span>${label}</span>
  ${opts.password
    ? html`<div class="pw-wrap"><input class="input" name="${name}" type="password" autocomplete="${opts.ac || 'current-password'}" ${opts.required ? 'required' : ''} minlength="${opts.min || ''}">
        <button type="button" class="icon-btn" data-eye aria-label="Show password">👁</button></div>`
    : opts.textarea ? html`<textarea class="input" name="${name}" maxlength="600" rows="3"></textarea>`
    : opts.options ? html`<select class="input" name="${name}"><option value="">${opts.ph || 'Choose…'}</option>${opts.options.map(([v, t]) => html`<option value="${v}">${t}</option>`)}</select>`
    : html`<input class="input" name="${name}" type="${opts.type || 'text'}" autocomplete="${opts.ac || 'off'}" inputmode="${opts.mode || ''}" ${opts.required ? 'required' : ''} placeholder="${opts.ph || ''}">`}
  ${opts.hint ? html`<div class="hint">${opts.hint}</div>` : ''}</label>`;
const chips = (name, list, single = false) => html`<div class="chips" data-field="${name}" data-chips="${name}" data-single="${single ? 1 : ''}">
  ${list.map((x) => html`<button type="button" class="chip" data-v="${x}" aria-pressed="false">${x}</button>`)}</div>`;

function signinForm() {
  return html`<form id="signin" novalidate>
    <div><h2 style="font-size:1.4rem">Welcome back 👋</h2><p class="muted small" style="margin:0">Sign in with your mobile number, username, email or roll number.</p></div>
    ${params.get('msg') ? html`<div class="banner info">${params.get('msg')}</div>` : ''}
    ${field('identifier', 'Mobile number, username, email or roll no.', { ac: 'username', required: true, ph: '0300 1234567' })}
    ${field('password', 'Password', { password: true, required: true })}
    <div class="form-err"></div>
    <button class="btn block" type="submit">Sign in →</button>
    <p class="small muted" style="text-align:center;margin:0">New here? <a href="#" data-goto="signup">Create a student or teacher account</a></p>
  </form>`;
}

// v2.4 friendlier sign-up: three short steps with a progress bar, required fields marked with *, and a date of birth
// made of Day / Month / Year lists (the browser date box did not work in several phone and in-app browsers).
const MONTHS = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December'];
const dobPicker = () => {
  const y = new Date().getFullYear();
  const opt = (list) => list.map(([v, t]) => html`<option value="${v}">${t}</option>`);
  return html`<div class="field"><span>Date of birth (optional)</span><input type="hidden" name="dob">
    <div class="dob" data-dob>
      <select class="input" data-dob-part="d" aria-label="Day"><option value="">Day</option>${opt(Array.from({ length: 31 }, (_, i) => [String(i + 1).padStart(2, '0'), i + 1]))}</select>
      <select class="input" data-dob-part="m" aria-label="Month"><option value="">Month</option>${opt(MONTHS.map((m, i) => [String(i + 1).padStart(2, '0'), m]))}</select>
      <select class="input" data-dob-part="y" aria-label="Year"><option value="">Year</option>${opt(Array.from({ length: 80 }, (_, i) => [String(y - 3 - i), y - 3 - i]))}</select>
    </div></div>`;
};
const req = (label) => html`${label} <b class="req" aria-hidden="true">*</b>`;
const STEPS = (teacher) => teacher ? ['About you', 'Teaching', 'Account'] : ['About you', 'Class & subjects', 'Parent & account'];

function signupForm(teacher) {
  const steps = STEPS(teacher);
  return html`<form id="signup" novalidate>
    <div class="seg" role="radiogroup" aria-label="I am a">
      <button type="button" data-role="student" class="${teacher ? '' : 'on'}" aria-checked="${!teacher}">🎓 Student</button>
      <button type="button" data-role="teacher" class="${teacher ? 'on' : ''}" aria-checked="${teacher}">🧑‍🏫 Teacher</button>
    </div>
    <ol class="steps-bar" aria-label="Sign-up steps">${steps.map((t, i) => html`<li data-stepdot="${i + 1}" class="${i === 0 ? 'on' : ''}"><b>${i + 1}</b><span>${t}</span></li>`)}</ol>
    <div class="scroll">
      <div class="step-pane" data-step="1">
        ${field('name', req(teacher ? 'Full name' : 'Student name'), { required: true, ac: 'name' })}
        ${teacher ? '' : field('father_name', "Father's name (optional)")}
        ${field('phone', req(teacher ? 'Mobile number' : 'Student mobile number'), { type: 'tel', ac: 'tel', mode: 'tel', required: true, ph: '0300 1234567', hint: 'You will sign in with this number' })}
        ${field('whatsapp', 'WhatsApp number (optional)', { type: 'tel', mode: 'tel', ph: '0300 1234567' })}
        <div class="chips"><button type="button" class="chip" data-same="phone">Same as mobile</button></div>
        ${dobPicker()}
        ${field('gender', 'Gender (optional)', { options: [['male', 'Male'], ['female', 'Female'], ['other', 'Other']] })}
      </div>
      <div class="step-pane" data-step="2" hidden>
      ${teacher ? html`
        ${field('qualification', req('Qualification (e.g. MSc Physics)'), { required: true })}
        ${field('experience_years', 'Teaching experience in years (optional)', { type: 'number', mode: 'numeric' })}
        <div class="sec-label">💼 Professional skills (optional)</div>
        ${chips('skills', SKILLS)}
        ${field('other_skills', 'Other skills (optional)', { ph: 'e.g. Figma, Python, Canva' })}
      ` : html`
        <div class="sec-label">🏫 Class</div>
        ${chips('class_level', CLASSES, true)}
        ${field('school', 'School or institution (optional)')}
        <div class="sec-label">💼 Freelancing courses (optional)</div>
        <div class="small muted" style="margin:-4px 0 6px">Want to learn a skill? Pick any. If you only want these courses, you can skip class and subjects.</div>
        ${chips('skill_interests', FREELANCE)}
      `}
        <div class="sec-label">📖 ${teacher ? 'Subjects you teach' : 'Subjects you want to study'}</div>
        ${SUBJECTS.map(([g, list]) => html`${SUBJECTS.length > 1 ? html`<div class="small muted" style="margin:6px 0 2px">${g}</div>` : ''}${chips('subjects', list)}`)}
        ${field('other_subjects', 'Other subjects (optional)')}
        <div class="sec-label">🕒 ${teacher ? 'Available timing' : 'Feasible timing'}</div>
        ${chips('preferred_timing', TIMINGS)}
      </div>
      <div class="step-pane" data-step="3" hidden>
        ${teacher ? '' : html`
          ${field('parent_name', 'Parent / Guardian name (optional)')}
          ${field('guardian_phone', req('Parent / Guardian mobile number'), { type: 'tel', mode: 'tel', required: true, hint: 'Used for fee and attendance updates' })}
          ${field('guardian_whatsapp', 'Parent / Guardian WhatsApp number (optional)', { type: 'tel', mode: 'tel', hint: 'Reports from teachers are shared on this number' })}
          <div class="chips"><button type="button" class="chip" data-same-g="1">Same as parent / guardian mobile</button></div>`}
        ${field('password', req('Password (at least 8 characters)'), { password: true, required: true, ac: 'new-password', min: 8 })}
        <details class="more-details"><summary>More details (optional): area, email, username${teacher ? ', introduction' : ''}</summary>
          <div class="stack" style="margin-top:10px">
            ${field('area', 'Area / city')}
            ${field('email', 'Email', { type: 'email', ac: 'email' })}
            ${field('username', 'Username', { ac: 'username', ph: 'e.g. ali.khan', hint: 'You can also sign in with this. Letters, numbers, dot or underscore.' })}
            ${teacher ? field('bio', 'Short introduction', { textarea: true }) : ''}
          </div></details>
        ${teacher ? html`<details class="more-details"><summary>I have an academy teacher code</summary>
          <div style="margin-top:10px">${field('teacher_code', 'Academy teacher code')}</div></details>` : ''}
        <p class="small muted" style="margin:0">${teacher ? 'Teacher accounts are checked by the academy admin before first sign-in.' : 'You go straight to your panel. Then choose your class — the academy approves it and assigns your teachers.'}</p>
      </div>
    </div>
    <div class="form-err"></div>
    <div class="row step-nav">
      <button class="btn ghost" type="button" data-back hidden>‹ Back</button>
      <button class="btn grow" type="button" data-next>Next ›</button>
      <button class="btn grow" type="submit" hidden>${teacher ? 'Send teacher request' : 'Create account'}</button>
    </div>
    <p class="small muted" style="text-align:center;margin:0"><b class="req">*</b> required · By creating an account you agree to our <a href="/privacy/" target="_blank" rel="noopener">privacy policy</a>.</p>
  </form>`;
}

let tab = 'signin', teacher = false;
function render() {
  $$('[data-tab]').forEach((b) => { b.classList.toggle('on', b.dataset.tab === tab); b.setAttribute('aria-selected', b.dataset.tab === tab); });
  mount($('#authbody'), tab === 'signin' ? signinForm() : signupForm(teacher));
  wire();
}
$$('[data-tab]').forEach((b) => b.addEventListener('click', () => { tab = b.dataset.tab; render(); }));

function busy(btn, on, label) { btn.disabled = on; btn.innerHTML = on ? '<span class="spin"></span>' : label; }

// ------------------------------------------------------------------ v2.4 sign-up steps
let step = 1;
function showStep(f, n) {
  step = n;
  $$('.step-pane', f).forEach((p) => { p.hidden = Number(p.dataset.step) !== n; });
  $$('[data-stepdot]', f).forEach((d) => { const k = Number(d.dataset.stepdot); d.classList.toggle('on', k === n); d.classList.toggle('done', k < n); });
  $('[data-back]', f).hidden = n === 1;
  $('[data-next]', f).hidden = n === 3;
  $('button[type=submit]', f).hidden = n !== 3;
  $('.scroll', f).scrollTop = 0;
}
/** Quick checks before moving on, so mistakes are shown on the step where they are made. */
function checkStep(f, n) {
  clearFormErrors(f); $('.form-err', f).innerHTML = '';
  const errs = {};
  const digits = (v) => String(v || '').replace(/\D/g, '').length;
  if (n >= 1) {
    if (f.name.value.trim().length < 2) errs.name = 'Please enter the name.';
    if (digits(f.phone.value) < 10) errs.phone = 'Enter a mobile number like 0300 1234567.';
    const parts = $$('[data-dob-part]', f).map((x) => x.value);
    if (parts.some(Boolean) && !parts.every(Boolean)) errs.dob = 'Choose day, month and year — or leave all three empty.';
  }
  if (n >= 2 && f.qualification && !f.qualification.value.trim()) errs.qualification = 'Please enter your qualification.';
  if (n >= 3) {
    if (f.guardian_phone && digits(f.guardian_phone.value) < 10) errs.guardian_phone = 'Enter the parent or guardian mobile number.';
    if (f.password.value.length < 8) errs.password = 'Use at least 8 characters.';
  }
  if (Object.keys(errs).length) { showFormError(f, { fields: errs }); jumpToError(f); return false; }
  return true;
}
function jumpToError(f) {
  const bad = f.querySelector('.err, .ferr');
  const pane = bad?.closest('.step-pane');
  if (pane && Number(pane.dataset.step) !== step) showStep(f, Number(pane.dataset.step));
  bad?.closest('.field, [data-field], label')?.scrollIntoView({ block: 'center', behavior: 'smooth' });
}
function wireSteps(f) {
  step = 1;
  $('[data-next]', f).addEventListener('click', () => { if (checkStep(f, step)) showStep(f, step + 1); });
  $('[data-back]', f).addEventListener('click', () => showStep(f, step - 1));
  // Date of birth: three lists → one hidden YYYY-MM-DD value (empty unless all three are chosen)
  const dob = $('[data-dob]', f);
  dob?.addEventListener('change', () => {
    const [d, m, y] = ['d', 'm', 'y'].map((k) => $(`[data-dob-part="${k}"]`, dob).value);
    f.dob.value = d && m && y ? `${y}-${m}-${d}` : '';
  });
  // Enter on a step moves to the next one instead of submitting half a form
  f.addEventListener('keydown', (e) => { if (e.key === 'Enter' && step < 3 && e.target.tagName === 'INPUT') { e.preventDefault(); $('[data-next]', f).click(); } });
}

function wire() {
  const box = $('#authbody');
  $$('[data-eye]', box).forEach((b) => b.addEventListener('click', () => {
    const i = b.previousElementSibling; i.type = i.type === 'password' ? 'text' : 'password';
  }));
  $$('[data-goto]', box).forEach((a) => a.addEventListener('click', (e) => { e.preventDefault(); tab = a.dataset.goto; render(); }));
  $$('[data-role]', box).forEach((b) => b.addEventListener('click', () => { teacher = b.dataset.role === 'teacher'; render(); }));
  $$('[data-chips]', box).forEach((g) => g.addEventListener('click', (e) => {
    const c = e.target.closest('.chip'); if (!c) return;
    if (g.dataset.single) $$('.chip', g).forEach((x) => { if (x !== c) { x.classList.remove('on'); x.setAttribute('aria-pressed', 'false'); } });
    c.classList.toggle('on'); c.setAttribute('aria-pressed', c.classList.contains('on'));
  }));
  $$('[data-same]', box).forEach((b) => b.addEventListener('click', () => {
    const f = b.closest('form'); f.whatsapp.value = f[b.dataset.same].value;
  }));
  $$('[data-same-g]', box).forEach((b) => b.addEventListener('click', () => {
    const f = b.closest('form'); f.guardian_whatsapp.value = f.guardian_phone.value;
  }));

  const si = $('#signin', box);
  si?.addEventListener('submit', async (e) => {
    e.preventDefault(); clearFormErrors(si); $('.form-err', si).innerHTML = '';
    const btn = $('button[type=submit]', si), label = btn.innerHTML;
    if (!si.identifier.value.trim() || !si.password.value) {
      showFormError(si, { message: 'Enter your mobile number (or email / roll no.) and password.' }); return;
    }
    busy(btn, true);
    try { await signIn(si.identifier.value, si.password.value); location.href = next; }
    catch (err) { showFormError(si, err); busy(btn, false, label); }
  });

  const su = $('#signup', box);
  if (su) wireSteps(su);
  su?.addEventListener('submit', async (e) => {
    e.preventDefault(); clearFormErrors(su); $('.form-err', su).innerHTML = '';
    if (!checkStep(su, 3)) return;
    const pick = (n) => $$(`[data-chips="${n}"] .chip.on`, su).map((c) => c.dataset.v);
    const subjects = [...pick('subjects'), ...String(su.other_subjects.value).split(',').map((x) => x.trim()).filter(Boolean)];
    const body = { role: teacher ? 'teacher' : 'student', subjects: [...new Set(subjects)].join(', '), preferred_timing: pick('preferred_timing').join(', ') };
    for (const el of su.elements) {
      if (!el.name || el.name === 'other_subjects' || el.name === 'other_skills') continue;
      const v = el.name === 'password' ? el.value : el.value.trim();
      if (v) body[el.name] = v;
    }
    if (!teacher) {
      const c = pick('class_level')[0]; if (c) body.class_level = c;
      const fl = pick('skill_interests'); if (fl.length) body.skill_interests = fl.join(', '); // v2.1
    }
    if (teacher) {
      const sk = pick('skills'); if (sk.length) body.skills = sk.join(', ');
      if (su.other_skills.value.trim()) body.other_skills = su.other_skills.value.trim();
    }
    const btn = $('button[type=submit]', su), label = btn.innerHTML;
    busy(btn, true);
    try {
      const r = await api('POST', '/auth/register', body);
      if (r.pending) {
        mount($('#authbody'), html`<div class="stack" style="text-align:center">
          <div style="font-size:3.4rem" class="fade-up">⏳</div><h2>Request sent</h2>
          <p>${r.message}</p><p class="small muted">Try signing in later with your mobile number and password.</p>
          <button class="btn block" id="toSignin">Back to sign in</button></div>`);
        $('#toSignin').addEventListener('click', () => { tab = 'signin'; render(); });
      } else {
        session.save(r); location.href = '/app/home';
      }
    } catch (err) {
      showFormError(su, err); jumpToError(su); busy(btn, false, label);
      su.querySelector('.ferr')?.scrollIntoView({ behavior: 'smooth', block: 'center' });
    }
  });
}

if (params.get('tab') === 'signup') tab = 'signup';
render();
lists.then(() => { if (tab === 'signup') render(); }); // re-draw the sign-up form once the admin's lists arrive
