# CLAUDE.md — Learn Fast Academy: instruction manual for Claude

Read this file first. It describes how the project is built, how it is deployed, and the rules the owner set.
Current release: **version 2.6 (versionCode 16)**, live on **https://learnfastacademy.site** and in the Android app.
Older but still useful detail: `README.md`, `docs/ARCHITECTURE.md`, `docs/API.md`, `docs/TESTING.md`, `CHANGELOG.md`.

---

## 1. Owner's rules (always follow)

1. **Keep the existing app.** Extend and fix it. Never rebuild or replace whole parts without the owner's approval.
2. **Conflicts first.** Before a change that conflicts with existing behaviour, deletes data, or is hard to undo, STOP,
   explain the conflict and the options, and ask. Destructive actions need a typed confirmation in the UI (as class and teacher delete do).
3. **Backups before changes** to the live site. Database migrations are additive only (`CREATE TABLE IF NOT EXISTS`, add columns, never drop).
4. **Free first.** Do not turn on paid services (WhatsApp Cloud API, paid Zoom, paid SMS, …) without the owner's approval.
   WhatsApp to parents uses the free one-tap route (wa.me link); the Cloud API keys are only stored.
5. **Security.**
   - Permissions are checked on the server.
   - Important admin actions are written to the audit log.
   - Never expose secrets: database password, `jwt_secret`, API keys, WhatsApp, Zoom or Google secrets, the JaaS private key, the signing key, or private payment screenshots.
   - Never put credentials in website JavaScript or Android source code.
6. **Never upload or overwrite `public_html/_app/config/config.php` on the live server** (live secrets), and never
   upload `backend/config/config.sample.php` there. Never commit real config files, `.pem`, `.jks` or keys.
7. **Do not log in to the live admin account.** Test on a local database.
8. Deploy to Hostinger only with the owner's Hostinger connector. If it is not available, stop and report.
9. Git: work on a `claude/<topic>` branch; open a pull request only when the owner asks. Do not put model names in commits.
10. Write for the owner in plain language. The contact number shown to users is **0300-4097608**
    (editable by the admin as `academy_phone` / `academy_whatsapp`).

---

## 2. What the project is

A home-tuition academy platform:

- **Students:** classes, books and video lessons (online or offline), homework with camera upload, timed MCQ tests, progress and leaderboard, fees and payments, live classes, notices, News, notifications.
- **Teachers:** manage classes, syllabus, content, tests, attendance and fees (read-only for fees).
- **Admin and co-admins:** approvals, users, teachers, permissions, paid courses, payments, invoices, WhatsApp to parents, News, integrations and API keys, access rules, audit log.

| Part | Tech | Folder |
|---|---|---|
| REST API | PHP 8, MySQL/MariaDB, no framework, no Composer | `backend/src`, `backend/public_html/api/index.php` |
| Website + web app | Plain ES modules, no build step | `backend/public_html` (`/` landing, `/app/*` web app) |
| Android app | Kotlin, Jetpack Compose (Material 3), Hilt, Retrofit + kotlinx.serialization, Room, WorkManager, Media3, Coil 2 | `android/` |
| DB schema | full schema for fresh installs | `backend/database/schema.sql` |
| Upgrades | one-off migration scripts (CLI only) | `backend/cron/migrate_v*.php` |
| Tests | Python API suites, Android contract tests | `backend/tests`, `android/app/src/test` |

---

## 3. Repository map

```
backend/
  src/
    App.php              all routes (one place) — read this to find any endpoint
    Router.php           auth levels: null (public) | 'any' | 'student' | 'teacher' | 'admin' | 'admin:<perm>' | 'teacher:<perm>'
    Auth.php             tokens, effective user (main admin acts as teacher; is_admin = admin or co-admin), studentCode LFA-00042
    Perms.php            permission CATALOG (15: 12 admin + 3 teacher), Perms::require(), main admin always allowed
    Settings.php         on/off access rules (DEFAULTS) + text settings (TEXT_DEFAULTS: phone, WhatsApp, payment accounts…)
    Notify.php           in-app notifications: users(), admins(), batchStudents(), everyone()
    Audit.php            Audit::log(user, action, type, id, details)
    Integrations.php     admin-pasted API keys, AES-256-GCM encrypted (key derived from jwt_secret), masked on read
    Jaas.php             live-class tokens (JaaS / 8x8); keys from Integrations first, then config/jaas.php
    EduNews.php          v2.0 Education updates: feed reader (RSS/Atom, forgiving), English + Urdu keyword categories, default sources
    Storage.php          upload purposes, allowed types and sizes (material, video, payment, news_image, news_video …)
    Db.php, V.php (validation), HttpError.php, Request.php, Response.php, Config.php, Lookups.php, Payments.php …
    Controllers/         one class per area (FeeController, NewsController, TeacherController, WhatsAppController …)
  seo/build_pages.py     public SEO pages + sitemap generator
  public_html/
    api/index.php        API entry
    index.html           landing page; app/index.html web app shell
    assets/js/core.js    VERSION, api helpers, html``, modal, toast, uploadFile, fileUrl
    assets/js/app.js     ROUTES table, sidebar, header(), can(perm)
    assets/js/pages/*.js one module per page (admin, fees, news, teachers, live, people, courses, …)
    assets/css/lfa.css   all styles
    share/               public printable invoice / receipt / report pages (signed links from WhatsApp)
    find-tutor/, become-tutor/   ad landing pages; download/ (APK + latest.json, not in git)
  cron/                  migrate_v13 … migrate_v26 (run once each), cleanup.php, fetch_edu_news.php (PERMANENT cron job every 30 minutes)
  database/schema.sql    current full schema
  config/config.sample.php   template only
  tests/                 smoke_test.py, smoke_v16*.py, smoke_v18.py … smoke_v26.py, local_router.php, capture_fixtures.py
android/
  app/build.gradle.kts   versionCode / versionName, signing from ~/.gradle/gradle.properties (LFA_KEYSTORE…)
  app/src/main/java/site/learnfastacademy/app/
    core/                AppInfo, Credits, network (safeCall, Outcome), storage, util
    data/remote/LfaApi.kt   every API call; data/repository/*; data/work/* (SyncWorker, UpdateDownloadWorker, uploads)
    domain/model/Models.kt  all JSON models (snake_case ↔ camelCase automatically)
    ui/navigation/       Routes.kt, LfaNavHost.kt, MainShell.kt (tabs, red update notice, notification gate, deep links)
    ui/<area>/           screens + view models (admin, news, payment, live/MeetScreen, more/UpdateUi, tests …)
  app/src/test/          ApiContractTest + resources/api/*.json captured from the real backend
docs/                    API.md, ARCHITECTURE.md, TESTING.md, question-bank-template.csv
```

---

## 4. How things work (patterns to copy)

- **New endpoint:**
  1. Add the route in `App.php` with the right auth level.
  2. Write a controller method that validates with `V::check(body, rules)` and throws `HttpError::validation([...])`.
  3. Check fine-grained rights with `Perms::require($r->user, 'perm')`.
  4. Call `Audit::log` for admin actions and `Notify::*` for user-facing events.
- **New permission:** add it to `Perms::CATALOG` (default true). The web and app permission screens read the catalog from the server.
  The test `smoke_v16_2.py` checks the count (currently 15).
- **New access rule (on/off):** add it to `Settings::DEFAULTS`. It is returned in `/me` (`settings`), so add it to:
  - the web list `RULES` and `GROUPS` in `pages/admin.js`;
  - the Android `AccessSettings` model, `RULES`, and `applyLocal` in `ui/admin/AdminScreens.kt`.
- **New text setting:** add it to `Settings::TEXT_DEFAULTS` and its validation in `setText()`. If it is public, expose it in `AdminController::siteConfig()` (`/site/config`).
- **Database change:**
  1. Write a new `backend/cron/migrate_vNN.php` (CLI only, idempotent, additive).
  2. Add the same tables to `schema.sql`.
  3. Add the migration to the local reset script.
  - File purposes are an ENUM: extend it in the migration (see `migrate_v19.php`).
- **Web pages:**
  - Each module imports `../core.js?v=N` and `../app.js?v=N`. **Every import and every `<script>`/`<link>` must use the same `?v=N`.**
    The browser treats a different query string as a different module, and Hostinger's CDN caches plain URLs for 7 days.
    When anything in `public_html/assets` changes, bump N everywhere (currently **v=31**):
    `grep -rl "?v=31" backend/public_html | xargs sed -i 's/?v=31/?v=32/g'`, and set `V` in `backend/seo/build_pages.py`.
  - Escape output by building HTML only with the `html``…`` tag from core.js.
  - Use `?.` on buttons that may be hidden by permissions.
- **Android:**
  - Screens use `ActionViewModel` (`act(message, call, after)`), `Loader`, `StateContent`, `AppTopBar`, `MessageEffect`.
  - API calls go through `safeCall {}`, which returns `Outcome`.
  - Models are `@Serializable` with defaults; the JSON is snake_case.
  - Do not name a property `site` (it clashes with the package name `site.…`).
  - Main tabs use `CollapsingHeaderLayout`.
  - Release builds use R8; keep rules are in `proguard-rules.pro`.
- **In-app updates:**
  - `GET /app/version` reads `public_html/download/latest.json` (`version_name`, `version_code`, `file`, `sha256`, `size`, `notes`).
  - The app checks the SHA-256 and opens Android's installer. The APK must be signed with the academy key.
  - The update dialog shows once per version, then a red notice stays. "Download in background" uses `UpdateDownloadWorker`.
- **Phone notifications:** `SyncWorker` runs every 30 minutes. It shows new inbox items (`/notifications`) and checks for updates.
  A notification tap opens `Notifications.EXTRA_LINK` (for example `/app/news/12`). The `notifications_required` rule turns on the gate screen.
- **Live classes:** JaaS rooms open directly in a WebView (`ui/live/MeetScreen.kt`) with an "Open in browser" fallback.
  The website embeds them with the Jitsi iframe API (`pages/live.js`).
- **Education updates (v2.0):** `cron/fetch_edu_news.php` runs every 30 minutes on Hostinger (v2.3; cron `17,47 * * * *`) and queues headlines in `edu_items` as
  `pending`. **Review is mandatory** (owner's decision): nothing is shown until an admin approves it. Keep only headline,
  short summary, source and link (never copy full articles). Approval sends one in-app notification of kind `edu_updates`,
  which the app must never turn into a phone notification (`SyncWorker` skips it; the API hides it from apps before 2.0).
- **Education clean-up (v2.3):** delete all approved / rejected (`POST /admin/edu-news/clear`, typed DELETE) and the
  automatic clean-up go through `EduNews::remove()`, which records the links in `edu_removed` so they are never collected
  again. Keep period: text setting `edu_keep_approved_days` (`EduNews::KEEP_CHOICES`, 0 = keep). Pinned items always stay.
- **Content library (v2.4):** `ContentController` (`/admin/content`, `academics.manage`). `materials/videos.is_archived` hides an
  item from STUDENTS only — any new query that shows materials or videos to students must add `is_archived = 0`.
- **Menus (v2.4):** web `menuGroups()` in `app.js` (side menu and More page) and the app `MoreTab` use the same groups and order;
  add new links to the right group. "Paid Courses" is called **Freelancing Courses** (owner's decision; academic courses stay inside).
- **Sign-up (v2.6):** two short steps on web (`landing.js`, `wireSteps`/`checkStep`) and app (`RegisterForm`), sent with `short_form: true`.
  Owner's decisions (27 Dec 2026): no area/city, parent, school, date of birth or timing at sign-up — users fill them in under Profile
  ("Complete your profile" card, `Auth::completion`); students' mobile is optional (username sign-in); a popup shows username + password.
  Freelancing Courses only for students who want them (`freelance_interest` 0 hides; NULL = older accounts, shown); academic
  courses always shown. Waiting teachers sign in with every `teacher*`/`admin*` route locked (`Auth::isPendingTeacher`, Router) and may
  take free courses only. Older apps (no `short_form`) keep the old sign-up rules.
- **AdSense (v2.4):** script only in the `<head>` of public pages (home, `build_pages.py` pages, find/become a tutor) plus `ads.txt`.
  Never inside `/app` or `/share`. If Auto ads are switched on later, re-check layout shift (CLS).
- **Student accounts (v2.1):** new students (and every password reset) get a username + temporary password, shown once
  with Copy / WhatsApp (`login_message`). `users.must_change_password` makes `Router` answer 403 `password_change_required`
  except `/me`, `/me/password`, `/auth/logout`, `/lookups`, `/site/config`; apps 1.x/2.0 are exempt by User-Agent.
  Never log a password in the audit log. Student delete removes everything belonging to the student (typed name required).
  `users.show_credits` (main admin, per person) hides About & Credits.
- **SEO / AI search (Dec 2026):** public pages are plain HTML so Google and AI assistants can read them.
  - `backend/seo/build_pages.py` writes `/online-tuition/`, `/home-tuition-karachi/`, `/quran-classes/`, `/freelancing-courses/`,
    `/about/` and `sitemap.xml` (shared layout, JSON-LD, visible FAQ). Edit facts there, re-run, deploy the files.
  - Home page (`index.html`) has its own head tags, JSON-LD (organization, website, app, FAQ) and content section below the sign-in.
  - `robots.txt` (blocks /app/, /api/, /share/, /download/; allows AI crawlers), `llms.txt` (facts for AI assistants),
    `.htaccess` redirects www → apex and /index.html → /. Google Search Console is verified (meta tag in `index.html`).
  - Owner's rules: do NOT change the home hero, `/find-tutor` or `/become-tutor` pages; no phone/WhatsApp number on the
    public pages; address shown is Shahrah-e-Faisal, Karachi; lead visitors to tuition, courses, Find a tutor, Become a tutor.
  - Addresses: the two tutor pages live at `/find-tutor` and `/become-tutor` (no final slash; `/find-tutor/` redirects there,
    `.htaccess` `DirectorySlash Off`); other folders keep the final slash. Sitemap and links use these exact forms.
  - Search Console: keep layout shift (CLS) near 0. Parts filled by script keep their space in CSS (`#authbody:empty`,
    `#card:has(> .skel)`, `#navlogo:empty`, `#herologo:empty`); re-measure after changing those parts.
  - Structured data: no `MobileApplication` (needs ratings) and no `Course` items (need one page per course); courses are an
    `OfferCatalog` on the organization. Never invent reviews, ratings, numbers, prices or areas.
- **Built-in browser (v2.2, Android):** news links open in `ui/browser/BrowserScreen.kt` via `rememberLinkOpener()`
  (`LocalInAppBrowser` is provided by `LfaNavHost`). Use it for any new outside web link a user reads; `opensInApp()` decides
  which links stay in the app (http/https only, not WhatsApp/YouTube/Play/social). Never add a JavaScript bridge or send tokens.
- **Google Play (v2.5):** two editions — `site` (website APK, self-updates) and `play` (Play AAB; Play forbids self-updating
  apps and `REQUEST_INSTALL_PACKAGES`). Never add self-update code paths that run when `BuildConfig.SELF_UPDATE` is false.
  Target the API level Play requires (36 since 2026). Play rules that the code must keep: in-app **Delete my account**
  (`/me/delete`) plus the public `/delete-account/` page; `/privacy/` kept true to what the app collects; discussion room
  report / block / review. Student self-delete anonymises (fees kept without name); never delete fee records there.
  Store listing texts, graphics and form answers: `docs/play-store/`.
  - **Play Console status (22 Dec 2026):** app entry for `site.learnfastacademy.app` (an older unused entry `com.learnfastacademy`
    exists; ignore it). App signing key = the academy key (uploaded with PEPK; certificate SHA-256 75:26:3E:2D…41:67:54), so
    Play and website APKs update each other. Upload key = the same key. Closed test "Alpha" (Pakistan) with 2.5 (15) sent
    for review; then 12+ testers for 14 days, then apply for production. Reviewer sign-in: a student account the owner
    keeps in a class with content (never the admin). Screenshots: `docs/play-store/screenshots` (made by `StoreShotsTest`).
  - **Google Play Billing** (owner-approved; Play edition only): paid courses = one-time Play products (`play_product_id` on the
    course). Never unlock a course from the app's word: `POST /play/purchases` → `PlayBilling::product()` (Google) → `activate()` →
    `consume()`; tokens are stored hashed in `play_purchases` and accepted once. The Play app must not show JazzCash / bank course
    payment or links to pay elsewhere. Google keeps a service fee (15%). Test with `smoke_v25_play.py` and `LFA_PLAY_API`
    pointing at its local stand-in; never set `LFA_PLAY_API` on the live server.
- **WhatsApp to parents:**
  - `POST /admin/whatsapp/prepare` returns `wa_url`, built from the parent's number: `guardian_whatsapp`, else `guardian_phone`.
  - The share pages `/share/?k=&id=&e=&t=` use HMAC-signed links valid for 60 days.

---

## 5. Live server (Hostinger, account `u428219400`)

```
/home/u428219400/domains/learnfastacademy.site/public_html/
  ← contents of backend/public_html (index.html, app/, api/, assets/, share/, download/, find-tutor/, become-tutor/, .htaccess)
  _app/                     private (blocked by .htaccess, returns 403)
    src/     ← backend/src
    cron/    ← backend/cron            (applied migrations are replaced by a stub: <?php exit("Already applied.\n");)
    config/  config.php (LIVE SECRETS — never touch), jaas.php, jaas-private.pem
    storage/ uploaded files
```

Mapping used when deploying: `backend/src/*` → `_app/src/*`, `backend/cron/*` → `_app/cron/*`, `backend/public_html/*` → `public_html/*`.

**Deploy order** (with the Hostinger connector):
1. Back up first. Use a Hostinger backup for big changes. Code can be rolled back from git.
2. Upload new files that nothing uses yet, plus the new migration script.
3. Run the migration once with a temporary cron job:
   `/usr/bin/php /home/u428219400/domains/learnfastacademy.site/public_html/_app/cron/migrate_vNN.php`.
   Read the cron output, delete the cron job, and replace the script with the stub.
4. Upload the changed `src` files (helpers first, `App.php` last).
5. Upload assets (JS/CSS), then HTML last.
   - One PERMANENT cron job runs `_app/cron/fetch_edu_news.php` every 30 minutes (`17,47 * * * *`, since 2.3; do not delete it).
6. Upload the signed APK as `download/LearnFastAcademy-X.Y.apk`, then **`download/latest.json` last** (this triggers the in-app update).
7. Run live checks:
   - `/api/health` returns ok;
   - `/api/app/version` shows the new version;
   - the downloaded APK's SHA-256 matches;
   - `/_app/` and `/download/` return 403;
   - new endpoints return 401 without login.

Uploads use `hosting_files_generate-upload-url` (TUS: POST then PATCH). Its keys expire after about 6 hours. Small text files can go through `hosting_files_upload`.

---

## 6. Local development and tests

```bash
# MariaDB/MySQL: database lfa, user lfa
mysql -e "CREATE DATABASE lfa CHARACTER SET utf8mb4"
mysql lfa < backend/database/schema.sql      # (or an older schema + every cron/migrate_v*.php)
# config: copy backend/config/config.sample.php OUTSIDE the repo, fill db + jwt_secret
LFA_CONFIG=/path/config.php php -S 127.0.0.1:8088 backend/tests/local_router.php   # API at http://127.0.0.1:8088/api
# For the website + web app use a small router that serves public_html, /api → api/index.php, /app/* → app/index.html.
# Set a local admin password: UPDATE users SET password_hash=<password_hash('…')> WHERE role='admin'
for t in smoke_test smoke_v16 smoke_v16_2 smoke_v16_3 smoke_v18 smoke_v19 smoke_v20 smoke_v21 smoke_v22 smoke_v23 smoke_v24 smoke_v25 smoke_v25_play smoke_v26; do
  mysql lfa -e "DELETE FROM rate_limits"   # suites register many users; clear the rate limit between them
  LFA_API=http://127.0.0.1:8088/api LFA_ADMIN_PASSWORD=<local admin password> python3 backend/tests/$t.py
done
# smoke_v25_play needs the API server started with LFA_PLAY_API=http://127.0.0.1:8093 (its stand-in for Google)
```

Notes:
- Run the suites on a **fresh** database, in this order. The local admin signs in with phone `03184097608`.
- The version checks in `smoke_v18` … `smoke_v26` pass only when `download/latest.json` (or the fallback in `MetaController`) has the new version.
- Also check `php -l` on changed files and keep the PHP server log free of warnings.

Android:

```bash
cd android
./gradlew :app:testSiteDebugUnitTest      # contract tests (resources/api/*.json captured from the backend)
./gradlew :app:assembleSiteDebug          # debug APK, no key needed
./gradlew :app:assembleSiteRelease        # website APK (download/ + latest.json), self-updating
./gradlew :app:bundlePlayRelease          # Google Play AAB (no self-updater) — upload in Play Console
# both release tasks need the signing lines in ~/.gradle/gradle.properties
```

Signing lines (on the owner's computer only; the values are in the private keys backup):
`LFA_KEYSTORE=/path/learnfastacademy-release.jks`, `LFA_KEYSTORE_PASSWORD=…`, `LFA_KEY_ALIAS=learnfastacademy`, `LFA_KEY_PASSWORD=…`.
The release certificate's SHA-256 starts `75:26:3E:2D` and ends `41:67:54`. Check it with `apksigner verify --print-certs`.

---

## 7. Release checklist (new version X.Y, code N)

1. `android/app/build.gradle.kts`: set `versionCode = N` and `versionName = "X.Y"`.
2. Add a `Release("X.Y", N, …)` entry in `ui/more/ChangelogScreen.kt`.
3. Web:
   - set `VERSION = 'X.Y'` in `assets/js/core.js`;
   - add a `LOG` entry in `pages/settings.js`;
   - bump every `?v=`.
4. `MetaController::version` fallback: set it to X.Y / N.
5. Add a section to `CHANGELOG.md`.
6. Tests:
   - add `backend/tests/smoke_vXY.py`;
   - update fixtures plus `ApiContractTest`;
   - run all suites and the Android tests.
7. Build the signed APK and AAB.
   - Verify the signer certificate, versionCode and versionName.
   - Compute the SHA-256 and size.
8. Deploy in the order in section 5. `latest.json` goes last.
9. Commit on `claude/vXY` and push. Open a PR to `main` if the owner asks.

---

## 8. Feature history and where to look

| Version | Main features | Key files |
|---|---|---|
| 1.0–1.5 | batches, content, video, tests, attendance, fees, approvals, co-admins, live classes (JaaS), payment screenshots | see README / ARCHITECTURE |
| 1.6 | Paid Courses + Freelancing & Skills, payment accounts, lists, inbox, audit, permissions, invoices and payments with verification | `CourseController`, `Perms`, `FeeController`, `pages/fees.js`, `ui/payment/*` |
| 1.7 | in-app updates, website version, collapsing admin header | `MetaController`, `UpdateRepository`, `UpdateUi.kt`, `CollapsingHeader.kt` |
| 1.8 | WhatsApp to parents + share pages, live-class WebView fix, Integrations (API keys), editable academy WhatsApp | `WhatsAppController`, `share/`, `MeetScreen.kt`, `Integrations.php` |
| 2.0 | Education updates from English + Urdu news feeds, mandatory admin review, sources and blocked words, in-app notification only | `EduNews.php`, `EduNewsController`, `cron/fetch_edu_news.php`, `pages/edunews.js`, `ui/news/EduScreens.kt` |
| 2.1 | student usernames + temporary passwords, forced password change, full student edit/delete, freelancing sign-up, per-person About & Credits, Home Academy News highlight + Education carousel | `UserController`, `Router.php`, `migrate_v21.php`, `pages/people.js`, `ui/academy/StudentDialogs.kt`, `ui/auth/ForcePasswordScreen.kt`, `EduHomeCarousel` |
| 2.6 | 2-step sign-up, teacher sign-up lists, username popup, waiting teachers sign in (tools locked), Complete-your-profile card + My profile, Freelancing Courses by interest | `AuthController::register/suggestUsername`, `Auth::mayUseApp/completion`, `Router.php`, `CourseController::index`, `migrate_v26.php`, `landing.js`, `pages/settings.js`, `ui/auth/AuthScreens.kt`, `ui/more/ProfileScreen.kt`, `PendingTeacherHome` |
| 2.5 | Google Play readiness: Play edition, Android 16, delete my account + deletion page, privacy policy, discussion report/block | `AccountController`, `DiscussionController`, `migrate_v25.php`, `src/play/AndroidManifest.xml`, `ui/discussion/*`, `docs/play-store/` |
| 2.4 | admin content library (edit, archive, delete), 3-step sign-up with date picker, Freelancing Courses name, grouped menus, AdSense | `ContentController`, `migrate_v24.php`, `pages/contentlib.js`, `ui/admin/ContentLibraryScreen.kt`, `landing.js`, `RegisterForm`, `menuGroups()`, `MoreTab` |
| 2.3 | delete all approved / rejected Education updates, keep-period setting, collection every 30 minutes | `EduNewsController::clear`, `EduNews::housekeep/remove`, `migrate_v23.php`, `pages/edunews.js`, `ui/news/EduScreens.kt` |
| 2.2 | built-in browser for news links in the app | `ui/browser/BrowserScreen.kt`, `BrowserRoute`, `BrowserLinksTest` |
| 1.9 | News, phone notifications + required switch, teacher management, archive/delete class, CSV tests in app, update notice once + background download, collapsing headers everywhere | `NewsController`, `TeacherController`, `Notify::everyone`, `ui/news/*`, `NotificationGate.kt`, `UpdateDownloadWorker.kt` |

**Planned, not built yet** (ask before starting):
- financial dashboard (income, expenses, salaries, charts);
- course comments;
- parent progress reports on a schedule;
- WhatsApp Cloud API auto-sending (paid; needs approval);
- Zoom / Google Meet links;
- password reset by email (the SMTP keys can be stored in Integrations).

**Not yet tested on a real phone** (no emulator was available):
- the Play edition, Android 16 behaviour, delete-my-account and report/block in the app (2.5);
- the built-in browser (2.2);
- the in-app update and background download;
- the notification permission gate;
- the live-class WebView;
- the collapsing headers.

---

## 9. Where secrets live (names only — never copy values into code, chat or git)

| Secret | Where |
|---|---|
| DB password, `jwt_secret`, CORS, storage path | live server `public_html/_app/config/config.php` only |
| JaaS App ID / key ID / private key | `_app/config/jaas.php` + `jaas-private.pem`, or Admin → Integrations (encrypted in DB) |
| WhatsApp Cloud, Zoom, Google, SMTP keys | Admin → Integrations (encrypted in `integration_keys`) |
| Android signing key + passwords | owner's private backup `LearnFastAcademy-KEYS-PRIVATE.7z` (never in the repo) |

Changing `jwt_secret` signs everyone out, breaks share links, and makes the saved Integrations keys unreadable. Don't change it.
