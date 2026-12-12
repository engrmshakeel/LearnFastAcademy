# Learn Fast Academy (Version 1.2) — Architecture

Home-tuition companion app. Students attend in-person classes at the teacher's home; the app
carries everything around those classes: books & notes, video lessons, assignments, tests,
scoreboards, leaderboards, improvement tracking, attendance, fees and tuition notices.

```
┌────────────────────────── Android app (Kotlin, Compose M3) ──────────────────────────┐
│ ui/        Screens + ViewModels (MVVM, StateFlow, Hilt)                              │
│ domain/    Pure Kotlin models (@Serializable), use cases (ResultsPdfReport)          │
│ data/      Retrofit API · Room (offline cache, queues, bookmarks) · WorkManager      │
│ core/      Errors, auth interceptor/refresh, Keystore token store, settings, utils   │
└───────────────▲──────────────────────────────────────────────────────────────────────┘
                │ HTTPS, JSON (snake_case), Bearer JWT, chunked uploads, Range streaming
┌───────────────┴──────────── learnfastacademy.site (shared web hosting) ──────────────┐
│ public_html/api/index.php → src/ (PHP 8, PDO, no framework/Composer)                 │
│ MySQL/MariaDB (schema.sql) · storage/ (files outside public_html, never web-served)  │
└──────────────────────────────────────────────────────────────────────────────────────┘
```

## 1. Database / entity schema (`backend/database/schema.sql`)

| Area | Tables | Notes |
|---|---|---|
| Users & roles | `users`, `refresh_tokens`, `rate_limits` | `role` = teacher/student. Login by email, phone (`+92…`) or roll no. Refresh tokens stored as SHA-256, rotated on every use. `handle` + `show_full_name` drive leaderboard privacy. |
| Tuition batches | `batches`, `batch_students` | A batch = a class group (grade, time slot, days, monthly fee). Students can be in several batches. |
| Syllabus | `subjects`, `chapters`, `topic_tags`, `chapter_tags` | Batch → Subject → Chapter (ordered by `seq` = lesson sequence) + topic tags. |
| Classes | `class_sessions`, `attendance` | One row per in-person class (date, time, topic, chapter, notes); attendance present/absent/late/excused per student. |
| Files | `files`, `upload_sessions` | Every binary (PDF, video, photo) is a `files` row; bytes live in `storage/<purpose>/YYYY/MM/`. `upload_sessions` tracks 8 MB chunked, resumable uploads (`received_mask`). |
| Library | `materials`, `citations` | `materials` = book/note/pdf. `citations` is polymorphic (`owner_type` material/video/assignment/question): book title, author, publisher, chapter label, page, optional `material_id` (opens in-app PDF at the page) and `video_id`+`timestamp_sec`. |
| Video lessons | `videos`, `video_markers`, `video_progress` | Chapter markers; per-student resume position & completion. Offline downloads are tracked on the device (Room). |
| Assignments | `assignments`, `submissions`, `submission_files` | One submission per student (UNIQUE). Status *Pending* is derived (no row), *Submitted/Late* set on submit, *Reviewed* after marks/feedback. |
| Question banks & tests | `tests`, `questions`, `attempts`, `attempt_answers` | MCQ (`options_json`, `correct_index`) and short answer (`correct_text`, `|`-separated accepted answers). Tests: timer, negative marking, pass %, availability window, shuffle, answer reveal. One attempt per student (UNIQUE) with server `deadline_at`. |
| Notices | `notices`, `fee_records` | Categories: schedule, holiday, reschedule, test, homework, fee, general; optional event date, pin. Fee status due/paid/waived per month. |
| Doubt corner | `doubts`, `doubt_replies` | Per-chapter Q&A threads. |

### Scoring, history and leaderboard calculations
* **Grading** (`AttemptController::submit`): MCQ correct = +marks, wrong = −`negative_marks` if negative
  marking is on, skipped = 0. Short answers compare case/space-insensitively against each accepted
  answer. Score is floored at 0. The server enforces `deadline_at` (+30 s grace); late answers are ignored
  and the attempt is flagged `auto_submitted`.
* **XP** per attempt = `round(percent)` + 10 if passed + 15 if ≥ 90 % + 5 if nothing skipped.
* **Rank in test**: recomputed on every submission, ordered by score desc then time taken asc
  (`attempts.rank_in_test`).
* **Leaderboard** (`StatsController::ranked`): scope = batch / subject / single test; metric = XP
  points (default), average %, or accuracy (correct ÷ attempted). Competition ranking (1, 2, 2, 4).
  Only students with ≥ 1 submitted test appear. Display name respects privacy: full name, else
  nickname (`handle`), else “Roll #…”. The caller's own row is flagged `is_me`.
* **Improvement**: score progression over time, accuracy by subject and by chapter (question chapter, falling back to the
  test's chapter), weak chapters (< 60 % over at least 3 answered questions) with links to that chapter's PDFs, videos and the cited
  book pages of the questions the student got wrong, plus the most-missed topic tags.
* **Teacher insights**: class overview, struggling students (avg < 50 % or declining over the last 3
  tests), most-missed questions, lowest-accuracy chapters.

## 2. Backend API
See [API.md](API.md) for every endpoint. Conventions:
* Base URL `https://learnfastacademy.site/api/` (one build constant in the app: `LFA_API_BASE_URL`).
* JSON bodies/responses in snake_case; times are `YYYY-MM-DD HH:MM:SS` Asia/Karachi.
* Errors: `{"error":{"code","message","fields"?}}` with 400/401/403/404/409/413/415/422/429/500.
* Auth: `Authorization: Bearer <JWT>` (1 h). `POST /auth/refresh` rotates the refresh token (60 days).
* Media: `GET /files/{id}/content` supports `Range` (206) for streaming/resume; `GET /files/{id}/url`
  returns a short-lived signed `?st=` URL so ExoPlayer/PdfRenderer need no headers.

## 3. Android navigation graph (`ui/navigation`)

```
Signed out:  LoginRoute ──► RegisterRoute
             CreditsRoute (reachable from login)

Signed in:   MainRoute (bottom bar / nav rail by role)
  Student tabs: Home · Library · Tasks (assignments + tests) · Progress · More
  Teacher tabs: Home · Content · Tasks · Students · More

  Library/Content ─► PdfViewerRoute(materialId, page) · VideoPlayerRoute(videoId, startSec)
                   ─► MaterialEditorRoute · VideoUploadRoute · UploadsRoute · DownloadsRoute
                   ─► BatchDetailRoute ─► ChapterRoute ─► DoubtsRoute ─► DoubtThreadRoute
  Teacher students ─► StudentsRoute · SessionsRoute ─► AttendanceRoute · FeesRoute
                   ─► ScoreboardRoute · ImprovementRoute · InsightsRoute
  Assignments ─► AssignmentDetailRoute ─► CameraCaptureRoute (returns page paths)
              ─► AssignmentEditorRoute · SubmissionsRoute ─► SubmissionReviewRoute
  Tests ─► TestEditorRoute ─► ImportQuestionsRoute · TestResultsRoute
        ─► ExamRoute ─► AttemptReviewRoute ─► LeaderboardRoute(testId)
  Progress ─► ImprovementRoute · LeaderboardRoute · AttemptReviewRoute
  More ─► NoticesRoute · MyAttendanceRoute · MyFeesRoute · SettingsRoute · CreditsRoute
  Any citation chip ─► PdfViewerRoute(page) or VideoPlayerRoute(timestamp)
```
Routes are type-safe `@Serializable` classes (Navigation 2.8).

## 4. Folder structure

```
LearnFastAcademy/
├── backend/
│   ├── config/config.sample.php      # copy → config.php on the server (never commit secrets)
│   ├── cron/cleanup.php              # daily housekeeping (CLI only, run by hosting cron)
│   ├── database/schema.sql
│   ├── public_html/                  # contents go into the hosting public_html
│   │   ├── .htaccess                 # force HTTPS, deny dotfiles
│   │   └── api/{.htaccess,index.php} # front controller
│   ├── src/                          # LFA\* classes (outside public_html)
│   │   ├── App.php Router.php Request.php Response.php Db.php Auth.php Jwt.php
│   │   ├── Storage.php V.php RateLimiter.php Citations.php Scope.php QuestionParser.php
│   │   └── Controllers/              # Auth, User, Batch, Session, File, Material, Video,
│   │                                 # Assignment, Test, Attempt, ImportExport, Stats, Notice, Doubt, Meta
│   ├── storage/                      # uploaded files (Require all denied)
│   └── tests/                        # smoke_test.py, capture_fixtures.py, local_router.php
├── android/
│   ├── gradle/libs.versions.toml
│   └── app/src/main/java/site/learnfastacademy/app/
│       ├── core/      config (AppInfo, Credits) · network · storage · util
│       ├── data/      remote (LfaApi) · local (Room) · repository · work (WorkManager)
│       ├── di/        Hilt modules
│       ├── domain/    model · usecase
│       └── ui/        theme · components · navigation · auth · home · academy · library ·
│                      video · assignments · tests · progress · notices · more
└── docs/  ARCHITECTURE.md · API.md · TESTING.md · question-bank-template.csv
```

## 5. Key Android design decisions
* **Offline-first**: list/detail GETs go through `ResponseCache` (network first, Room fallback with a
  "showing saved copy" banner). PDFs and videos can be saved for offline use; exam answers are kept in
  `ExamDraftEntity` and autosaved to the server every ~20 s; assignment photos are queued in
  `PendingSubmissionEntity` and uploaded by `SubmissionWorker` when online.
* **Transfers**: `UploadWorker` (8 MB chunks, resumes from `missing_chunks`), `DownloadWorker`
  (HTTP Range resume into `.part`, SHA-256 verify, Wi-Fi-only preference, free-space check).
* **Errors**: every call returns `Outcome<T>`; `AppError` maps timeouts, no internet, 401/403/404/409/422/429/5xx
  to plain-language messages. A 401 triggers one silent token refresh; a failed refresh logs out.
* **Security**: tokens encrypted with an Android Keystore AES-GCM key; cleartext traffic disabled; exam
  screen uses `FLAG_SECURE`; the answer key never leaves the server until the attempt is submitted.
* **Identity**: `versionName "1.2"`, `versionCode 2`, User-Agent `LearnFastAcademy/1.2 (Android …)`.
  Developer credits live only in `core/config/Credits.kt` and the About & credits screen.
