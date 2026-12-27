// Landing page: sign in / sign up in one hero card. Signing in opens the web app at /app/home.
import { html, mount, $, $$, api, session, signIn, logo, showFormError, clearFormErrors, applyTheme, VERSION } from './core.js?v=31';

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
    const q = SUBJECTS.find(([k]) => /quran|arabic/i.test(k));
    if (q?.[1]?.length) QURAN = q[1];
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

// v2.6 short sign-up in two steps. Students: name (with a username shown at once), class, subjects and interests, then an
// optional mobile number and a password; the other details are filled in later under Profile ("Complete your profile").
// Teachers: about you, then teaching details and the password. After sign-up a popup shows the username and password.
const req = (label) => html`${label} <b class="req" aria-hidden="true">*</b>`;
const STEPS = (teacher) => teacher ? ['About you', 'Teaching & password'] : ['Class & subjects', 'Mobile & password'];
// Arabic and Quran courses (the admin's subject group "Arabic and Quran Education" when there is one)
let QURAN = ['Arabic', 'Nazra Quran', 'Hifz-ul-Quran', 'Tajweed', 'Quran Translation', 'Islamic Studies'];
const QUAL = ['Intermediate', "Bachelor's", "Master's", 'PhD', 'Other'];
// stored as years (5+ → 6, 10+ → 11) so older apps and the admin pages keep working
const EXPERIENCE = [['1', '1 year'], ['2', '2 years'], ['3', '3 years'], ['5', '5 years'], ['6', 'More than 5 years'], ['11', 'More than 10 years']];
const academic = () => SUBJECTS.filter(([g]) => !/quran|arabic/i.test(g));
const tick = (name, label, checked = false) => html`<label class="tick"><input type="checkbox" name="${name}" ${checked ? 'checked' : ''}> <span>${label}</span></label>`;

function signupForm(teacher) {
  const steps = STEPS(teacher);
  return html`<form id="signup" novalidate>
    <div class="seg" role="radiogroup" aria-label="I am a">
      <button type="button" data-role="student" class="${teacher ? '' : 'on'}" aria-checked="${!teacher}">🎓 Student</button>
      <button type="button" data-role="teacher" class="${teacher ? 'on' : ''}" aria-checked="${teacher}">🧑‍🏫 Teacher</button>
    </div>
    <ol class="steps-bar" aria-label="Sign-up steps">${steps.map((t, i) => html`<li data-stepdot="${i + 1}" class="${i === 0 ? 'on' : ''}"><b>${i + 1}</b><span>${t}</span></li>`)}</ol>
    <div class="scroll">
    ${teacher ? html`
      <div class="step-pane" data-step="1">
        ${field('name', req('Full name'), { required: true, ac: 'name' })}
        ${field('phone', req('Mobile number'), { type: 'tel', ac: 'tel', mode: 'tel', required: true, ph: '0300 1234567', hint: 'You can sign in with this number' })}
        ${tick('wa_same', 'This number is also on WhatsApp', true)}
        <div data-wa hidden>${field('whatsapp', 'WhatsApp number', { type: 'tel', mode: 'tel', ph: '0300 1234567' })}</div>
        ${field('gender', 'Gender (optional)', { options: [['male', 'Male'], ['female', 'Female'], ['other', 'Other']] })}
      </div>
      <div class="step-pane" data-step="2" hidden>
        ${field('qual', req('Education'), { options: QUAL.map((q) => [q, q]), ph: 'Choose your education' })}
        <div data-qual-other hidden>${field('qual_other', 'Write your education', { ph: 'e.g. Dars-e-Nizami, Diploma' })}</div>
        ${field('experience_years', 'Teaching experience (optional)', { options: EXPERIENCE, ph: 'Choose…' })}
        <div class="sec-label">📖 Subjects you teach</div>
        ${academic().map(([g, list]) => html`${academic().length > 1 ? html`<div class="small muted" style="margin:6px 0 2px">${g}</div>` : ''}${chips('subjects', list)}`)}
        ${tick('fl_on', '💼 I can teach Freelancing Courses')}
        <div data-fl hidden>${chips('skills', SKILLS)}</div>
        ${tick('qu_on', '🕌 I can teach Arabic and Quran')}
        <div data-qu hidden>${chips('quran_interests', QURAN)}</div>
        <div class="sec-label">🕒 Available timing</div>
        ${chips('preferred_timing', TIMINGS)}
        ${field('password', req('Password (at least 8 characters)'), { password: true, required: true, ac: 'new-password', min: 8 })}
        <details class="more-details"><summary>I have an academy teacher code</summary>
          <div style="margin-top:10px">${field('teacher_code', 'Academy teacher code')}</div></details>
        <p class="small muted" style="margin:0">You can sign in straight away. Teacher tools open after the academy admin approves your account.</p>
      </div>` : html`
      <div class="step-pane" data-step="1">
        ${field('name', req('Student name'), { required: true, ac: 'name' })}
        <div class="uname small" data-uname hidden>Your username: <b data-uname-v></b> <button type="button" class="linkbtn" data-uname-edit>Change</button></div>
        <div data-uname-box hidden>${field('username', 'Username', { ac: 'username', hint: 'Letters, numbers, dot or underscore. You will sign in with this.' })}</div>
        <div class="sec-label">🏫 Class</div>
        ${chips('class_level', CLASSES, true)}
        <div data-subjects hidden>
          <div class="sec-label">📖 Subjects you want to study</div>
          ${academic().map(([g, list]) => html`${academic().length > 1 ? html`<div class="small muted" style="margin:6px 0 2px">${g}</div>` : ''}${chips('subjects', list)}`)}
        </div>
        ${tick('fl_on', '💼 I am interested in Freelancing Courses')}
        <div data-fl hidden><div class="small muted" style="margin:2px 0 6px">Pick the skills you want to learn.</div>${chips('skill_interests', FREELANCE)}</div>
        ${tick('qu_on', '🕌 Arabic and Quran')}
        <div data-qu hidden>${chips('quran_interests', QURAN)}</div>
      </div>
      <div class="step-pane" data-step="2" hidden>
        ${field('phone', 'Mobile number (optional)', { type: 'tel', ac: 'tel', mode: 'tel', ph: '0300 1234567', hint: 'You can also sign in with this number' })}
        ${tick('wa_same', 'This number is also on WhatsApp', true)}
        <div data-wa hidden>${field('whatsapp', 'WhatsApp number', { type: 'tel', mode: 'tel', ph: '0300 1234567' })}</div>
        ${field('password', req('Password (at least 8 characters)'), { password: true, required: true, ac: 'new-password', min: 8 })}
        <p class="small muted" style="margin:0">You go straight to your panel. Other details (school, parent, date of birth…) can be added later under Profile.</p>
      </div>`}
    </div>
    <div class="form-err"></div>
    <div class="row step-nav">
      <button class="btn ghost" type="button" data-back hidden>‹ Back</button>
      <button class="btn grow" type="button" data-next>Next ›</button>
      <button class="btn grow" type="submit" hidden>Create account</button>
    </div>
    <p class="small muted" style="text-align:center;margin:0"><b class="req">*</b> required · By creating an account you agree to our <a href="/privacy/" target="_blank" rel="noopener">privacy policy</a>.</p>
  </form>`;
}

/** v2.6 popup after sign-up: username + password with Copy / Send to my WhatsApp / Continue. */
function welcomePopup(r, password, onDone) {
  const u = r.user || {};
  const lines = `Learn Fast Academy\nUsername: ${u.username || ''}${u.phone ? `\nMobile: ${u.phone}` : ''}\nPassword: ${password}\nSign in: https://learnfastacademy.site`;
  const wa = (u.whatsapp || u.phone || '').replace(/\D/g, '').replace(/^0/, '92');
  const back = document.createElement('div');
  back.className = 'modal-back';
  back.innerHTML = String(html`<div class="modal" role="dialog" aria-modal="true" aria-label="Your account">
    <h3>🎉 Your account is ready</h3>
    <div class="mbody stack">
      ${r.pending ? html`<div class="banner info">${r.message}</div>` : ''}
      <p class="small muted" style="margin:0">Save these details. You can sign in with your username${u.phone ? ' or mobile number' : ''}.</p>
      <div class="cred"><span>Username</span><b>${u.username || '—'}</b></div>
      <div class="cred"><span>Password</span><b>${password}</b></div>
      <p class="small muted" style="margin:0">Your username is also shown under Profile.</p>
    </div>
    <div class="foot" style="flex-wrap:wrap">
      <button type="button" class="btn ghost" data-copy>📋 Copy</button>
      <a class="btn ghost" target="_blank" rel="noopener" href="https://wa.me/${wa}?text=${encodeURIComponent(lines)}">🟢 Send to my WhatsApp</a>
      <button type="button" class="btn" data-go>Continue →</button>
    </div></div>`);
  document.body.append(back);
  $('[data-copy]', back).addEventListener('click', async (e) => {
    try { await navigator.clipboard.writeText(lines); e.target.textContent = '✓ Copied'; } catch { e.target.textContent = 'Copy failed'; }
  });
  $('[data-go]', back).addEventListener('click', () => { back.remove(); onDone(); });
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
const LAST = 2;
function showStep(f, n) {
  step = n;
  $$('.step-pane', f).forEach((p) => { p.hidden = Number(p.dataset.step) !== n; });
  $$('[data-stepdot]', f).forEach((d) => { const k = Number(d.dataset.stepdot); d.classList.toggle('on', k === n); d.classList.toggle('done', k < n); });
  $('[data-back]', f).hidden = n === 1;
  $('[data-next]', f).hidden = n === LAST;
  $('button[type=submit]', f).hidden = n !== LAST;
  $('.scroll', f).scrollTop = 0;
}
/** Quick checks before moving on, so mistakes are shown on the step where they are made. */
function checkStep(f, n) {
  clearFormErrors(f); $('.form-err', f).innerHTML = '';
  const errs = {};
  const digits = (v) => String(v || '').replace(/\D/g, '').length;
  const picked = (name) => $$(`[data-chips="${name}"] .chip.on`, f).length;
  if (n >= 1) {
    if (f.name.value.trim().length < 2) errs.name = 'Please enter the name.';
    if (teacher) {
      if (digits(f.phone.value) < 10) errs.phone = 'Enter a mobile number like 0300 1234567.';
    } else if (!picked('class_level') && !(f.fl_on.checked && picked('skill_interests')) && !(f.qu_on.checked && picked('quran_interests'))) {
      showFormError(f, { message: 'Choose your class, or tick Freelancing Courses or Arabic and Quran and pick a course.' }); return false;
    }
  }
  if (n >= 2) {
    if (teacher && !f.qual.value) errs.qual = 'Please choose your education.';
    if (teacher && f.qual.value === 'Other' && !f.qual_other.value.trim()) errs.qual_other = 'Please write your education.';
    if (!teacher && f.phone.value.trim() && digits(f.phone.value) < 10) errs.phone = 'Enter a mobile number like 0300 1234567, or leave it empty.';
    if (!f.wa_same.checked && f.whatsapp.value.trim() && digits(f.whatsapp.value) < 10) errs.whatsapp = 'Enter a WhatsApp number like 0300 1234567.';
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
  // tick boxes open their lists; "same number on WhatsApp" hides the WhatsApp box
  const toggle = (box, sel) => { const t = () => { $(sel, f).hidden = !box.checked; }; box.addEventListener('change', t); t(); };
  toggle(f.fl_on, '[data-fl]'); toggle(f.qu_on, '[data-qu]');
  f.wa_same.addEventListener('change', () => { $('[data-wa]', f).hidden = f.wa_same.checked; });
  f.qual?.addEventListener('change', () => { $('[data-qual-other]', f).hidden = f.qual.value !== 'Other'; });
  // students: subjects appear once a class is chosen
  $('[data-chips="class_level"]', f)?.addEventListener('click', () => setTimeout(() => {
    $('[data-subjects]', f).hidden = !$$('[data-chips="class_level"] .chip.on', f).length;
  }));
  // students: a username is suggested from the name as it is typed, and can be changed
  if (f.username) {
    let t = 0, edited = false;
    $('[data-uname-edit]', f).addEventListener('click', () => { edited = true; $('[data-uname-box]', f).hidden = false; $('[data-uname]', f).hidden = true; f.username.focus(); });
    f.name.addEventListener('input', () => {
      clearTimeout(t);
      if (edited) return;
      t = setTimeout(async () => {
        const n = f.name.value.trim();
        if (n.length < 2) { $('[data-uname]', f).hidden = true; f.username.value = ''; return; }
        try {
          const r = await api('GET', `/auth/username?name=${encodeURIComponent(n)}`);
          if (edited) return;
          f.username.value = r.username; $('[data-uname-v]', f).textContent = r.username; $('[data-uname]', f).hidden = false;
        } catch { /* the server picks one when signing up */ }
      }, 400);
    });
  }
  // Enter on a step moves to the next one instead of submitting half a form
  f.addEventListener('keydown', (e) => { if (e.key === 'Enter' && step < LAST && e.target.tagName === 'INPUT') { e.preventDefault(); $('[data-next]', f).click(); } });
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
    if (!checkStep(su, LAST)) return;
    const pick = (n) => $$(`[data-chips="${n}"] .chip.on`, su).map((c) => c.dataset.v);
    const body = { role: teacher ? 'teacher' : 'student', short_form: true, name: su.name.value.trim(), password: su.password.value,
      subjects: pick('subjects').join(', ') };
    const phone = su.phone.value.trim();
    if (phone) body.phone = phone;
    const wa = su.wa_same.checked ? phone : su.whatsapp.value.trim();
    if (wa) body.whatsapp = wa;
    const timing = pick('preferred_timing').join(', '); if (timing) body.preferred_timing = timing;
    if (su.qu_on.checked && pick('quran_interests').length) body.quran_interests = pick('quran_interests').join(', ');
    if (teacher) {
      body.qualification = su.qual.value === 'Other' ? su.qual_other.value.trim() : su.qual.value;
      if (su.experience_years.value) body.experience_years = Number(su.experience_years.value);
      if (su.gender.value) body.gender = su.gender.value;
      if (su.fl_on.checked && pick('skills').length) body.skills = pick('skills').join(', ');
      if (su.teacher_code.value.trim()) body.teacher_code = su.teacher_code.value.trim();
    } else {
      const c = pick('class_level')[0]; if (c) body.class_level = c;
      body.freelance_interest = su.fl_on.checked;
      if (su.fl_on.checked && pick('skill_interests').length) body.skill_interests = pick('skill_interests').join(', ');
      if (su.username.value.trim()) body.username = su.username.value.trim();
    }
    const btn = $('button[type=submit]', su), label = btn.innerHTML;
    busy(btn, true);
    try {
      const r = await api('POST', '/auth/register', body);
      if (!r.access_token) { // sign-up without signing in (approval with the academy code switched off)
        mount($('#authbody'), html`<div class="stack" style="text-align:center">
          <div style="font-size:3.4rem" class="fade-up">⏳</div><h2>Request sent</h2>
          <p>${r.message}</p><p class="small muted">Try signing in later with your mobile number and password.</p>
          <button class="btn block" id="toSignin">Back to sign in</button></div>`);
        $('#toSignin').addEventListener('click', () => { tab = 'signin'; render(); });
        return;
      }
      session.save(r);
      welcomePopup(r, body.password, () => { location.href = '/app/home'; });
      busy(btn, false, label);
    } catch (err) {
      showFormError(su, err); jumpToError(su); busy(btn, false, label);
      su.querySelector('.ferr')?.scrollIntoView({ behavior: 'smooth', block: 'center' });
    }
  });
}

if (params.get('tab') === 'signup') tab = 'signup';
render();
lists.then(() => { if (tab === 'signup') render(); }); // re-draw the sign-up form once the admin's lists arrive
