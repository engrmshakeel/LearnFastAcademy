# Changelog

## Version 2.4 (versionCode 14)

- **Content library** (web Admin → Content library, app Admin → Content; `academics.manage`): every book, note, PDF and video
  across all classes — search, filter by type / status / class / teacher, open, edit title / author / description, archive or
  restore, delete after typing the title (file removed from storage). `GET /admin/content`, `PATCH|DELETE /admin/content/{type}/{id}`;
  audit `content.update|archive|restore|delete`.
- **Archive**: `materials.is_archived`, `videos.is_archived` (`cron/migrate_v24.php`). Archived items are hidden from students
  everywhere (lists, chapter content, counts, course outline, weak-topic suggestions, file access) and kept for teachers and admins.
- **Sign-up** (website and app): three steps (About you · Class & subjects / Teaching · Parent & account) with checks per step and a
  jump back to the step with a server error; required fields marked *; date of birth with Day / Month / Year lists (web — the
  browser date box failed in several phone and in-app browsers) and a calendar picker (app — it was a typed YYYY-MM-DD box).
- **Paid Courses → Freelancing Courses** everywhere users see it; the page opens on the Freelancing filter (Academic and All stay).
- **Menus**: the website side menu / More page and the app's More screen are grouped in a fixed order (Teaching or My learning,
  Students & fees, Courses, Fees, News & messages, App). The student "Improvement" side link duplicated the Progress tab and was removed.
- **Google AdSense** script on the public pages only (home, topic pages, find / become a tutor) and `ads.txt`; never in the signed-in app.

## Version 2.3 (versionCode 13)

- **Delete all approved / all rejected Education updates** (web Review page and app Review screen, `news.manage`):
  `POST /admin/edu-news/clear {status, confirm:"DELETE", include_pinned?}`; typed confirmation; pinned items are kept unless
  ticked; audit `edu_news.clear`.
- **Deleted headlines are not collected again**: new table `edu_removed` (`cron/migrate_v23.php`) remembers the links of
  deleted items for 60 days; the collector skips them. The automatic clean-up uses it too.
- **Keep approved updates for …** (Sources page → Automatic clean-up): 7, 15, 30, 60, 90, 120 (default), 180, 365 days or
  always; counted from approval; pinned always stay. Text setting `edu_keep_approved_days`; `PUT /admin/edu-settings
  {keep_approved_days}` applies a shorter period straight away and reports how many were removed.
- **Collection every 30 minutes** (Hostinger cron `17,47 * * * *`, was hourly). `GET /admin/edu-news` and `/admin/edu-sources`
  return `auto_check_minutes`, `last_check_at`, `keep_approved_days` (and `keep_choices`); `counts.approved_pinned`.

## Version 2.2 (versionCode 12)

- **Built-in browser (Android)**: Education updates (list, Home carousel, admin review) and links inside academy News posts
  open in an in-app browser screen (`ui/browser/BrowserScreen.kt`, `BrowserRoute`): page title and site, padlock for https,
  loading bar, back / forward, reload, share, copy link, text size (remembered) and Open in browser; error screen with Try again.
- Locked down: only http/https pages; no file or content access, no location, no mixed content, nothing from the app is sent to
  the page. WhatsApp, YouTube, Play Store, Facebook, phone, e-mail and download links go to the phone's own apps
  (`opensInApp()`, covered by `BrowserLinksTest`). The website keeps opening links in a new tab. No server changes.

## Version 2.1 (versionCode 11)

- **Student logins**: `POST /students` (admin or teacher) makes a unique username from the name (`Auth::uniqueUsername`,
  e.g. `ali.khan`, `ali.khan2`) and a temporary password, returned once with `login_message` (Copy + Send on WhatsApp via
  wa.me — free route). The password is never written to the audit log. Admin password resets work the same way.
- **Forced password change**: `users.must_change_password` (set on new students and every reset). Until the user sets their own
  password, the API answers 403 `password_change_required` except `/me`, `/me/password`, `/auth/logout`, `/lookups`,
  `/site/config`. Apps older than 2.1 (User-Agent `LearnFastAcademy/1.x|2.0`) are not blocked, so nobody is locked out.
  `POST /me/password` needs no current password in this mode and keeps the calling device signed in.
- **Edit and delete students**: `PATCH /students/{id}` edits everything (username, phones, class, subjects, parent, skills).
  `GET /admin/students/{id}/delete-preview` + `DELETE /admin/students/{id}?confirm_name=` (`users.manage`) delete the student and
  everything that belongs to them (submissions, results, attendance, payments, enrolments, files …) after the typed name; audit `student.delete`.
- **Freelancing sign-up**: `user_profiles.skill_interests`; the student sign-up shows the Freelancing & Skills list; with any
  chosen, class and subjects are optional.
- **About & Credits per person**: `users.show_credits` (default on), `PATCH /admin/users/{id}` `show_credits` (main admin only),
  returned in `/me`. Web and app hide the page when off.
- **Home**: highlighted Academy News card (brand gradient) above a neutral Education updates carousel (one headline, 6 s,
  swipe, pauses on touch, no auto-slide with reduced motion). `GET /edu-news` accepts `limit` (5–50).
- Upgrade: run `cron/migrate_v21.php` once (additive columns).

## Version 2.0 (versionCode 10)

- **Education updates** (News → Education updates, web and app): headlines from English and Urdu news feeds — Google News
  searches (jobs, admissions, tests, scholarships, results, education policy & HEC, EdTech) and newspaper feeds (Dawn,
  Express Tribune, Express Urdu, Daily Jang, Independent Urdu, BBC Urdu) with an "education stories only" filter.
  Only headline, short summary, source, date, picture link and URL are kept; readers open the original website.
- **Review is mandatory**: collected items wait in `/app/news/review` (web) / News → Education updates → Review (app) until an
  admin with `news.manage` approves or rejects them (bulk or one by one; category can be changed; approved items can be pinned
  or removed). Sources page: add a feed or Google News search words (checked on save), switch off, delete; blocked words.
- **Collection**: `cron/fetch_edu_news.php` every hour (Hostinger cron), keyword categories in English and Urdu, duplicates
  skipped, items older than 30 days skipped, waiting/rejected items removed after 30 days and approved ones after 120 days.
- **Notifications**: approving sends ONE in-app notification (`edu_updates`). The app never turns it into a phone notification,
  and the API hides it from apps older than 2.0 (which would have).
- API: `GET /edu-news`, `GET /admin/edu-news`, `POST /admin/edu-news/decide`, `PATCH /admin/edu-news/{id}`,
  `GET|POST|PATCH|DELETE /admin/edu-sources`, `POST /admin/edu-fetch`, `PUT /admin/edu-settings`. Admin summary gains `edu_pending`.
- Upgrade: run `cron/migrate_v20.php` once (tables `edu_sources`, `edu_items`, default sources) and add the hourly cron job.

## Version 1.9 (versionCode 9)

- **News**: `news_posts` / `news_media` (`cron/migrate_v19.php`), `GET /news`, `GET /news/{id}`, `POST|PATCH|DELETE /news/{id}`
  (admin with the new `news.manage` permission). Text with links, pictures (`news_image`, 10 MB) and videos (`news_video`,
  500 MB, resumable upload) or a YouTube / web link; drafts, pinning. Pictures and videos of published posts are readable by
  every signed-in user. Publishing (first time) notifies everyone. Web: sidebar **News**, post pages, editor, latest post on
  Home. App: More → News, latest post on Home, editor with picture / video upload.
- **Notifications for new content**: notices (class or everyone), homework, published tests, newly published courses and
  News now create inbox notifications (`Notify::everyone`). The Android app's background sync (every 30 min) shows new inbox
  items as phone notifications that open the matching screen when tapped.
- **Notifications required** (`notifications_required` access rule, default off): on = the Android app shows a full-screen
  notice until notifications are allowed (Android 13+ permission or phone settings); off = users are asked once.
- **Teacher management**: `GET|POST /admin/teacher-accounts`, `DELETE /admin/teacher-accounts/{id}?confirm_name=` (`users.manage`).
  Add a teacher (approved, temporary password); delete after typing the name — everything the teacher created (classes,
  lessons, tests, files, notices, live classes …) moves to the main admin first; subjects become "no teacher". Web: Admin → Teachers.
  App: Admin → Teachers tab / Access → Teachers.
- **Archive / delete**: web class editor gains "Delete class…" (type the name); the app's class page gains Archive / Delete.
  Courses already had archive and delete (delete only without enrolments).
- **Tests from CSV in the app**: Tasks → Tests & MCQs → **From CSV** creates the test and opens the import (validate, preview, import).
- **App updates**: the update dialog appears once per version (start-up, returning to the app, or a phone notification from the
  background check); after that a red notice on top and a red dot on More stay until the update is installed.
  "Download in background" downloads with a progress notification, checks the SHA-256, then notifies "ready — tap to install"
  (Android always asks the user to confirm the install).
- **Collapsing headers** on every main tab (Library, Content, Tasks, Progress, Students), as on the admin panel in 1.7.

## Version 1.8 (versionCode 8)

- **WhatsApp to parents (free "one tap", no WhatsApp API)**: `POST /admin/whatsapp/prepare {kind: invoice|receipt|report, id}`
  returns the parent's number (Parent / Guardian WhatsApp, else parent phone, as 92…), the message and `wa_url` / `app_url`.
  The app and website open WhatsApp with the chat and text ready; the admin presses Send. Every prepared message is logged
  (`whatsapp_log`, `GET /admin/whatsapp/log`). Buttons: fee records, invoice page, approved payments (receipt), student
  (progress report: attendance last 30 days, recent tests, fee balance). Invoice / receipt need `fees.manage`.
- **Share links**: `https://learnfastacademy.site/share/?k=…&id=…&e=…&t=…` (HMAC-signed, 60 days) open a printable copy
  (Print / save as PDF) without signing in, via public `GET /share/{kind}/{id}`. No phone numbers are shown; receipts only
  after approval.
- **Live classes (Android)**: the JaaS room now loads directly in the WebView (no iframe on a learnfastacademy.site page,
  which needed third-party cookies and stayed blank on many phones). Loading screen, "still loading" hint after 20 s,
  "Open in browser" fallback, leaving after hang-up, and recovery if the WebView renderer stops. Website: loading
  indicator behind the room and an "Open the class in a new tab" link if it takes long.
- **Integrations (main admin only)**: Admin → Integrations (web) / Admin → Access → Integrations & API keys (app) for JaaS,
  WhatsApp Business Cloud API (stored only — automatic sending stays off until approved), Zoom, Google and SMTP.
  Values are encrypted (AES-256-GCM, key derived from `jwt_secret`) in `integration_keys`; secrets are never returned (masked
  only); the audit log records field names only. JaaS keys saved here win over `config/jaas.php`; "Test keys" signs a token.
- **Academy WhatsApp number** (`academy_whatsapp` site setting) is editable on the website and in the app (Admin → Access →
  Academy WhatsApp & payment accounts, which also edits JazzCash and bank details); `/site/config` returns
  `academy_whatsapp` and `academy_whatsapp_intl`, used by payment screens and parent messages.
- Upgrade: run `cron/migrate_v18.php` once (adds `integration_keys`, `whatsapp_log`).

## Version 1.7 (versionCode 7)

- **In-app updates (Android)**: More → App → **Check for updates**, plus a quiet check when the app opens. The app reads
  `GET /app/version` (now with `download_url`, `apk_sha256`, `apk_size`, `release_notes`), downloads the signed APK from
  `learnfastacademy.site/download/`, verifies its SHA-256 and opens Android's installer (asks once for "Install unknown apps").
  Android accepts it only when it is signed with the academy's release key.
- **Release files**: `public_html/download/LearnFastAcademy-<version>.apk` and `download/latest.json`
  (`{version_name, version_code, file, sha256, size, notes}`) drive the update check; no code change per release.
- **Website**: the home page shows the real version (was stuck at 1.4) and a **Download the Android app** link to the latest APK.
- **Paid Courses** now include Freelancing & Skills: filters All / Academic / Freelancing & Skills with skill chips (web and app).
  The separate Freelancing menu item and home card are gone; old `/app/freelancing` links open the filter.
- **Android admin panel**: the header and the stat tiles slide away while the list scrolls (and return at its top); the class picker
  that had no use there is removed.

## Version 1.6 (versionCode 6) — stage 3: invoices and fee payments

- **Invoices**: `fee_records` is now the invoice ledger (`invoice_no` INV-YYYYMM-00042, `paid_amount`, `issued_at`,
  `last_payment_at`; `cron/migrate_v16_3.php` numbers existing records and balances paid ones). Admin → Fee records →
  **Generate invoices** creates one per active student at the class's monthly fee, never twice (`POST /admin/invoices/generate`).
- **Payment submission** (`POST /payments`, students): invoice (or general payment), amount, JazzCash / Bank Al Habib,
  transaction ID, payment date and the required screenshot (read on the device to fill the form). Student details are filled in
  from the account. Saved as **Pending Verification** with a unique reference (PAY-YYMMDD-XXXXXX). The same transaction ID or
  screenshot cannot be sent twice; a rejected payment can be corrected and sent again.
- **Verification** (Admin → Fee payments, app More → Fee payments; needs `fees.manage`): screenshot, invoice balance and hints
  (amount matches, academy account on the receipt, transaction ID on the receipt, duplicates). **Approve** adds the amount to the
  invoice (partial payments add up; the invoice turns Paid when covered) and issues a receipt number (RCT-YYMM-00042).
  **Reject** needs a reason; the payment and screenshot are kept. Nothing is ever confirmed from a screenshot alone.
- **Student dashboard**: pending fee on the home page; Fees & Payments page with invoices, payment options, the form and history.
- Printable **invoice** and **receipt** pages on the website (Print / save as PDF). Teachers' fee list shows paid amount, last payment
  date and invoice number (read only). Notifications for new invoices, submissions, approvals and rejections; all decisions logged.

## Version 1.6 (versionCode 6) — stage 2: permissions

- **Per-user permissions** (`user_permissions`, `cron/migrate_v16_2.php`). Co-admins: create/edit batches, classes and subjects;
  assign teachers; assign students and approve class requests; approve paid-course enrolments; create/edit paid courses; manage
  accounts; approve teacher requests; change fees; access rules / payment accounts / lists; ad leads; activity log. Every teacher:
  create their own classes, create student accounts, create live classes.
- Everything defaults to **on**, so nobody loses access on upgrade; only the **main admin** changes permissions
  (`GET/PUT /admin/users/{id}/permissions`, website Admin → user → Permissions, app Admin → user).
- Enforced on the server for every route (`'admin:perm'` / `'teacher:perm'` route guards plus checks inside controllers);
  `GET /me` returns `permissions` so the web app and Android app hide buttons the user may not use.
- Permission changes are written to the activity log and the person is notified.

## Version 1.6 (versionCode 6) — stage 1

### New
- **Freelancing & Professional Skills** (web tab and app screen): paid courses with a professional category (graphic design,
  web and app development, video editing, AI tools, digital marketing, SEO, e-commerce and more).
- **Admin-managed lists** (`GET /lookups`, Admin → Lists): class levels (KG … A Level), subjects grouped into General Academic and
  Arabic & Quran Education, course types, freelancing categories and teacher skills. Items in use are switched off, not deleted.
- **Fees & Payments**: JazzCash (Muhammad Shakeel, 03004097608) and Bank Al Habib (Muhammad Shakeel, 10960081001678010) shown with
  working Copy buttons ("Copied Successfully!") on the fees page, class join and course checkout. Editable in Admin → Access rules.
- **Sign-up fields**: father's name, date of birth, gender, school, Parent / Guardian WhatsApp, optional username (sign in with it),
  teachers' professional skills and other skills. Duplicate usernames, phones and emails are refused; equal names are fine.
- **Student ID** (`LFA-00042`, from the account number) on the student home page and profile.
- **Notifications inbox** (`GET /notifications`, 🔔 bell): enrolment / class approvals and rejections with the reason, live classes,
  teacher requests, and new sign-ups / payment requests for admins.
- **Activity log** (`GET /admin/audit`, Admin → Activity log) of approvals, account changes, fees, settings, list changes and deletions.
- Paid courses have a **course type, category and duration**.

### Changed
- "Video courses" are now **Paid Courses** everywhere (no data changed).
- "Parent" fields are labelled **Parent / Guardian**.
- **Teachers see fees read-only**; only the admin / co-admin changes fee records (`PUT /fees` is admin-only).
- **Deleting a class** needs the admin and the class name typed in (`?confirm_name=`); archiving is the safe option.
- Official academy number **0300-4097608** on the About / credits pages (the admin's sign-in number is unchanged).
- Payment methods offered: JazzCash and Bank Al Habib (older Easypaisa / Other requests still display).

## Version 1.5 (versionCode 5)

### New
- **Payment screenshot required** (app and web): joining a class with a fee or enrolling in a paid course needs a
  screenshot of the JazzCash / Easypaisa / bank payment, picked from the gallery or taken with the camera. The text
  is read on the device for free (ML Kit on Android, Tesseract.js in the browser) and the server picks out the amount,
  transaction ID, date and account (`POST /payments/read`), so the form fills itself in. Screenshots are private: only
  the person who sent them and admins can open them.
- **Automatic checks for the admin**: each request shows the screenshot with checks: amount matches the fee, our
  account number is on the receipt, the transaction ID is on the receipt, and warnings when a transaction ID or the
  same image was used before.
- **Every subject has a teacher**: a subject cannot be left without a teacher. A teacher can teach several subjects.
- **Teacher requests**: a teacher (without admin access) asks to teach a subject, to add students from the academy
  list to a class they teach, or to remove a student. Nothing changes until the admin approves on the new
  **Teacher requests** screen (Admin panel on web; More → Teacher requests in the app).
- **Teachers see every class and paid course**. To open a paid course they pay (with a screenshot) or ask the admin
  for free access; they can then view the course but only its own teachers can change it.
- **Live classes inside the app and the website**: with a JaaS (8x8) account the class room opens inside the app
  and the web app, with signed room tokens (the teacher is the moderator). Without JaaS keys it falls back to the
  browser as before.

### Removed
- "Cash" and "Pay later" when joining a paid class or course.

## Version 1.4 (versionCode 4)

### New
- **Open sign-up and class requests** (app and web): a new student goes straight to their panel after sign-up
  (no sign-in approval any more; students who were waiting are approved by the upgrade). They see every class with
  its timing, fee, subjects and usual teachers and tap **Request to join**, optionally with fee payment details
  (JazzCash / Easypaisa / bank reference). The admin or a co-admin approves on the same **Requests** screen as paid
  courses; the class content stays locked until then.
- **Per-student subject teachers**: each subject has a usual teacher. When approving a request the admin confirms
  or changes the teacher of every subject for that student, and can change them later on the student's page.
- **Teachers see only what is theirs**: a teacher without admin access sees only the classes they created or teach
  a subject in, and only the students assigned to them (students list, class members, homework, tests, attendance,
  fees, progress, leaderboard, live-class attendance). Only the admin changes classes they did not create.
- **Paid courses** (app and web): the admin creates a course with a price and lifetime or limited-days access;
  teachers add videos, books, notes and tests to it like a batch. Students browse the catalog, pay by JazzCash /
  Easypaisa / bank and enter the transaction ID; the admin or a co-admin approves in Admin → Enrolments and the lessons
  unlock at once. Access locks again when it ends; students can renew. Free courses unlock straight away. The admin can
  also enrol students who paid in person, reject requests with a reason, or remove access.
- **Live online classes** (app and web): a teacher goes live now or schedules a class for a batch; students get a
  "Join live class" card on Home. Free Jitsi Meet video rooms open in the Jitsi app or a browser tab. Teachers see
  who joined and who did not; a notice is posted automatically. Live classes end 60 minutes after their planned end.
- **Co-admins:** the main admin can switch on extended access for a teacher (account page). Co-admins get the admin
  panel (approvals, users, access rules, leads) but cannot change the main admin, other co-admins or themselves.
- **Teacher contacts for students:** a "My teacher" card with WhatsApp, call and email buttons; the admin can switch
  it off (contacts are then hidden by the server).
- **Website ad pages for TikTok:** `/find-tutor/` and `/become-tutor/` short forms. Requests are saved as leads with
  UTM/ttclid source; TikTok Pixel ID is set in Admin → Access (nothing is sent until it is set; no personal data).
- **Ad leads** list (web and app): filters, search, WhatsApp / call, status and notes, delete, CSV export (web).
- New access rules: teacher contacts visible, live classes, website tutor forms.

### Improved
- Admin summary shows co-admins, new ad leads and classes live now. Landing page links to the new pages.

## Web app (learnfastacademy.site)
- New landing page at https://learnfastacademy.site/ in the app's colours, with sign in / create account (student or
  teacher, same fields as the app) in one hero section.
- After sign-in the browser opens the web app under `/app/…` with real links for every screen, e.g. `/app/home`,
  `/app/library/books/12`, `/app/tests/5/take`, `/app/discussion`, `/app/admin?tab=access`. Links can be bookmarked,
  shared and reloaded; Back/Forward work.
- Every app feature: home, library (PDF viewer, video player with resume), content and doubts, homework and
  submissions, MCQ tests (timer, autosave, results, CSV import/export), progress, leaderboard, insights, students,
  batches, attendance, fees, notices, discussion room, approvals, admin panel, settings, change log, About & credits.
- Plain HTML/CSS/JavaScript (no build step) in `backend/public_html/index.html`, `app/`, `assets/`; it talks to the
  same `/api`. `app/.htaccess` sends every `/app/…` URL to `app/index.html`.

## Version 1.3 (versionCode 3)

### New
- **Admin panel** (bottom tab for the admin account): summary (students, teachers, waiting sign-ups), Approvals,
  Users (search, filter, open an account: approve / reject, activate / deactivate, reset password, change role) and
  Access rules.
- **Access rules (on/off):** student sign-up, teacher sign-up, approve teachers first (default on), approve students
  first (default off), students can use the app (pause all students), discussion room, students can post.
- **Teacher approval:** teacher sign-ups wait for the admin; teachers can approve student sign-ups
  (More → Sign-up requests) when student approval is on.
- **All access:** the admin has every teacher feature plus the admin panel. Admin sign-in: mobile number 03184097608.
- **Students discussion room** per batch (Home card, teacher quick action, More): replies, copy, teachers pin and
  remove messages, new messages every 8 seconds.
- **Comprehensive, short sign-up**: Student/Teacher switch. Students: name, student mobile, WhatsApp ("same as"
  chips), class, parent name and phone/WhatsApp, subjects to study, feasible timing, area, email, password.
  Teachers: name, mobile, WhatsApp, qualification, experience, subjects taught, available timing, area, email,
  short introduction, password (optional academy code).
- **Change log** screen (More → What's new, and About & credits) and a one-time "What's new" after updating.

### Improved
- About & credits lists the WhatsApp number 0300-4097608 (open in WhatsApp or copy).
- Paused, rejected or not-yet-approved accounts get a clear message and are signed out.

### Backend
- New tables `user_profiles`, `app_settings`, `discussion_messages`; `users.role` gains `admin`;
  `users.whatsapp`, `users.approval_status`. Migration: `cron/migrate_v13.php` (CLI only, safe to run twice).
- New endpoints: `/admin/*`, `/approvals*`, `/discussions*`. `/auth/register` returns `{pending, message}` when
  approval is needed. `/me` includes `profile`, `settings` and `is_admin`.

## Version 1.2 (versionCode 2)

### Removed
- WhatsApp verification and SMS/phone OTP sign-in (app screens, API endpoints `/auth/otp/request` and
  `/auth/otp/verify`, `OtpSender.php`, the `whatsapp`/`otp_driver` config and the `otp_codes` table for new installs).
  Sign-in is by email, phone number or roll number plus password.

### New
- Redesigned interface: brand gradient headers, gradient stat cards with counting numbers, colourful icon bubbles,
  card-based sections, animated logo, skeleton loading, and animated screen and tab transitions.
- Swipeable tabs with an animated pill indicator: Library (Books / Videos), Tasks (Homework / Tests & MCQs),
  Content (Syllabus / Books / Videos) and a new Progress tab layout (Overview / History).
- **Sync button** on every main tab header and in More → "Sync now": refreshes the profile, batches and every open
  screen, restarts queued uploads and submissions, pushes video progress and checks for new notices.

### Fixed
- **Sync after logout**: signing in again (same or different account) now reloads batches and data; cached data is
  stored per account and never shown to another user; background uploads/submissions belong to the account that
  queued them and resume when that account signs in; video progress is sent before logout; screens start fresh for
  every session; background jobs finishing after logout no longer show "session ended" or sign the user back in.
- **Login keyboard**: the keyboard no longer covers the fields and the Sign in button (keyboard padding for every
  screen, scrollable login card, Next/Done keyboard actions).
- **Crash on About & credits**: the logo used an XML shape drawable that Compose cannot load; it is now drawn in Compose.
- **Screen sizes**: layouts scale on narrow phones / large "Display size" (under 360 dp), very large font settings are
  capped at 130 %, statistics wrap into a grid and shrink to fit, and content keeps a readable width on tablets.

## Version 1.0 (versionCode 1)
- First release.
