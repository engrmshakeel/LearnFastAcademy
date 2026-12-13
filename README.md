# Learn Fast Academy (Version 1.9)

> **Start with [CLAUDE.md](CLAUDE.md)** — the up-to-date guide to the project, the live server layout, the release steps and the rules.
> Sections below date from earlier versions; where they differ, CLAUDE.md is right.

Android app + PHP/MySQL backend for a home-tuition academy running on **learnfastacademy.site**.
Teachers manage batches, syllabus, books & notes (PDF), video lessons, assignments, MCQ tests,
attendance, fees and notices. Students read, watch (online or offline), submit work with the camera,
take timed tests and follow their scoreboard, leaderboard rank and improvement dashboard.

* `android/` – Kotlin, Jetpack Compose (Material 3), Clean Architecture MVVM, Hilt, Room, Retrofit, Media3, CameraX, WorkManager
* `backend/` – PHP 8 + MySQL/MariaDB REST API for ordinary shared hosting (no Composer and no framework needed)
* `docs/` – [ARCHITECTURE.md](docs/ARCHITECTURE.md) (schema, ranking maths, navigation, folders), [API.md](docs/API.md), [TESTING.md](docs/TESTING.md), [question-bank-template.csv](docs/question-bank-template.csv)

App identity: name **Learn Fast Academy**, `versionName "1.9"`, `versionCode 9`, package `site.learnfastacademy.app`,
API base URL `https://learnfastacademy.site/api/` (change it in one place: `android/gradle.properties` → `LFA_API_BASE_URL`).

---

## 1. Deploy the backend to learnfastacademy.site

Your hosting account normally has a folder like `domains/learnfastacademy.site/` with `public_html/` inside it.
Only `public_html` is visible on the web; the code, config and uploaded files sit **next to it**, out of reach.

```
domains/learnfastacademy.site/
├── public_html/            ← contents of backend/public_html (.htaccess, api/)
├── src/                    ← backend/src
├── config/config.php       ← made from backend/config/config.sample.php (on the server only)
└── storage/                ← backend/storage (uploads; keep its .htaccess)
```

1. **SSL**: enable the free SSL certificate for the domain in the hosting panel (the API forces HTTPS).
2. **PHP**: select PHP 8.1 or newer, with `pdo_mysql`, `fileinfo`, `mbstring`, `openssl` enabled.
3. **Database**: create a MySQL database and user in the hosting panel, then import
   `backend/database/schema.sql` with phpMyAdmin (Import tab).
4. **Upload files** (File Manager or SFTP) into the layout above. Do not upload `backend/tests/`.
5. **Config**: copy `config/config.sample.php` to `config/config.php` **on the server** and set:
   * `db.dsn` (`mysql:host=localhost;dbname=<db name>;charset=utf8mb4`), `db.user`, `db.pass`
   * `jwt_secret` – a long random string (e.g. output of `php -r "echo bin2hex(random_bytes(32));"`)
   * `teacher_signup_code` – a private code only the teacher knows (needed to register the teacher account)
   Never put this file in Git or share it.
6. **Permissions**: `storage/` must be writable by PHP (755 for folders is usually enough on shared hosting).
7. **Check**: open `https://learnfastacademy.site/api/health` → `{"status":"ok","db":true,…}`.
8. **First login**: in the app choose *Create account*, enter your details and the teacher code. Then add
   batches and students from the app (students receive a temporary password you hand to them).

**Live deployment (done 11 Dec 2026):** learnfastacademy.site runs on the Hostinger Business plan `u428219400`,
database `u428219400_lfa`. Because files can only be uploaded into `public_html` there, the private code uses the
supported fallback layout `public_html/_app/{src,config,storage,database}`; `_app` is blocked from the web by
`public_html/.htaccess` and its own `.htaccess` files (all return 403). `api/index.php` picks whichever layout exists.
To update code later, upload only the changed files (e.g. `_app/src/...`) with the hPanel File Manager.
Do not use a full-site archive deploy: it can replace the whole folder, including the server's `_app/config/config.php`
and every uploaded book, video and submission in `_app/storage`.

**Daily cleanup:** `backend/cron/cleanup.php` (CLI only) deletes old rate-limit
counters, expired or long-revoked refresh tokens and abandoned chunked uploads (database rows and their
`storage/tmp` parts). It never touches real uploaded files. On the live site it lives in `_app/cron/` and runs
from a Hostinger cron job (hPanel → Advanced → Cron Jobs) every day at `17 22 * * *` (server time):
`/usr/bin/php /home/u428219400/domains/learnfastacademy.site/public_html/_app/cron/cleanup.php`.
Each run prints one summary line, visible in hPanel's cron output.

Large videos upload in 8 MB chunks, so the default PHP upload limits are enough (`public_html/api/.user.ini`
sets 16 MB as a margin). Disk space on the hosting plan is the real limit for video storage.

### Upgrading an existing server to 1.3
Upload the changed files under `backend/src` and `backend/cron/migrate_v13.php`, then run once:
`php _app/cron/migrate_v13.php` (CLI only, safe to repeat). It adds the new tables/columns, default access
rules and the admin account (mobile 03184097608). Change the admin password after the first sign-in
(More → Settings → Change password).

### Upgrading an existing server to 1.4
Upload the changed files under `backend/src`, `backend/cron/migrate_v14.php` and the web files
(`public_html/index.html`, `find-tutor/`, `become-tutor/`, `assets/`), then run once:
`php _app/cron/migrate_v14.php` (CLI only, safe to repeat). It adds `users.extended_access`, the `live_classes`,
`live_class_joins`, `leads`, `course_enrollments` and `student_subject_teachers` tables, the paid-course columns,
`subjects.teacher_id` (filled with the class creator where that is a teacher) and the new access rules, and approves
students who were waiting for sign-up approval (students now sign in at once and ask to join classes).
After upgrading, set each subject's usual teacher (Content → Teacher) so teachers see their classes and students. Optional: set `live_class_server` in the server
config to use your own Jitsi server (default `https://meet.jit.si`).

TikTok ads: use `https://learnfastacademy.site/find-tutor/?utm_source=tiktok&utm_campaign=NAME` and
`https://learnfastacademy.site/become-tutor/?utm_source=tiktok&utm_campaign=NAME`. Paste the Pixel ID in
Admin → Access on the website; nothing is sent to TikTok until it is set. Leads appear in Admin → Leads.

Paid courses: set your JazzCash / Easypaisa / bank details in Admin → Access rules → Paid courses, create a course in
Paid courses, add its lessons, publish it, and approve payments in Admin → Enrolments.

### Upgrading an existing server to 1.5
Upload the changed files under `backend/src`, `backend/cron/migrate_v15.php` and the web files (`public_html/index.html`,
`app/index.html`, `find-tutor/`, `become-tutor/`, `assets/`), then run once: `php _app/cron/migrate_v15.php` (CLI only,
safe to repeat). It adds the `payment` file type, the screenshot columns on `course_enrollments`, the `teacher_access`
and `teacher_requests` tables, and gives every subject without a teacher its class creator.

**Live classes inside the app (JaaS):** create a free account at jaas.8x8.vc, add an API key (RS256) and download its
private key. On the server create `_app/config/jaas.php` next to `config.php` (never in git):

```php
<?php return [
  'jaas_app_id' => 'vpaas-magic-cookie-…',
  'jaas_key_id' => 'vpaas-magic-cookie-…/abc123',
  'jaas_private_key' => file_get_contents(__DIR__ . '/jaas-private.pem'),
];
```

and upload the private key as `_app/config/jaas-private.pem`. Without these keys live classes open in the browser as in 1.4.


### Upgrading an existing server to 1.6 (stage 1)
Upload the changed files under `backend/src`, `backend/cron/migrate_v16.php` and the web files (`index.html`, `app/index.html`,
`assets/`), then run once: `php _app/cron/migrate_v16.php` (CLI only, safe to repeat, additive only). It adds `users.username`, the new
sign-up profile fields, the admin-managed `lookups` lists (class levels, subjects, course types, freelancing categories, teacher skills),
`batches.course_type_id` / `category_id` / `duration_text`, the `audit_log` and `notifications` tables, and widens
`app_settings.value` to TEXT. The JazzCash / Bank Al Habib accounts default to the academy's details and can be changed in
Admin → Access rules → Payment accounts. Teachers now see fees read-only; deleting a class needs the admin and the class name.

### Upgrading to 1.6 stage 2 (permissions)
Upload the changed `backend/src` files, `backend/cron/migrate_v16_2.php` and the web assets (now `?v=17`), then run once:
`php _app/cron/migrate_v16_2.php`. It only creates `user_permissions`; everyone keeps today's access until the main admin switches
something off on a teacher's page (Admin → user → Permissions).

### Upgrading to 1.6 stage 3 (invoices and fee payments)
Upload the changed `backend/src` files, `backend/cron/migrate_v16_3.php` and the web assets (now `?v=18`), then run once:
`php _app/cron/migrate_v16_3.php`. It adds the invoice columns to `fee_records` (numbering existing records and setting
`paid_amount` on those already paid) and creates the `payments` table. Then use Admin → Fee records → Generate invoices.

### Publishing a new Android version (1.7+)
1. Raise `versionCode` / `versionName` in `android/app/build.gradle.kts` and build the signed APK
   (`./gradlew :app:assembleRelease` with the `LFA_KEYSTORE…` lines in `~/.gradle/gradle.properties`).
2. Upload it to `public_html/download/LearnFastAcademy-<version>.apk` (a new file name each time, so the CDN never serves an old copy).
3. Upload `public_html/download/latest.json`:
   `{"version_name":"1.7","version_code":7,"file":"LearnFastAcademy-1.7.apk","sha256":"<sha256sum of the APK>","size":<bytes>,"notes":["…"]}`.
   Phones see the update at once (More → Check for updates, or when the app opens); the website's download link follows it.

`backend/public_html` also holds the website:

| Path | What it is |
|---|---|
| `index.html` | Landing page with sign in / sign up |
| `app/index.html` + `app/.htaccess` | The web app; every `/app/...` URL opens it |
| `assets/css/lfa.css` | Design system (same colours as the Android app, light and dark) |
| `assets/js/core.js`, `app.js`, `landing.js`, `pages/*.js` | API client, router and screens (ES modules, no build step) |
| `manifest.webmanifest`, `assets/img/icon.svg` | Install-to-home-screen icon |

Upload these files next to `api/` and the site works. When you change a JS or CSS file, bump `?v=13` in all imports
and in both `index.html` files so browsers load the new copy.

## 2. Build the Android app

Requirements: JDK 17, Android SDK 35.
```bash
cd android
./gradlew :app:assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
```
Release (Play Store / sideload) – create a keystore once, then put these in `~/.gradle/gradle.properties`
(not in the project):
```
LFA_KEYSTORE=/path/to/learnfastacademy.jks
LFA_KEYSTORE_PASSWORD=…
LFA_KEY_ALIAS=…
LFA_KEY_PASSWORD=…
```
```bash
./gradlew :app:assembleRelease      # or :app:bundleRelease for an .aab
```

## 3. Tests
See [docs/TESTING.md](docs/TESTING.md): a full end-to-end API smoke test against a local database and Android
API-contract unit tests built from real server responses.

## Credits
Learn Fast Academy (Version 1.4) — learnfastacademy.site
Design and Coded By: Muhammad Shakeel (contact details on the in-app *About & credits* screen).
