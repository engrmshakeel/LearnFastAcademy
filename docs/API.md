# Learn Fast Academy v1.2 — REST API

Base URL: `https://learnfastacademy.site/api` · JSON (snake_case) · `Authorization: Bearer <access_token>`

Auth column: **public** = no token, **any** = any signed-in user, **teacher** / **student** = that role only. Students are further limited to their own batches and their own records.

Errors always look like `{"error": {"code": "validation_failed", "message": "…", "fields": {"title": "This field is required."}}}`.
Status codes: 400 bad JSON · 401 not signed in / token expired · 403 role or batch not allowed · 404 · 409 conflict (duplicate, test closed, already submitted) · 413 too large · 415 file type · 422 validation · 429 rate limited (`Retry-After`) · 500.


## Meta

| Method | Path | Auth | Purpose |
|---|---|---|---|
| GET | `/health` | public | Liveness + DB check |
| GET | `/app/version` | public | Latest app version / minimum supported (force-update check) |

## Auth

| Method | Path | Auth | Purpose |
|---|---|---|---|
| POST | `/auth/register` | public | Sign up (students freely; teachers with `role=teacher` + `teacher_code`) |
| POST | `/auth/login` | public | `{identifier: email|phone|roll_no, password}` → tokens + user |
| POST | `/auth/refresh` | public | `{refresh_token}` → new token pair (old one revoked) |
| POST | `/auth/logout` | public | Revoke a refresh token |
| GET | `/me` | any | Current user + batch ids |
| PATCH | `/me` | any | Name, leaderboard `handle`, `show_full_name`, avatar |
| POST | `/me/password` | any | `{current_password, new_password}` |

## User

| Method | Path | Auth | Purpose |
|---|---|---|---|
| GET | `/students` | teacher | List (filters: `batch_id`, `subject_id`, `chapter_id`, `q`, `page`) |
| POST | `/students` | teacher | Create |
| PATCH | `/students/{id}` | teacher | Partial update |
| DELETE | `/students/{id}` | teacher | Deactivate student (keeps history) |
| POST | `/students/{id}/reset-password` | teacher | New temporary password (returned once) |

## Batch

| Method | Path | Auth | Purpose |
|---|---|---|---|
| GET | `/batches` | any | List (filters: `batch_id`, `subject_id`, `chapter_id`, `q`, `page`) |
| POST | `/batches` | teacher | Create |
| GET | `/batches/{id}` | any | Detail |
| PATCH | `/batches/{id}` | teacher | Partial update |
| DELETE | `/batches/{id}` | teacher | Delete |
| GET | `/batches/{id}/students` | teacher | Students in batch |
| POST | `/batches/{id}/students` | teacher | `{student_ids:[…]}` |
| DELETE | `/batches/{id}/students/{studentId}` | teacher | Remove from batch |
| GET | `/batches/{id}/subjects` | any | Subjects of a batch |
| POST | `/batches/{id}/subjects` | teacher | Add subject |
| PATCH | `/subjects/{id}` | teacher | Edit subject |
| DELETE | `/subjects/{id}` | teacher | Delete subject |
| GET | `/subjects/{id}/chapters` | any | Chapters (lesson order) + tags |
| POST | `/subjects/{id}/chapters` | teacher | Add chapter `{title, seq, tags[]}` |
| PATCH | `/chapters/{id}` | teacher | Edit chapter |
| DELETE | `/chapters/{id}` | teacher | Delete chapter |
| GET | `/chapters/{id}/content` | any | Everything for one chapter (PDFs, videos, assignments, tests) |

## Session

| Method | Path | Auth | Purpose |
|---|---|---|---|
| GET | `/batches/{id}/sessions` | any | List (filters: `batch_id`, `subject_id`, `chapter_id`, `q`, `page`) |
| POST | `/batches/{id}/sessions` | teacher | Create |
| PATCH | `/sessions/{id}` | teacher | Partial update |
| DELETE | `/sessions/{id}` | teacher | Delete |
| GET | `/sessions/{id}/attendance` | teacher | Roster with marks for a class |
| PUT | `/sessions/{id}/attendance` | teacher | `{records:[{student_id,status}]}` |
| GET | `/me/attendance` | student | Student: own attendance + summary |

## File

| Method | Path | Auth | Purpose |
|---|---|---|---|
| POST | `/files` | any | Multipart upload ≤ 25–200 MB (`purpose`, `file`) |
| POST | `/uploads` | any | Start resumable upload `{purpose, file_name, mime, total_bytes, sha256?}` |
| GET | `/uploads/{id}` | any | Upload status + `missing_chunks` |
| PUT | `/uploads/{id}/chunks/{index}` | any | Raw bytes of chunk *index* (8 MB) |
| POST | `/uploads/{id}/complete` | any | Assemble, verify, return file row |
| DELETE | `/uploads/{id}` | any | Cancel upload |
| GET | `/files/{id}` | any | File metadata |
| GET | `/files/{id}/url` | any | Short-lived `?st=` URL for streaming/PDF |
| GET | `/files/{id}/content` | public | Download/stream (Range → 206). Bearer or `?st=` token |

## Material

| Method | Path | Auth | Purpose |
|---|---|---|---|
| GET | `/materials` | any | List (filters: `batch_id`, `subject_id`, `chapter_id`, `q`, `page`) |
| POST | `/materials` | teacher | Create |
| GET | `/materials/{id}` | any | Detail |
| PATCH | `/materials/{id}` | teacher | Partial update |
| DELETE | `/materials/{id}` | teacher | Delete |

## Video

| Method | Path | Auth | Purpose |
|---|---|---|---|
| GET | `/videos` | any | List (filters: `batch_id`, `subject_id`, `chapter_id`, `q`, `page`) |
| POST | `/videos` | teacher | Create |
| GET | `/videos/{id}` | any | Detail |
| PATCH | `/videos/{id}` | teacher | Partial update |
| DELETE | `/videos/{id}` | teacher | Delete |
| PUT | `/videos/{id}/progress` | any | Video resume `{position_sec, completed}` |

## Assignment

| Method | Path | Auth | Purpose |
|---|---|---|---|
| GET | `/assignments` | any | List (filters: `batch_id`, `subject_id`, `chapter_id`, `q`, `page`) |
| POST | `/assignments` | teacher | Create |
| GET | `/assignments/{id}` | any | Detail |
| PATCH | `/assignments/{id}` | teacher | Partial update |
| DELETE | `/assignments/{id}` | teacher | Delete |
| GET | `/assignments/{id}/submissions` | teacher | Per-student status table (Pending/Submitted/Late/Reviewed) |
| PUT | `/assignments/{id}/submission` | student | Student: `{file_ids:[…], note}` |
| GET | `/submissions/{id}` | any | Submission with pages |
| POST | `/submissions/{id}/review` | teacher | `{marks, grade, feedback}` |

## Test

| Method | Path | Auth | Purpose |
|---|---|---|---|
| GET | `/tests` | any | List (filters: `batch_id`, `subject_id`, `chapter_id`, `q`, `page`) |
| POST | `/tests` | teacher | Create |
| GET | `/tests/{id}` | any | Detail |
| PATCH | `/tests/{id}` | teacher | Partial update |
| DELETE | `/tests/{id}` | teacher | Delete |
| GET | `/tests/{id}/questions` | teacher | Teacher: question bank with answer key |
| POST | `/tests/{id}/questions` | teacher | Add MCQ / short answer (+ citations) |
| PATCH | `/questions/{id}` | teacher | Edit question |
| DELETE | `/questions/{id}` | teacher | Delete question |

## ImportExport

| Method | Path | Auth | Purpose |
|---|---|---|---|
| POST | `/tests/{id}/import` | teacher | `{format: csv|json, content, mode: append|replace, dry_run}` → validation report |
| GET | `/tests/{id}/export` | teacher | `?format=csv|json&answers=0|1` |
| GET | `/tests/{id}/results/export` | teacher | Results CSV |

## Test

| Method | Path | Auth | Purpose |
|---|---|---|---|
| GET | `/tests/{id}/results` | teacher | Ranked attempts + not-attempted list |

## Attempt

| Method | Path | Auth | Purpose |
|---|---|---|---|
| POST | `/tests/{id}/attempts` | student | Start/resume attempt → questions without answers + `remaining_sec` |
| PUT | `/attempts/{id}/answers` | student | Autosave `{answers:[…]}` |
| POST | `/attempts/{id}/submit` | student | Final submit (idempotent) → graded result |
| GET | `/attempts/{id}` | any | Result + per-question review (answers shown if test allows) |

## Stats

| Method | Path | Auth | Purpose |
|---|---|---|---|
| GET | `/students/{id}/scoreboard` | any | Totals, batch ranks, rank trend |
| GET | `/students/{id}/history` | any | All submitted attempts |
| GET | `/students/{id}/improvement` | any | Progression, subject/chapter accuracy, weak topics with study links |
| GET | `/leaderboard` | any | `?scope=batch|subject|test&batch_id&subject_id&test_id&metric=points|score|accuracy` |
| GET | `/batches/{id}/insights` | teacher | Teacher analytics for a batch |

## Notice

| Method | Path | Auth | Purpose |
|---|---|---|---|
| GET | `/notices` | any | Notices for my batches (`?since=` for polling, `?category=`) |
| POST | `/notices` | teacher | Create |
| PATCH | `/notices/{id}` | teacher | Partial update |
| DELETE | `/notices/{id}` | teacher | Delete |
| GET | `/fees` | any | Student: own fees. Teacher: `?batch_id&period=YYYY-MM` roster |
| PUT | `/fees` | teacher | `{batch_id, student_id, period, amount, status}` |

## Doubt

| Method | Path | Auth | Purpose |
|---|---|---|---|
| GET | `/chapters/{id}/doubts` | any | Doubts for a chapter |
| POST | `/chapters/{id}/doubts` | any | Create |
| GET | `/doubts/{id}` | any | Detail |
| POST | `/doubts/{id}/replies` | any | Add reply |
| PATCH | `/doubts/{id}` | any | `{is_resolved}` |
| DELETE | `/doubts/{id}` | any | Delete |

## Upload limits

| purpose | types | max |
|---|---|---|
| material | PDF | 200 MB |
| video | MP4, MOV, MKV, WebM, 3GP | 2 GB (chunked) |
| thumbnail, avatar | JPEG/PNG/WebP | 5 MB |
| assignment_prompt | PDF, images | 50 MB |
| submission | PDF, JPEG/PNG/WebP/HEIC | 25 MB per page |
| import | CSV / JSON | 10 MB |

File type is checked from the bytes (finfo), not the extension. Files are stored outside `public_html` and only served through `/files/{id}/content` after a permission check.

## Rate limits

login 20 / 5 min / IP · register 10 / h / IP.

## Question bank CSV

See `docs/question-bank-template.csv`. Columns: `type` (mcq|short), `question`, `option_a`…`option_f`, `correct` (letter A–F for MCQ, accepted answers separated by `|` for short), `marks`, `explanation`, `topic`, `book_title`, `page`. JSON: a list (or `{"questions": [...]}`) of objects with `type`, `question`, `options[]`, `correct`, `marks`, `explanation`, `topic`, `citation{book_title,page}`.


## v1.3 additions

| Method | Path | Who | Notes |
|---|---|---|---|
| POST | /auth/register | public | `role` student/teacher; common: name, phone*, whatsapp, email, password*, subjects*, preferred_timing*, area. Student: class_level*, guardian_phone*, parent_name. Teacher: qualification*, experience_years, bio, teacher_code. Answers tokens, or `{pending:true, message}` |
| GET | /admin/summary | admin | counts + current settings |
| GET | /admin/users?role=&status=&q= | admin | status: approved/pending/rejected/inactive |
| GET, PATCH | /admin/users/{id} | admin | PATCH is_active, role (teacher/student), name, roll_no |
| POST | /admin/users/{id}/reset-password | admin | `{temporary_password}` |
| GET, PUT | /admin/settings | admin | booleans: student_signup_enabled, teacher_signup_enabled, student_approval_required, teacher_approval_required, students_access_enabled, discussion_enabled, discussion_students_can_post |
| GET | /approvals | teacher/admin | teachers see students only |
| POST | /approvals/{id}/approve, /approvals/{id}/reject | teacher/admin | only admin decides teachers |
| GET | /discussions?batch_id=&after_id=&before_id= | batch members | `{can_post, messages}` (60 per page) |
| POST | /discussions | batch members | `{batch_id, body, reply_to?}`; 20/min |
| DELETE | /discussions/{id} | author or teacher | |
| POST | /discussions/{id}/pin | teacher | toggles |

Sign-in errors (403): `approval_pending`, `approval_rejected`, `access_paused`.

## v1.4 additions

"Admin" below means the main admin or a co-admin (a teacher with `extended_access`). `/me` now also returns
`is_admin`, `is_main_admin` and `extended_access`.

| Method | Path | Who | Notes |
|---|---|---|---|
| PATCH | /admin/users/{id} | main admin | `extended_access` true/false (teachers only). Co-admins cannot change the admin account, other co-admins or themselves (403) |
| GET, PUT | /admin/settings | admin | new booleans: teacher_contact_visible, live_classes_enabled, lead_forms_enabled |
| GET, PUT | /admin/site-settings | admin | `{tiktok_pixel_id}` (8–32 letters/digits, empty to turn off) |
| GET | /site/config | public | `{tiktok_pixel_id or null, lead_forms_enabled, student_signup_enabled, teacher_signup_enabled}` |
| GET | /me/teachers | student | `{contact_visible, teachers:[{id, name, batches, qualification, subjects, experience_years, phone, whatsapp, email}]}`; contact fields are null when the rule is off |
| POST | /leads | public | `kind` find_tutor/become_tutor; name*, phone*, city*, subjects*, class_level* (find) or qualification* (become); optional area, mode, preferred_timing, budget, experience_years, message, utm_*, ttclid, landing_path. Honeypot `website`; 6 per 10 min per IP |
| GET | /admin/leads?kind=&status=&q= | admin | newest "new" first |
| GET | /admin/leads/export | admin | CSV |
| PATCH, DELETE | /admin/leads/{id} | admin | PATCH status (new/contacted/converted/closed), admin_note |
| GET | /live-classes?batch_id=&scope=upcoming\|past | batch members | each has can_join, can_manage, joined_count (teachers), i_joined |
| POST | /live-classes | teacher | `{batch_id, title, description?, starts_at? , start_now?, duration_min (15–240), post_notice? (default true)}` |
| GET, PATCH, DELETE | /live-classes/{id} | teacher (GET: members) | GET adds attendees / absent for teachers |
| POST | /live-classes/{id}/start, /end | teacher | end: live → ended, scheduled → cancelled |
| POST | /live-classes/{id}/join | batch members | `{url, app_url, room, server, display_name, is_moderator, live_class}`; 409 not_started / class_over / too_early; 403 feature_off when live classes are switched off |

Live classes use Jitsi Meet (default `https://meet.jit.si`, config key `live_class_server`). Room names are random.
A live class ends automatically 60 minutes after its planned end.

### v1.4 open sign-up, class requests and subject teachers

`POST /auth/register` for students always returns tokens now (`student_approval_required` is ignored). Join requests
are stored in `course_enrollments` like course enrolments; `GET /admin/enrollments` rows carry `kind` (`class`/`course`)
and accept `?kind=`.

| Method | Path | Who | Notes |
|---|---|---|---|
| GET | /classes | any | students: every open class (not courses) with subjects + usual teachers, monthly_fee, my_status (none/pending/active/rejected/cancelled), has_access; `location_note` only for members. Teachers: their classes; admins: all (+ pending_count) |
| GET | /classes/{id} | any | + payment_instructions, my_request; admins also get `teacher_options`. Members see their own subject teachers |
| POST | /classes/{id}/join | student | `{method?, txn_ref?, amount?, note?}` — no method = pay later; a method other than cash needs txn_ref; amount defaults to monthly_fee; 409 `already_member` |
| DELETE | /classes/{id}/join | student | cancels a waiting request |
| POST | /admin/enrollments/{id}/approve | admin | for classes also `{teachers: [{subject_id, teacher_id\|null}]}`; subjects left out get their usual teacher |
| GET | /admin/teachers | admin | active teachers and the admin `[{id, name, is_admin}]` |
| GET | /admin/users/{id}/teachers | admin | `{classes: [{id, name, is_course, subjects: [{id, name, teacher_id, teacher_name, my_teacher_id, my_teacher_name}]}], teacher_options}` |
| PUT | /admin/users/{id}/teachers | admin | `{batch_id, teachers: [...]}` change a student's subject teachers |
| POST, PATCH | /batches/{id}/subjects, /subjects/{id} | class manager | `teacher_id` = the subject's usual teacher (admins only; 0/null clears) |

Teacher scope: a teacher without admin access sees batches they created, teach a subject in (`subjects.teacher_id`) or
were assigned for a student (`student_subject_teachers`), and only students whose subject teacher they are
(per-student choice, else the subject's usual teacher) or who are in a class they created. Changing a class
(details, subjects, members) needs the admin or the class creator.

### v1.4 paid courses

A course is a batch with `is_course = 1`, so teachers add subjects, chapters, videos, materials and tests to it with
the normal endpoints (`batch_id` = course id). Students get access through an approved enrolment, which adds them to
the batch with `batch_students.access_until`; every batch access check ignores memberships past that time.

| Method | Path | Who | Notes |
|---|---|---|---|
| GET | /courses | any | students: published courses (+ ones they are enrolled in); teachers/admins: all. Each: price, access_days, counts, my_status (none/pending/active/rejected/expired/cancelled), my_expires_at, has_access, student_count / pending_count (staff) |
| GET | /courses/{id} | any | + outline (subjects → chapters → video and material titles only), payment_instructions, my_request |
| POST, PATCH | /courses, /courses/{id} | admin | name*, price (0 = free), grade, description, access_days (empty = lifetime), is_published, is_archived |
| DELETE | /courses/{id} | admin | 409 `has_enrollments` once anyone enrolled — archive instead |
| POST | /courses/{id}/enroll | student | `{method: jazzcash/easypaisa/bank/cash/other, txn_ref (required unless cash), amount?, note?}`; free courses unlock at once; a second request updates the waiting one; 409 `already_enrolled` |
| DELETE | /courses/{id}/enroll | student | cancels a waiting request |
| POST | /courses/{id}/students | admin | `{student_id, days?, amount?}` enrol a student who paid in person |
| GET | /admin/enrollments?status=&course_id=&q= | admin | waiting first |
| POST | /admin/enrollments/{id}/approve | admin | `{days?}` overrides the course length; renewals add to remaining access |
| POST | /admin/enrollments/{id}/reject | admin | `{admin_note?}` shown to the student |
| POST | /admin/enrollments/{id}/revoke | admin | removes access now |

Settings: boolean `courses_enabled`; text `course_payment_instructions` (GET/PUT /admin/site-settings).
`cron/cleanup.php` also marks finished enrolments expired.

## v1.5 additions

### Payment screenshots

| Method | Path | Who | Notes |
|---|---|---|---|
| POST | /files | any | `purpose=payment` (jpeg/png/webp/heic, 10 MB). Only the owner and admins can open it |
| POST | /payments/read | any | `{text}` (text read on the device) → `{method, amount, txn_ref, date, sender, receiver, account, looks_like_receipt}`; 60 per hour |
| POST | /courses/{id}/enroll | student, teacher | `{method: jazzcash/easypaisa/bank/other, proof_file_id*, txn_ref?, amount?, ocr_text?, note?}`; teachers may send `{free_request: true, note?}` instead |
| POST | /classes/{id}/join | student | same fields when the class has a fee; only `note` for a free class |

Enrolments also return `requester_role`, `free_request`, `proof_file_id`, `expected_amount` and `checks`
(`amount_seen`, `amount_matches`, `account_matches`, `ref_on_receipt`, `duplicate_ref`, `duplicate_image`, `receipt`).
`GET /admin/enrollments` accepts `requester=student|teacher`. Approving a teacher's request gives view-only access
(`teacher_access`); writing to that course returns 403.

### Teacher requests

| Method | Path | Who | Notes |
|---|---|---|---|
| GET | /teacher-requests?status=&kind= | teacher | own requests; admins see everyone's |
| POST | /teacher-requests | teacher | `{kind: add_student/remove_student/teach_subject, batch_id, subject_id?, student_id?, note?}` |
| DELETE | /teacher-requests/{id} | teacher | cancel a waiting request |
| GET | /teacher/student-directory?batch_id=&q= | teacher | students not yet in a class the teacher teaches, with `request_pending` |
| POST | /admin/teacher-requests/{id}/approve, /reject | admin | `{admin_note?}` |

For teachers without admin access, `POST /batches/{id}/students` and `DELETE /batches/{id}/students/{sid}` create
requests instead of changing the class. `POST /subjects` needs a teacher (defaults to the creator).
Classes and subjects return `i_teach` and `my_teach_request`; courses return `can_edit`.
`GET /admin/summary` adds `teacher_requests_pending`.

### Live classes (JaaS)

`POST /live-classes/{id}/join` also returns `embed` when JaaS keys are set:
`{provider: "jaas", domain: "8x8.vc", room, jwt, script_url, display_name, subject, is_moderator, url}`.
Open it with Jitsi's `JitsiMeetExternalAPI(domain, {roomName: room, jwt})`. `embed` is null without keys.



## v1.6 (stage 1)

| Method | Path | Who | Notes |
|---|---|---|---|
| GET | /lookups?kind= | public | `{class_level:[], subject:[], course_type:[], freelance_category:[], teacher_skill:[]}`; items `{id, kind, name, group, seq, is_active}`, active only |
| GET | /admin/lookups | admin | every item, including switched-off ones |
| POST | /admin/lookups | admin | `{kind, name, group?, seq?}` |
| PATCH | /admin/lookups/{id} | admin | `{name?, group?, seq?, is_active?}` |
| DELETE | /admin/lookups/{id} | admin | deleted when unused, otherwise switched off: `{deleted, deactivated, message?}` |
| GET | /notifications?limit=&offset= | any | `{unread, items:[{id, kind, title, body, link, read, created_at}]}` |
| POST | /notifications/read | any | `{ids?: [..]}` (no ids = all) → `{unread}` |
| GET | /admin/audit?action= | admin | `[{id, user_id, user_name, action, target_type, target_id, details, created_at}]` |

Also: `POST /auth/register` and `PATCH /me` accept `username, father_name, dob (YYYY-MM-DD), gender (male|female|other), school,
guardian_whatsapp, skills, other_skills`; `POST /auth/login` accepts a username as `identifier`; users carry `username` and
`student_code`. Courses accept and return `course_type_id, category_id, duration_text` (+ `course_type_name, category_name,
is_professional`). Course and class details, and `GET /site/config`, include `payment_accounts:[{method, label, title, number, bank}]`.
`PUT /fees` is admin-only. `DELETE /batches/{id}` is admin-only and needs `confirm_name` equal to the class name (409 otherwise).

## v1.6 (stage 2: permissions)

| Method | Path | Who | Notes |
|---|---|---|---|
| GET | /admin/users/{id}/permissions | main admin (or the user themself) | `{user_id, editable, is_co_admin, permissions:[{key, group: admin|teacher, label, hint, default, allowed, customised}]}` |
| PUT | /admin/users/{id}/permissions | main admin | `{perm_key: bool, …}` for a teacher / co-admin; logged and notified |

`GET /me` adds `permissions: {key: bool}`. A refused action returns 403 "The academy admin has not given you permission to …".
Keys: `academics.manage, assign.teachers, assign.students, enrollments.approve, courses.manage, users.manage, teacher_requests.approve,
fees.manage, settings.manage, leads.manage, audit.view` (co-admins) and `teacher.create_classes, teacher.create_students,
teacher.live_classes` (all teachers). Missing = default (on). The main admin always has all.

## v1.6 (stage 3: invoices and fee payments)

| Method | Path | Who | Notes |
|---|---|---|---|
| GET | /me/fees | student | `{student:{id, student_code, name, roll_no, phone, parent_name, class, batch}, outstanding, invoices:[…], payments:[…]}` |
| POST | /payments | student | `{fee_id?, amount, method: jazzcash|bank, txn_ref, paid_on: YYYY-MM-DD, proof_file_id, ocr_text?, note?}` → payment (status `pending`, `status_label` "Pending Verification", `ref`). 409 `duplicate_payment` for a reused transaction ID or screenshot |
| GET | /payments?status=&q=&student_id= | student (own) / admin | admins also get `student_phone, invoice_amount, invoice_balance, checks` |
| GET | /payments/{id} | payer / admin | adds `student`, `academy`; `receipt_no`, `decided_at`, `decided_by_name` once approved |
| GET | /invoices/{id} | student (own) / admin / teacher of the student | invoice + `student`, `payments`, `academy` |
| POST | /admin/payments/{id}/approve | admin + fees.manage | `{fee_id?, admin_note?}`; adds to the invoice's `paid_amount`, marks it paid when covered, issues `receipt_no` |
| POST | /admin/payments/{id}/reject | admin + fees.manage | `{admin_note}` (required) |
| POST | /admin/invoices/generate | admin + fees.manage | `{batch_id, period: YYYY-MM, amount?, due_date?}` → `{created, skipped, students}` |

Invoice: `{id, invoice_no, period, batch_id, batch_name, student_id, amount, paid_amount, balance, status: due|paid|waived, due_date, paid_at,
issued_at, last_payment_at, note, pending_payment}`. `GET /fees?batch_id=` rows add `invoice_no, paid_amount, last_payment_at, monthly_fee`.
