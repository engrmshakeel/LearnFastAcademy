# Testing Learn Fast Academy v1.2

## Backend (PHP + MySQL/MariaDB) — local end-to-end smoke test
```bash
# 1. database
mysql -e "CREATE DATABASE lfa CHARACTER SET utf8mb4; CREATE USER 'lfa'@'localhost' IDENTIFIED BY '<local password>'; GRANT ALL ON lfa.* TO 'lfa'@'localhost';"
mysql lfa < backend/database/schema.sql
# 2. config: copy backend/config/config.sample.php somewhere outside the repo, fill db + jwt_secret + teacher_signup_code
# 3. server
LFA_CONFIG=/path/to/config.php php -S 127.0.0.1:8088 backend/tests/local_router.php
# 4. run (creates data — use a fresh database)
LFA_API=http://127.0.0.1:8088/api LFA_TEACHER_CODE=<your code> python3 backend/tests/smoke_test.py
```
The smoke test covers: teacher/student registration and login (email, roll no), role checks (403), bad token (401),
batches, subjects, chapters, class sessions and attendance, PDF upload + Range streaming + signed URLs,
8 MB chunked video upload, assignment photo submission + review, private file access (403 for other students),
test creation, question add/edit, CSV import (dry-run with error preview, then import), publish, two student
attempts (answer key hidden, autosave, submit, idempotent re-submit), ranking, results CSV/JSON export,
scoreboard, history, improvement (weak topics + study links), leaderboard privacy (nickname), insights,
notices, fees, doubts, and refresh-token rotation (re-using an old refresh token → 401).
It has also been run with MySQL 8-style `ONLY_FULL_GROUP_BY` strict mode enabled.

## Android
```bash
cd android
./gradlew :app:testDebugUnitTest   # API contract tests
./gradlew :app:assembleDebug       # debug APK → app/build/outputs/apk/debug/
```
`ApiContractTest` decodes JSON captured from the real backend (`app/src/test/resources/api/*.json`) with the exact
Retrofit `Json` configuration, so any server/app field mismatch fails the build. To refresh the fixtures after a
backend change: run the smoke test on a fresh database, then
`python3 backend/tests/capture_fixtures.py android/app/src/test/resources/api`.

## Manual checklist on a device (mid-range phone, Android 7+)
- Airplane mode: cached lists show "saved copy" banner; offline PDFs/videos open; exam keeps answers; assignment photos queue and upload later.
- Rotate during video playback and PDF reading; fullscreen landscape video.
- Exam: let the timer run out → auto-submit; leave and reopen within the time → resumes.
- Downloads: Wi-Fi-only setting holds downloads on mobile data; pause/resume/cancel; low-storage message.
