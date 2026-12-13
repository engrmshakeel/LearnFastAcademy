// v1.4 ad landing pages (TikTok / PPC): /find-tutor and /become-tutor.
// Short form → POST /api/leads. Optional TikTok Pixel (ID set by the admin; nothing loads when it is empty).
import { html, mount, $, $$, api, logo, showFormError, clearFormErrors, applyTheme } from './core.js?v=24';

const KIND = document.body.dataset.kind === 'become_tutor' ? 'become_tutor' : 'find_tutor';
const TUTOR = KIND === 'become_tutor';
const SUBJECTS = ['Maths', 'Physics', 'Chemistry', 'Biology', 'English', 'Urdu', 'Computer', 'Science', 'Quran', 'All subjects'];
const CLASSES = ['Nursery–4', '5', '6', '7', '8', '9', '10', '11', '12', 'O Level', 'A Level'];
const TIMINGS = ['Morning', 'Afternoon', 'Evening', 'Night', 'Weekends'];
const MODES = [['home', '🏠 Home tuition'], ['online', '💻 Online'], ['either', 'Either']];

mount($('#navlogo'), logo(true));
$('#theme')?.addEventListener('click', () => {
  localStorage.setItem('lfa.theme', document.documentElement.dataset.theme === 'dark' ? 'light' : 'dark'); applyTheme();
});

// ---- campaign tracking: keep utm_* and TikTok's ttclid for this visit, so they reach the admin's lead list
const TRACK = ['utm_source', 'utm_medium', 'utm_campaign', 'utm_content', 'ttclid'];
const params = new URLSearchParams(location.search);
const tracking = (() => {
  let saved = {};
  try { saved = JSON.parse(sessionStorage.getItem('lfa.utm') || '{}'); } catch { /* private mode */ }
  for (const k of TRACK) { const v = params.get(k); if (v) saved[k] = v.slice(0, 190); }
  try { sessionStorage.setItem('lfa.utm', JSON.stringify(saved)); } catch { /* ignore */ }
  return saved;
})();

// ---- TikTok Pixel (standard base code), loaded only when the admin has saved a Pixel ID
let ttq = null;
function loadPixel(id) {
  if (!/^[A-Z0-9]{8,32}$/.test(id || '')) return;
  /* eslint-disable */
  !function (w, d, t) {
    w.TiktokAnalyticsObject = t; var q = w[t] = w[t] || [];
    q.methods = ['page', 'track', 'identify', 'instances', 'debug', 'on', 'off', 'once', 'ready', 'alias', 'group', 'enableCookie', 'disableCookie', 'holdConsent', 'revokeConsent', 'grantConsent'];
    q.setAndDefer = function (o, m) { o[m] = function () { o.push([m].concat(Array.prototype.slice.call(arguments, 0))); }; };
    for (var i = 0; i < q.methods.length; i++) q.setAndDefer(q, q.methods[i]);
    q.instance = function (n) { for (var e = q._i[n] || [], j = 0; j < q.methods.length; j++) q.setAndDefer(e, q.methods[j]); return e; };
    q.load = function (e, n) {
      var r = 'https://analytics.tiktok.com/i18n/pixel/events.js';
      q._i = q._i || {}; q._i[e] = []; q._i[e]._u = r; q._t = q._t || {}; q._t[e] = +new Date; q._o = q._o || {}; q._o[e] = n || {};
      var s = d.createElement('script'); s.type = 'text/javascript'; s.async = true; s.src = r + '?sdkid=' + e + '&lib=' + t;
      var f = d.getElementsByTagName('script')[0]; f.parentNode.insertBefore(s, f);
    };
    q.load(id); q.page();
  }(window, document, 'ttq');
  /* eslint-enable */
  ttq = window.ttq;
  ttq.track('ViewContent', { content_name: TUTOR ? 'Become a tutor' : 'Find a tutor', content_type: 'product', content_id: KIND });
}

// ---- form
const field = (name, label, o = {}) => html`<label class="field"><span>${label}${o.required ? '' : html` <span class="muted">(optional)</span>`}</span>
  ${o.textarea ? html`<textarea class="input" name="${name}" rows="2" maxlength="1000" placeholder="${o.ph || ''}"></textarea>`
  : html`<input class="input" name="${name}" type="${o.type || 'text'}" inputmode="${o.mode || ''}" autocomplete="${o.ac || 'off'}" ${o.required ? 'required' : ''} placeholder="${o.ph || ''}" min="${o.min ?? ''}" max="${o.max ?? ''}">`}
  ${o.hint ? html`<div class="hint">${o.hint}</div>` : ''}</label>`;
const chips = (name, list, single = false) => html`<div class="chips" data-field="${name}" data-chips="${name}" data-single="${single ? 1 : ''}" role="group">
  ${list.map((x) => { const [v, l] = Array.isArray(x) ? x : [x, x]; return html`<button type="button" class="chip" data-v="${v}" aria-pressed="false">${l}</button>`; })}</div>`;
const label = (t, req = true) => html`<div class="sec-label">${t}${req ? '' : html` <span class="muted small" style="font-weight:500">(optional)</span>`}</div>`;

function form(cfg) {
  if (cfg && cfg.lead_forms_enabled === false) {
    return html`<div class="done-card"><div class="big">🙏</div><h2>We are not taking new requests online right now</h2><p class="muted">Please check back soon.</p></div>`;
  }
  return html`<form id="lead" novalidate>
    <div><h2>${TUTOR ? 'Apply as a tutor' : 'Get a tutor in 24 hours'}</h2>
      <p class="muted small" style="margin:4px 0 0">${TUTOR ? 'Takes 1 minute. We will WhatsApp you about students near you.' : 'Free. Takes 1 minute. We will WhatsApp you with a suitable tutor.'}</p></div>
    ${field('name', TUTOR ? 'Your full name' : 'Parent / student name', { required: true, ac: 'name' })}
    ${field('phone', 'WhatsApp / mobile number', { type: 'tel', mode: 'tel', ac: 'tel', required: true, ph: '0300 1234567' })}
    <div class="form-grid">${field('city', 'City', { required: true, ph: 'e.g. Lahore', ac: 'address-level2' })}${field('area', 'Area', { ph: 'e.g. Johar Town' })}</div>
    ${TUTOR ? html`<div class="form-grid">${field('qualification', 'Qualification', { required: true, ph: 'e.g. BS Maths' })}${field('experience_years', 'Experience (years)', { type: 'number', mode: 'numeric', min: 0, max: 60 })}</div>`
      : html`${label('Class / grade')}${chips('class_level', CLASSES, true)}`}
    ${label(TUTOR ? 'Subjects you teach' : 'Subjects')}${chips('subjects', SUBJECTS)}
    ${label(TUTOR ? 'How do you want to teach?' : 'Tuition type', false)}${chips('mode', MODES, true)}
    ${label(TUTOR ? 'Available timing' : 'Preferred timing', false)}${chips('preferred_timing', TIMINGS)}
    ${TUTOR ? '' : field('budget', 'Monthly budget', { ph: 'e.g. Rs 8,000' })}
    ${field('message', TUTOR ? 'Anything else? (classes you teach, languages…)' : 'Anything else?', { textarea: true })}
    <label class="hp" aria-hidden="true">Website <input name="website" tabindex="-1" autocomplete="off"></label>
    <div class="form-err"></div>
    <button class="btn block" type="submit">${TUTOR ? 'Send my application →' : 'Find my tutor →'}</button>
    <p class="small muted" style="margin:0;text-align:center">By sending, you agree that Learn Fast Academy may contact you by phone or WhatsApp about this request.</p>
  </form>`;
}

function wire() {
  const f = $('#lead'); if (!f) return;
  $$('[data-chips]', f).forEach((g) => g.addEventListener('click', (e) => {
    const c = e.target.closest('.chip'); if (!c) return;
    if (g.dataset.single) $$('.chip', g).forEach((x) => { if (x !== c) { x.classList.remove('on'); x.setAttribute('aria-pressed', 'false'); } });
    c.classList.toggle('on'); c.setAttribute('aria-pressed', String(c.classList.contains('on')));
  }));
  f.addEventListener('submit', async (e) => {
    e.preventDefault(); clearFormErrors(f); $('.form-err', f).innerHTML = '';
    const pick = (n) => $$(`[data-chips="${n}"] .chip.on`, f).map((c) => c.dataset.v);
    const body = { kind: KIND, ...tracking, landing_path: location.pathname, subjects: pick('subjects').join(', '),
      preferred_timing: pick('preferred_timing').join(', ') || undefined, mode: pick('mode')[0], class_level: pick('class_level')[0] };
    for (const el of f.elements) if (el.name && el.value.trim()) body[el.name] = el.value.trim();
    // Friendly checks before the round trip; the server checks everything again.
    const errs = {};
    if (!body.name) errs.name = 'Please enter the name.';
    if (!body.phone || body.phone.replace(/\D/g, '').length < 10) errs.phone = 'Enter a mobile number like 0300 1234567.';
    if (!body.city) errs.city = 'Please enter your city.';
    if (!body.subjects) errs.subjects = 'Choose at least one subject.';
    if (!TUTOR && !body.class_level) errs.class_level = 'Choose the class.';
    if (TUTOR && !body.qualification) errs.qualification = 'Please enter your qualification.';
    if (Object.keys(errs).length) { showFormError(f, { fields: errs }); f.querySelector('.ferr')?.scrollIntoView({ behavior: 'smooth', block: 'center' }); return; }
    const btn = $('button[type=submit]', f), text = btn.innerHTML; btn.disabled = true; btn.innerHTML = '<span class="spin"></span>';
    try {
      const r = await api('POST', '/leads', body);
      ttq?.track('SubmitForm', { content_name: TUTOR ? 'Become a tutor' : 'Find a tutor', content_id: KIND });
      mount($('#card'), html`<div class="done-card fade-up"><div class="big">🎉</div><h2>Request received</h2><p>${r.message}</p>
        <p class="small muted">Keep your phone close. Our number may be new to you — please answer.</p>
        <div class="row wrap" style="justify-content:center;margin-top:12px"><a class="btn tonal" href="/">Visit Learn Fast Academy</a>
          ${TUTOR ? html`<a class="btn ghost" href="/?tab=signup">Create a teacher account</a>` : html`<a class="btn ghost" href="/become-tutor/">Are you a teacher?</a>`}</div></div>`);
      window.scrollTo({ top: 0, behavior: 'smooth' });
    } catch (err) {
      showFormError(f, err); btn.disabled = false; btn.innerHTML = text;
      f.querySelector('.ferr')?.scrollIntoView({ behavior: 'smooth', block: 'center' });
    }
  });
}

(async () => {
  let cfg = null;
  try { cfg = await api('GET', '/site/config'); } catch { /* still show the form; the server decides */ }
  mount($('#card'), form(cfg));
  wire();
  if (cfg?.tiktok_pixel_id) loadPixel(cfg.tiktok_pixel_id);
})();
