import { html, mount, $, post, patch, toast, session, signOut, applyTheme, showFormError, clearFormErrors, logo, VERSION, modal } from '../core.js?v=31';
import { header, state, isTeacher, roleLabel, loadSession } from '../app.js?v=31';
import { input } from './_ui.js?v=31';

const CREDITS = { by: 'Muhammad Shakeel', phone: '0300-4097608', phoneDial: '+923004097608', whatsapp: '0300-4097608', whatsappIntl: '923004097608', email: 'engrshakeel78@gmail.com' };

export async function settings({ el }) {
  header({ title: 'Settings', sub: 'Theme, profile and password' });
  const u = state.user || {}; const p = u.profile || {};
  const theme = localStorage.getItem('lfa.theme') || 'system';
  mount(el, html`<div class="sec">Appearance</div>
    <div class="card"><div class="seg" role="radiogroup" aria-label="Theme">${[['system', 'System'], ['light', 'Light'], ['dark', 'Dark']].map(([k, l]) =>
      html`<button type="button" role="radio" aria-checked="${k === theme}" class="${k === theme ? 'on' : ''}" data-theme-set="${k}">${l}</button>`)}</div></div>

    <div class="sec">My profile</div>
    <form class="card stack" id="profile" novalidate><div class="form-err"></div>
      <div class="row"><span class="bub royal">${(u.name || '?').trim()[0].toUpperCase()}</span><div class="grow"><div class="t">${u.name}</div>
        <div class="small muted">${roleLabel(u)}${u.student_code && !isTeacher() ? ' · ID ' + u.student_code : ''}${u.phone ? ' · ' + u.phone : ''}${u.roll_no ? ' · Roll ' + u.roll_no : ''}</div></div></div>
      <div class="form-grid">${input('name', 'Full name', u.name, { required: true })}${input('whatsapp', 'WhatsApp number', u.whatsapp, { type: 'tel', ph: '03XX-XXXXXXX' })}</div>
      <div class="form-grid">${input('username', 'Username (for sign-in)', u.username || '', { ph: 'e.g. ali.khan' })}${input('dob', 'Date of birth', p.dob || '', { type: 'date' })}</div>
      ${input('gender', 'Gender', p.gender || '', { options: [['', '—'], ['male', 'Male'], ['female', 'Female'], ['other', 'Other']] })}
      <div class="form-grid">${!u.phone ? input('phone', 'Mobile number', '', { type: 'tel', ph: '0300 1234567', hint: 'You can then sign in with it too.' }) : ''}${input('email', 'Email', u.email || '', { type: 'email' })}</div>
      ${isTeacher() ? html`<div class="form-grid">${input('qualification', 'Qualification', p.qualification)}${input('experience_years', 'Experience (years)', p.experience_years, { type: 'number', min: 0 })}</div>
          ${input('subjects', 'Subjects I teach', p.subjects)}${input('preferred_timing', 'Available timing', p.preferred_timing)}
          ${input('area', 'Area / city', p.area)}${input('bio', 'Short introduction', p.bio, { textarea: true, rows: 3 })}
          ${input('skills', 'Freelancing courses I can teach', p.skills, { hint: 'Comma-separated, e.g. Web Designing, SEO Expert' })}${input('other_skills', 'Other skills', p.other_skills)}
          ${input('quran_interests', 'Arabic and Quran I can teach', p.quran_interests, { ph: 'e.g. Nazra Quran, Tajweed' })}`
        : html`<div class="form-grid">${input('class_level', 'Class / grade', p.class_level)}${input('father_name', "Father's name", p.father_name)}</div>
          <div class="form-grid">${input('parent_name', 'Parent / Guardian name', p.parent_name)}${input('guardian_phone', 'Parent / Guardian mobile', u.guardian_phone || '', { type: 'tel', hint: 'Used for fee and attendance updates' })}</div>
          ${input('guardian_whatsapp', 'Parent / Guardian WhatsApp', p.guardian_whatsapp, { type: 'tel' })}
          ${input('school', 'School or institution', p.school)}
          ${input('subjects', 'Subjects I want to study', p.subjects)}${input('preferred_timing', 'Feasible timing', p.preferred_timing)}${input('area', 'Area / city', p.area)}
          <label class="row" style="justify-content:space-between;cursor:pointer"><span><span class="t">Show me Freelancing Courses</span>
            <span class="small muted" style="display:block">Courses you already joined always stay open.</span></span>
            <span class="switch"><input type="checkbox" name="freelance_interest" ${p.freelance_interest !== false ? 'checked' : ''}><i></i></span></label>
          ${input('skill_interests', 'Freelancing courses I want to learn', p.skill_interests, { ph: 'e.g. Graphic Design, Web Development' })}
          ${input('quran_interests', 'Arabic and Quran courses I want to learn', p.quran_interests, { ph: 'e.g. Nazra Quran, Tajweed' })}`}
      <div><button class="btn">Save profile</button></div></form>

    ${!isTeacher() ? html`<div class="sec">Privacy on scoreboards</div>
    <form class="card stack" id="privacy"><label class="row" style="justify-content:space-between;cursor:pointer"><span class="t">Show my full name to classmates</span>
        <span class="switch"><input type="checkbox" name="show_full_name" ${u.show_full_name ? 'checked' : ''}><i></i></span></label>
      ${input('handle', 'Nickname shown instead', u.handle, { hint: 'Leave empty to appear as initials + roll number.' })}
      <div><button class="btn tonal">Save privacy</button></div></form>` : ''}

    <div class="sec">Security</div>
    <form class="card stack" id="password" novalidate><div class="form-err"></div>
      ${input('current_password', 'Current password', '', { type: 'password', required: true })}
      <div class="form-grid">${input('new_password', 'New password', '', { type: 'password', required: true, hint: 'At least 8 characters.' })}${input('confirm', 'Confirm new password', '', { type: 'password', required: true })}</div>
      <div><button class="btn tonal">Change password</button></div></form>

    <div class="sec">App</div>
    <div class="card flush"><a class="li" href="/app/whats-new" data-link><span class="bub sm grape">✨</span><span class="grow t">What's new</span>›</a>
      <a class="li" href="/app/about" data-link><span class="bub sm royal">ℹ️</span><span class="grow t">About & credits</span>›</a>
      <a class="li" href="/privacy/" target="_blank" rel="noopener"><span class="bub sm ocean">🔒</span><span class="grow t">Privacy policy</span>↗</a>
      <a class="li" href="#" data-logout><span class="bub sm rose">🚪</span><span class="grow t">Log out</span></a></div>
    ${u.role !== 'admin' ? html`<div class="sec">Delete account</div>
      <div class="card stack"><p style="margin:0">${isTeacher()
        ? 'Delete your teacher account and sign out everywhere. Your classes, lessons and tests stay with the academy.'
        : 'Delete your account and your personal data: profile, photo, homework, test results, attendance, messages and files. Fee and payment records stay with the academy for its accounts, without your name or phone number.'}</p>
        <div><button class="btn danger" id="delAcc">Delete my account…</button></div></div>` : ''}`);
  $('#delAcc', el)?.addEventListener('click', () => modal({ title: 'Delete your account?', submit: 'Delete for good', danger: true,
    body: html`<p style="margin:0">This cannot be undone. You will be signed out on every device and cannot sign in again with this account.</p>
      ${input('password', 'Your password', '', { type: 'password', required: true })}
      ${input('confirm', 'Type DELETE to confirm', '', { required: true })}`,
    onSubmit: async (fd) => {
      await post('/me/delete', { password: fd.get('password'), confirm: String(fd.get('confirm')).trim() });
      await signOut().catch(() => {}); location.href = '/?msg=' + encodeURIComponent('Your account was deleted. Thank you for learning with us.');
    } }));

  if (location.hash === '#profile') setTimeout(() => $('#profile', el)?.scrollIntoView({ block: 'start', behavior: 'smooth' }), 60); // v2.6
  el.querySelectorAll('[data-theme-set]').forEach((b) => b.addEventListener('click', () => {
    localStorage.setItem('lfa.theme', b.dataset.themeSet); applyTheme();
    el.querySelectorAll('[data-theme-set]').forEach((x) => { x.classList.toggle('on', x === b); x.setAttribute('aria-checked', String(x === b)); });
  }));

  const submitting = (form, fn) => form?.addEventListener('submit', async (e) => {
    e.preventDefault(); clearFormErrors(form); $('.form-err', form) && ($('.form-err', form).innerHTML = '');
    const btn = $('button:not([type=button])', form); btn.disabled = true;
    try { await fn(new FormData(form), form); } catch (err) { if ($('.form-err', form)) showFormError(form, err); else toast(err.message, true); } finally { btn.disabled = false; }
  });

  submitting($('#profile', el), async (fd) => {
    const body = {};
    for (const [k, v] of fd) body[k] = k === 'experience_years' ? (v === '' ? null : Number(v)) : String(v).trim();
    for (const k of ['whatsapp', 'username', 'guardian_whatsapp', 'guardian_phone', 'phone', 'email', 'dob', 'gender']) if (!body[k]) delete body[k];
    if (!isTeacher()) body.freelance_interest = fd.get('freelance_interest') === 'on'; // v2.6
    await patch('/me', body);
    await loadSession(true); // v2.6: fresh profile and "Complete your profile" percentage
    toast('Profile saved');
  });
  submitting($('#privacy', el), async (fd) => {
    const me = await patch('/me', { show_full_name: fd.get('show_full_name') === 'on', handle: String(fd.get('handle') || '').trim() || null });
    state.user = { ...state.user, ...me }; session.setUser(state.user); toast('Privacy saved');
  });
  submitting($('#password', el), async (fd, form) => {
    if (fd.get('new_password') !== fd.get('confirm')) { showFormError(form, { fields: { confirm: 'Passwords do not match.' } }); return; }
    await post('/me/password', { current_password: fd.get('current_password'), new_password: fd.get('new_password') });
    // The server signs every device out after a password change.
    await signOut(); location.href = '/?msg=' + encodeURIComponent('Password changed. Please sign in with your new password.');
  });
}

const LOG = [
  ['Version 2.6', 'versionCode 16 · app and website', [
    'Shorter student sign-up in 2 steps: name (a username is made for you), class and subjects, Freelancing Courses and Arabic & Quran ticks, then an optional mobile number and a password.',
    'New teacher sign-up: education and experience lists, subject tick boxes, Freelancing and Arabic & Quran courses you can teach, and timing.',
    'After sign-up a popup shows your username and password with Copy and Send to my WhatsApp. Your username is also shown under Profile.',
    'Teachers can sign in before approval to look around and take free courses. Teacher tools open after the academy approves the account.',
    '"Complete your profile" card on the student home page: add school, parent, date of birth and other details any time.',
    'Freelancing Courses are shown to students who want them: switch "Show me Freelancing Courses" under Profile. Courses you joined always stay open.',
  ]],
  ['Version 2.5', 'versionCode 15 · app and website', [
    'Settings → Delete my account: students and teachers delete their own account. Fee and payment records stay with the academy without the name, phone or screenshots.',
    'Discussion room: report a message (🚩) or block a classmate (🚫). Teachers and the admin review reports in Discussion room → Reports.',
    'Privacy policy (learnfastacademy.site/privacy) and an account deletion page with a request form (learnfastacademy.site/delete-account). Admins handle requests in Admin → Deletion requests.',
    'The Android app targets Android 16 and has a Google Play edition, where Freelancing Courses are bought with Google Play. Admins set each course\'s Google Play product ID in the course editor.',
  ]],
  ['Version 2.4', 'versionCode 14 · app and website', [
    'Admin → Content library: every book, note, PDF and video from every class. Edit the details, archive (hidden from students, kept) or delete after typing the title.',
    'Sign-up is now three short steps; the date of birth uses Day / Month / Year lists (website) and a calendar (app).',
    'Paid Courses is now Freelancing Courses and opens on the freelancing courses; academic courses are still there.',
    'The side menu is organised into groups in a fixed order.',
  ]],
  ['Version 2.3', 'versionCode 13 · app and website', [
    'Admins can delete all approved or all rejected Education updates at once (type DELETE to confirm); deleted headlines are not collected again.',
    'Admins choose how long approved updates are kept (1 week to 1 year, or always). Pinned updates always stay.',
    'New headlines are collected automatically every 30 minutes; the review page shows the last check.',
  ]],
  ['Version 2.2', 'versionCode 12 · Android app', [
    'Built-in browser in the app: Education updates and links in academy News open inside the app, with back, forward, reload, share, copy link, text size and Open in browser.',
  ]],
  ['Version 2.1', 'versionCode 11 · app and website', [
    'Students added by the admin or a teacher get a username and a temporary password (shown once, with Copy and Send on WhatsApp). At the first sign-in they choose their own password.',
    'Admins edit every student detail (username, class, subjects, parent, freelancing courses) and can delete a student with all their records after typing the name.',
    'Sign-up: students can pick Freelancing & professional skills courses, and may join for those courses only.',
    'The main admin can hide About & Credits for a specific person.',
    'Home: the academy\'s own news is highlighted in the academy colours, with Education updates below as a carousel (one headline at a time).']],
  ['Version 2.0', 'versionCode 10 · app and website', [
    'News → Education updates: the latest Jobs, Admissions, Tests, Scholarships, Results, Education Policy and Tech news from English and Urdu news websites, with category, language and search filters. Tap a headline to read it on its website.',
    'Every headline is checked by the academy first: admins approve or reject collected items in the review queue, and can change the category, pin items, add or switch off sources and block words.',
    'New approved updates show as one in-app notification, not on the phone.']],
  ['Version 1.9', 'versionCode 9 · app and website', [
    'News: the academy posts the latest news with pictures and videos (uploaded or YouTube). Everyone can read it, and the latest post is shown on the home page.',
    'Phone notifications for new notices, homework, tests, courses and News. The admin can make notifications required in the Android app.',
    'Admin → Teachers: add a teacher (approved at once with a temporary password), see what each teacher teaches, and delete a teacher — their classes, lessons and tests are kept.',
    'The admin can archive or delete a class (typing its name to confirm) and archive or delete a course.',
    'Android: every main section\'s header slides away while you scroll; update notices appear once plus a red badge; updates can download in the background; tests can be filled from a CSV file.']],
  ['Version 1.8', 'versionCode 8 · app and website', [
    'Send invoices, receipts and progress reports to parents on WhatsApp with one tap (free). WhatsApp opens with the parent\'s number and the message ready; the parent gets a link to a printable copy.',
    'Live classes in the Android app now open the class room directly, so they no longer stay on a blank screen. A loading screen and an "Open in browser" button help on slow connections.',
    'Admin → Integrations: the main admin pastes API keys of other services (live classes, WhatsApp Business, Zoom, Google, email). Keys are stored encrypted and never shown again in full.',
    'The academy WhatsApp number can be changed by the admin in Payment accounts; the website, the app and parent messages use it at once.']],
  ['Version 1.7', 'versionCode 7 · app and website', [
    'Android: Check for updates in More → App. New versions download from learnfastacademy.site, are verified and install over the app; the app also checks when it opens.',
    'Website: Download the Android app from the home page (always the latest signed version).',
    'Freelancing & Skills is now part of Paid Courses: filter All, Academic or Freelancing & Skills, then choose a skill.',
    'Android admin panel: the header and the numbers slide away while you scroll, so the list uses the whole screen.']],
  ['Version 1.6', 'versionCode 6 · app and website', [
    '"Video courses" are now called Paid Courses. Admins give each course a type and, for professional courses, a category.',
    'New Freelancing & Professional Skills section: graphic design, web and app development, video editing, AI tools, digital marketing and more.',
    'Fees & payments: the academy JazzCash and Bank Al Habib accounts are shown with Copy buttons on every payment form.',
    'Sign-up asks for father\'s name, date of birth, gender, school, Parent / Guardian WhatsApp and (for teachers) professional skills. Choose a username to sign in with.',
    'Your Student ID is shown on your home page and profile.',
    'Notifications: approvals, rejections (with the reason), live classes and requests now appear under the 🔔 bell.',
    'Admins manage the class, subject, course type, category and skill lists, and see an activity log of important actions.',
    'Teachers see their students\' fees read-only; only the admin changes fee records. Deleting a class now needs the admin and the class name typed in (archive is safer).',
    'Official academy number: 0300-4097608.',
    'Fees & Payments: invoices for each month, a payment form (JazzCash or Bank Al Habib, transaction ID, date and screenshot) that stays Pending Verification until the admin approves, partial payments, printable invoices and receipts, and notifications at every step.',
    'Permissions: the main admin switches individual co-admin powers (classes, assignments, enrolments, accounts, fees, settings, leads, activity log) and teacher powers (create classes, students and live classes) on or off. The server enforces every switch.']],
  ['Version 1.5', 'versionCode 5 · app and website', [
    'A screenshot of the payment is required to join a paid class or course; the app reads the amount and transaction ID from it',
    'The admin sees the screenshot with checks: amount, academy account, duplicate transaction ID or picture',
    'Teachers pick students from the academy list to add to their class, or ask to remove one — the admin approves',
    'Teachers see every class and ask to teach a subject; one teacher can teach many subjects',
    'Teachers can open paid courses after approval: pay with a screenshot or ask for free access',
    'Live classes open inside the app and web app (when the academy has set up in-app classes)',
  ]],
  ['Version 1.4', 'versionCode 4 · app and website', [
    'New students go straight to their panel after sign-up. They see every class and course, and ask to join; the admin approves (with optional fee payment details) on one Requests screen.',
    'Subject teachers: each subject has a usual teacher, and the admin picks the teacher of every subject for each student when approving. Teachers see only their own classes and students.',
    'Paid courses: video lessons, books, notes and tests that unlock when a student enrols. Students pay by JazzCash, Easypaisa or bank and enter the transaction ID; the admin approves. Access can be lifetime or for a set number of days, with renewals.',
    'Live online classes: teachers schedule a class or go live now; students press Join to enter the video room. Who joined is recorded.',
    'Students see their next live class and their teachers (with WhatsApp, call and email buttons when the admin allows it) on the home page.',
    "New admin access rules: show teachers' contact details to students, live classes on/off, and the website ad forms on/off.",
    'Co-admins: the admin can give chosen teachers extended admin access (approvals, users, access rules and leads).',
    'Website: new Find a tutor and Become a tutor pages for TikTok and other ads, with an Ad leads list in the admin panel and optional TikTok Pixel.']],
  ['Web app', 'December 2026', [
    'Learn Fast Academy now works in any browser at learnfastacademy.site — sign in or sign up on the home page.',
    'Every screen has its own link (for example /app/tasks or /app/tests/12), so you can bookmark and share pages.',
    'Everything from the Android app: library, videos, homework, tests, progress, discussion room, notices, attendance, fees and the admin panel.',
    'Light and dark theme, works on phones, tablets and computers.']],
  ['Version 1.3', 'versionCode 3', [
    'Admin panel: approvals, all users, and on/off access rules.',
    'Teacher sign-ups wait for the admin; teachers can approve student sign-ups when required.',
    'Students discussion room for every batch, with replies and pinned messages.',
    'Short but complete sign-up forms for students (class, subjects, timing, parent contact) and teachers (qualification, experience, subjects).',
    'This change log, and the WhatsApp number in About & credits.']],
  ['Version 1.2', 'versionCode 2', [
    'New colourful design with gradient headers, animated tabs and skeleton loading.',
    'Sync button on every main tab; better sync after logging out and in again.',
    'Sign-in by email, phone number or roll number plus password (WhatsApp/SMS codes removed).',
    'Fixes for the keyboard covering the login form, a crash on About & credits, and small screens.']],
  ['Version 1.0', 'versionCode 1', ['First release: books, video lessons, homework, MCQ tests, scoreboards, progress, attendance, fees and notices.']],
];

export async function whatsNew({ el }) {
  header({ title: "What's new", sub: 'Change log', back: session.get()?.refresh_token ? '/settings' : '/' });
  mount(el, html`<div class="stack">${LOG.map(([v, sub, items], i) => html`<div class="card">
    <div class="row"><span class="bub ${['rose', 'grape', 'ocean', 'mint', 'royal'][i % 5]}">${v === 'Web app' ? '🌐' : '✨'}</span><div class="grow"><div class="t">${v}</div><div class="small muted">${sub}</div></div>${i < 1 ? html`<span class="badge info">New</span>` : ''}</div>
    <ul style="margin:12px 0 0;padding-left:20px;line-height:1.6">${items.map((t) => html`<li>${t}</li>`)}</ul></div>`)}</div>`);
}

export async function about({ el }) {
  header({ title: 'About & credits', back: session.get()?.refresh_token ? '/settings' : '/' });
  const row = (ic, label, value, href, act, g, ext = false) => html`<div class="li"><span class="bub sm ${g}">${ic}</span>
    <span class="grow"><span class="small muted">${label}</span><br><span class="t">${value}</span></span>
    <button class="btn ghost sm" data-copy="${value}" aria-label="Copy ${label}">Copy</button>
    <a class="btn tonal sm" href="${href}" ${ext ? html`target="_blank" rel="noopener"` : ''}>${act}</a></div>`;
  mount(el, html`<div class="hero-card" style="background:var(--hero);color:#fff;border-radius:var(--radius);padding:24px;text-align:center">
      <div style="display:flex;justify-content:center">${logo()}</div>
      <h2 style="margin:10px 0 4px">Learn Fast Academy</h2><div style="opacity:.9">Version ${VERSION} · learnfastacademy.site</div></div>
    <p class="muted" style="text-align:center;margin:16px auto;max-width:520px">Home tuition, made smarter: study materials, video lessons, assignments, tests, scoreboards and progress tracking.</p>
    <div class="card flush"><div class="li"><span class="bub sm royal">💡</span><span class="grow"><span class="small muted">Design and Coded By</span><br><span class="t" style="font-size:1.15rem">${CREDITS.by}</span></span></div>
      ${row('📞', 'Phone', CREDITS.phone, `tel:${CREDITS.phoneDial}`, 'Call', 'ocean')}
      ${row('💬', 'WhatsApp', CREDITS.whatsapp, `https://wa.me/${CREDITS.whatsappIntl}`, 'Open WhatsApp', 'mint', true)}
      ${row('✉️', 'Email', CREDITS.email, `mailto:${CREDITS.email}`, 'Email', 'grape')}</div>
    <div style="text-align:center;margin-top:16px"><a class="btn tonal" href="/app/whats-new" data-link>✨ What's new · change log</a></div>`);
  el.querySelectorAll('[data-copy]').forEach((b) => b.addEventListener('click', async () => {
    try { await navigator.clipboard.writeText(b.dataset.copy); toast('Copied'); } catch { toast('Copy not available', true); }
  }));
}
