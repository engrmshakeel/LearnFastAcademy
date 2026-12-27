-- =====================================================================
-- Learn Fast Academy v1.6 — MySQL 8 / MariaDB 10.6+ schema
-- Hosted on learnfastacademy.site (shared/cloud hosting MySQL)
-- Charset utf8mb4 so Urdu/English content and emoji are stored safely.
-- =====================================================================
SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

-- ---------------------------------------------------------------------
-- 1. Users, roles, auth
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS users (
  id              BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  role            ENUM('admin','teacher','student') NOT NULL DEFAULT 'student',
  name            VARCHAR(120) NOT NULL,
  email           VARCHAR(190) NULL UNIQUE,
  phone           VARCHAR(20)  NULL UNIQUE,
  username        VARCHAR(40)  NULL,             -- v1.6 optional sign-in name
  password_hash   VARCHAR(255) NULL,
  roll_no         VARCHAR(30)  NULL,
  handle          VARCHAR(40)  NULL,             -- public leaderboard alias
  show_full_name  TINYINT(1)   NOT NULL DEFAULT 1,-- leaderboard privacy
  guardian_phone  VARCHAR(20)  NULL,             -- parent / guardian phone
  whatsapp        VARCHAR(20)  NULL,
  approval_status ENUM('approved','pending','rejected') NOT NULL DEFAULT 'approved', -- v1.3 sign-up approval
  extended_access TINYINT(1)   NOT NULL DEFAULT 0, -- v1.4 co-admin: teacher with admin-panel access
  must_change_password TINYINT(1) NOT NULL DEFAULT 0, -- v2.1 temporary password from the admin: choose own at first sign-in
  show_credits    TINYINT(1)   NOT NULL DEFAULT 1, -- v2.1 the main admin can hide About & Credits for this person
  avatar_file_id  BIGINT UNSIGNED NULL,
  deleted_at  DATETIME NULL, -- v2.5: the person deleted their own account (row kept, anonymised)
  is_active       TINYINT(1)   NOT NULL DEFAULT 1,
  created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  INDEX idx_users_role (role),
  UNIQUE KEY uq_users_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Sign-up details (v1.3). Student: class, subjects, timing, parent. Teacher: qualification, experience, bio.
CREATE TABLE IF NOT EXISTS user_profiles (
  user_id          BIGINT UNSIGNED PRIMARY KEY,
  class_level      VARCHAR(60)  NULL,
  subjects         VARCHAR(500) NULL,             -- comma-separated
  preferred_timing VARCHAR(200) NULL,
  parent_name      VARCHAR(120) NULL,
  area             VARCHAR(160) NULL,
  qualification    VARCHAR(160) NULL,
  experience_years TINYINT UNSIGNED NULL,
  bio              VARCHAR(600) NULL,
  father_name      VARCHAR(120) NULL,             -- v1.6
  dob              DATE NULL,
  gender           VARCHAR(10) NULL,
  school           VARCHAR(160) NULL,
  guardian_whatsapp VARCHAR(20) NULL,
  skills           VARCHAR(500) NULL,             -- teacher professional skills, comma-separated
  other_skills     VARCHAR(300) NULL,
  skill_interests  VARCHAR(500) NULL,             -- v2.1 freelancing / professional courses a student wants to learn
  freelance_interest TINYINT(1) NULL,             -- v2.6 1 = show Freelancing Courses, 0 = hide, NULL = never asked (shown)
  quran_interests  VARCHAR(300) NULL,             -- v2.6 Arabic / Quran courses to learn (student) or teach (teacher)
  updated_at       DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Admin access rules (v1.3): on/off switches, see LFA\Settings for keys and defaults.
CREATE TABLE IF NOT EXISTS app_settings (
  setting_key VARCHAR(60) PRIMARY KEY,
  value       TEXT NOT NULL,
  updated_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS refresh_tokens (
  id          BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  user_id     BIGINT UNSIGNED NOT NULL,
  token_hash  CHAR(64) NOT NULL UNIQUE,          -- sha256 of opaque token
  device      VARCHAR(120) NULL,
  expires_at  DATETIME NOT NULL,
  revoked     TINYINT(1) NOT NULL DEFAULT 0,
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS rate_limits (
  bucket      VARCHAR(120) NOT NULL PRIMARY KEY, -- e.g. "login:1.2.3.4"
  hits        INT UNSIGNED NOT NULL DEFAULT 0,
  window_start DATETIME NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ---------------------------------------------------------------------
-- 2. Home-tuition batches, subjects, chapters, tags, sessions, attendance
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS batches (
  id           BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  name         VARCHAR(120) NOT NULL,            -- "Grade 9 – Evening"
  grade        VARCHAR(40)  NULL,
  time_slot    VARCHAR(60)  NULL,                -- "5:00–6:30 PM"
  days         VARCHAR(60)  NULL,                -- "Mon,Wed,Fri"
  location_note VARCHAR(255) NULL,               -- teacher's home address note
  monthly_fee  DECIMAL(10,2) NULL,
  is_archived  TINYINT(1) NOT NULL DEFAULT 0,
  is_course    TINYINT(1) NOT NULL DEFAULT 0,    -- v1.4 paid course (content is unlocked by enrolment)
  price        DECIMAL(10,2) NULL,
  description  TEXT NULL,
  access_days  SMALLINT UNSIGNED NULL,           -- NULL = lifetime access
  is_published TINYINT(1) NOT NULL DEFAULT 0,    -- visible in the students' course catalog
  course_type_id BIGINT UNSIGNED NULL,           -- v1.6 lookups (kind course_type)
  category_id  BIGINT UNSIGNED NULL,             -- v1.6 lookups (kind freelance_category) → Freelancing & Professional Skills tab
  duration_text VARCHAR(60) NULL,                -- v1.6 e.g. "8 weeks"
  play_product_id VARCHAR(100) NULL, -- v2.5: Google Play product of a paid course (Play edition)
  created_by   BIGINT UNSIGNED NOT NULL,
  created_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (created_by) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS batch_students (
  batch_id    BIGINT UNSIGNED NOT NULL,
  student_id  BIGINT UNSIGNED NOT NULL,
  joined_at   DATE NOT NULL,
  access_until DATETIME NULL,                    -- v1.4 paid course access end (NULL = no end)
  PRIMARY KEY (batch_id, student_id),
  FOREIGN KEY (batch_id)   REFERENCES batches(id) ON DELETE CASCADE,
  FOREIGN KEY (student_id) REFERENCES users(id)   ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS subjects (
  id          BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  batch_id    BIGINT UNSIGNED NOT NULL,
  name        VARCHAR(120) NOT NULL,
  color_hex   CHAR(7) NULL,
  seq         INT NOT NULL DEFAULT 0,
  teacher_id  BIGINT UNSIGNED NULL,              -- v1.4 default teacher for this subject
  FOREIGN KEY (batch_id) REFERENCES batches(id) ON DELETE CASCADE,
  CONSTRAINT fk_subjects_teacher FOREIGN KEY (teacher_id) REFERENCES users(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- v1.4: the teacher who teaches a subject to one student (chosen by the admin when the join request is approved)
CREATE TABLE IF NOT EXISTS student_subject_teachers (
  batch_id    BIGINT UNSIGNED NOT NULL,
  subject_id  BIGINT UNSIGNED NOT NULL,
  student_id  BIGINT UNSIGNED NOT NULL,
  teacher_id  BIGINT UNSIGNED NULL,
  assigned_by BIGINT UNSIGNED NULL,
  assigned_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (subject_id, student_id),
  INDEX idx_sst_teacher (teacher_id, batch_id),
  INDEX idx_sst_student (student_id, batch_id),
  FOREIGN KEY (batch_id)   REFERENCES batches(id)  ON DELETE CASCADE,
  FOREIGN KEY (subject_id) REFERENCES subjects(id) ON DELETE CASCADE,
  FOREIGN KEY (student_id) REFERENCES users(id)    ON DELETE CASCADE,
  FOREIGN KEY (teacher_id) REFERENCES users(id)    ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS chapters (
  id          BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  subject_id  BIGINT UNSIGNED NOT NULL,
  title       VARCHAR(190) NOT NULL,
  seq         INT NOT NULL DEFAULT 0,            -- lesson sequence
  FOREIGN KEY (subject_id) REFERENCES subjects(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS topic_tags (
  id    BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  name  VARCHAR(80) NOT NULL UNIQUE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS chapter_tags (
  chapter_id BIGINT UNSIGNED NOT NULL,
  tag_id     BIGINT UNSIGNED NOT NULL,
  PRIMARY KEY (chapter_id, tag_id),
  FOREIGN KEY (chapter_id) REFERENCES chapters(id)   ON DELETE CASCADE,
  FOREIGN KEY (tag_id)     REFERENCES topic_tags(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- An in-person class held at the teacher's home
CREATE TABLE IF NOT EXISTS class_sessions (
  id          BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  batch_id    BIGINT UNSIGNED NOT NULL,
  subject_id  BIGINT UNSIGNED NULL,
  chapter_id  BIGINT UNSIGNED NULL,
  session_date DATE NOT NULL,
  start_time  TIME NULL,
  end_time    TIME NULL,
  topic       VARCHAR(190) NULL,
  notes       TEXT NULL,                         -- session notes / what was covered
  created_by  BIGINT UNSIGNED NOT NULL,
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_sessions_batch_date (batch_id, session_date),
  FOREIGN KEY (batch_id) REFERENCES batches(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS attendance (
  session_id  BIGINT UNSIGNED NOT NULL,
  student_id  BIGINT UNSIGNED NOT NULL,
  status      ENUM('present','absent','late','excused') NOT NULL,
  remark      VARCHAR(255) NULL,
  PRIMARY KEY (session_id, student_id),
  FOREIGN KEY (session_id) REFERENCES class_sessions(id) ON DELETE CASCADE,
  FOREIGN KEY (student_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ---------------------------------------------------------------------
-- 3. Files on the hosting cloud (stored OUTSIDE public_html)
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS files (
  id            BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  owner_id      BIGINT UNSIGNED NOT NULL,
  purpose       ENUM('material','video','thumbnail','assignment_prompt','submission','avatar','import','payment','news_image','news_video') NOT NULL,
  original_name VARCHAR(255) NOT NULL,
  mime          VARCHAR(100) NOT NULL,
  size_bytes    BIGINT UNSIGNED NOT NULL,
  storage_path  VARCHAR(255) NOT NULL,           -- relative to STORAGE_DIR
  sha256        CHAR(64) NULL,
  created_at    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (owner_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Resumable chunked uploads (large videos exceed shared-host upload_max_filesize)
CREATE TABLE IF NOT EXISTS upload_sessions (
  id            CHAR(32) PRIMARY KEY,            -- random hex
  user_id       BIGINT UNSIGNED NOT NULL,
  purpose       VARCHAR(30) NOT NULL,
  original_name VARCHAR(255) NOT NULL,
  mime          VARCHAR(100) NOT NULL,
  total_bytes   BIGINT UNSIGNED NOT NULL,
  chunk_bytes   INT UNSIGNED NOT NULL,
  total_chunks  INT UNSIGNED NOT NULL,
  received_mask TEXT NOT NULL,                   -- '0'/'1' per chunk
  status        ENUM('open','complete','aborted') NOT NULL DEFAULT 'open',
  file_id       BIGINT UNSIGNED NULL,
  expires_at    DATETIME NOT NULL,
  created_at    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ---------------------------------------------------------------------
-- 4. Books / notes / PDFs and structured citations
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS materials (
  id          BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  batch_id    BIGINT UNSIGNED NOT NULL,
  subject_id  BIGINT UNSIGNED NULL,
  chapter_id  BIGINT UNSIGNED NULL,
  kind        ENUM('book','note','pdf') NOT NULL,
  title       VARCHAR(190) NOT NULL,
  author      VARCHAR(190) NULL,
  publisher   VARCHAR(190) NULL,
  edition     VARCHAR(60)  NULL,
  description TEXT NULL,
  file_id     BIGINT UNSIGNED NOT NULL,
  page_count  INT UNSIGNED NULL,
  seq         INT NOT NULL DEFAULT 0,
  is_archived TINYINT(1) NOT NULL DEFAULT 0, -- v2.4: hidden from students, kept
  created_by  BIGINT UNSIGNED NOT NULL,
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  INDEX idx_materials_scope (batch_id, subject_id, chapter_id),
  FOREIGN KEY (batch_id) REFERENCES batches(id) ON DELETE CASCADE,
  FOREIGN KEY (file_id)  REFERENCES files(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Polymorphic citation: attaches "Book X, ch. Y, p. Z (@ mm:ss)" to any item
CREATE TABLE IF NOT EXISTS citations (
  id            BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  owner_type    ENUM('material','video','assignment','question') NOT NULL,
  owner_id      BIGINT UNSIGNED NOT NULL,
  material_id   BIGINT UNSIGNED NULL,            -- target PDF (null = free-text book)
  book_title    VARCHAR(190) NOT NULL,
  author        VARCHAR(190) NULL,
  publisher     VARCHAR(190) NULL,
  chapter_label VARCHAR(190) NULL,
  page          INT UNSIGNED NULL,               -- 1-based page in the PDF
  video_id      BIGINT UNSIGNED NULL,
  timestamp_sec INT UNSIGNED NULL,
  note          VARCHAR(255) NULL,
  INDEX idx_citations_owner (owner_type, owner_id),
  FOREIGN KEY (material_id) REFERENCES materials(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------------------------------------------------------------------
-- 5. Video lessons, chapter markers, playback progress
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS videos (
  id            BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  batch_id      BIGINT UNSIGNED NOT NULL,
  subject_id    BIGINT UNSIGNED NULL,
  chapter_id    BIGINT UNSIGNED NULL,
  title         VARCHAR(190) NOT NULL,
  description   TEXT NULL,
  file_id       BIGINT UNSIGNED NOT NULL,
  thumbnail_file_id BIGINT UNSIGNED NULL,
  duration_sec  INT UNSIGNED NULL,
  width         INT UNSIGNED NULL,
  height        INT UNSIGNED NULL,
  allow_download TINYINT(1) NOT NULL DEFAULT 1,
  seq           INT NOT NULL DEFAULT 0,
  is_archived TINYINT(1) NOT NULL DEFAULT 0, -- v2.4: hidden from students, kept
  created_by    BIGINT UNSIGNED NOT NULL,
  created_at    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_videos_scope (batch_id, subject_id, chapter_id),
  FOREIGN KEY (batch_id) REFERENCES batches(id) ON DELETE CASCADE,
  FOREIGN KEY (file_id)  REFERENCES files(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS video_markers (
  id           BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  video_id     BIGINT UNSIGNED NOT NULL,
  title        VARCHAR(190) NOT NULL,
  position_sec INT UNSIGNED NOT NULL,
  FOREIGN KEY (video_id) REFERENCES videos(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS video_progress (
  user_id      BIGINT UNSIGNED NOT NULL,
  video_id     BIGINT UNSIGNED NOT NULL,
  position_sec INT UNSIGNED NOT NULL DEFAULT 0,
  completed    TINYINT(1) NOT NULL DEFAULT 0,
  updated_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (user_id, video_id),
  FOREIGN KEY (video_id) REFERENCES videos(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
-- NOTE: offline video *downloads* live only on the device (Room table
-- `offline_downloads`), the server just serves HTTP Range requests.

-- ---------------------------------------------------------------------
-- 6. Assignments & submissions
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS assignments (
  id            BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  batch_id      BIGINT UNSIGNED NOT NULL,
  subject_id    BIGINT UNSIGNED NULL,
  chapter_id    BIGINT UNSIGNED NULL,
  title         VARCHAR(190) NOT NULL,
  instructions  TEXT NULL,
  prompt_file_id BIGINT UNSIGNED NULL,           -- optional worksheet PDF/image
  due_at        DATETIME NOT NULL,
  max_marks     DECIMAL(6,2) NULL,
  allow_late    TINYINT(1) NOT NULL DEFAULT 1,
  created_by    BIGINT UNSIGNED NOT NULL,
  created_at    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_assign_batch_due (batch_id, due_at),
  FOREIGN KEY (batch_id) REFERENCES batches(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS submissions (
  id            BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  assignment_id BIGINT UNSIGNED NOT NULL,
  student_id    BIGINT UNSIGNED NOT NULL,
  student_note  TEXT NULL,
  status        ENUM('submitted','late','reviewed') NOT NULL DEFAULT 'submitted',
  submitted_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  marks         DECIMAL(6,2) NULL,
  grade         VARCHAR(10) NULL,
  feedback      TEXT NULL,
  reviewed_at   DATETIME NULL,
  UNIQUE KEY uq_submission (assignment_id, student_id),
  FOREIGN KEY (assignment_id) REFERENCES assignments(id) ON DELETE CASCADE,
  FOREIGN KEY (student_id)    REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
-- "Pending" is derived: batch student with no submissions row.

CREATE TABLE IF NOT EXISTS submission_files (
  submission_id BIGINT UNSIGNED NOT NULL,
  file_id       BIGINT UNSIGNED NOT NULL,
  seq           INT NOT NULL DEFAULT 0,          -- page order (reorderable)
  PRIMARY KEY (submission_id, file_id),
  FOREIGN KEY (submission_id) REFERENCES submissions(id) ON DELETE CASCADE,
  FOREIGN KEY (file_id)       REFERENCES files(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ---------------------------------------------------------------------
-- 7. Tests, question bank, attempts
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS tests (
  id              BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  batch_id        BIGINT UNSIGNED NOT NULL,
  subject_id      BIGINT UNSIGNED NULL,
  chapter_id      BIGINT UNSIGNED NULL,
  title           VARCHAR(190) NOT NULL,
  instructions    TEXT NULL,
  duration_min    INT UNSIGNED NOT NULL DEFAULT 30,
  negative_marking TINYINT(1) NOT NULL DEFAULT 0,
  negative_marks  DECIMAL(4,2) NOT NULL DEFAULT 0.25, -- per wrong MCQ
  pass_percent    DECIMAL(5,2) NOT NULL DEFAULT 40,
  available_from  DATETIME NULL,
  available_until DATETIME NULL,
  shuffle_questions TINYINT(1) NOT NULL DEFAULT 0,
  is_published    TINYINT(1) NOT NULL DEFAULT 0,
  show_answers_after TINYINT(1) NOT NULL DEFAULT 1,
  created_by      BIGINT UNSIGNED NOT NULL,
  created_at      DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_tests_batch (batch_id, is_published),
  FOREIGN KEY (batch_id) REFERENCES batches(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS questions (
  id            BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  test_id       BIGINT UNSIGNED NOT NULL,
  qtype         ENUM('mcq','short') NOT NULL DEFAULT 'mcq',
  body          TEXT NOT NULL,
  options_json  JSON NULL,                       -- ["A","B","C","D"]
  correct_index TINYINT NULL,                    -- 0-based for MCQ
  correct_text  VARCHAR(255) NULL,               -- accepted answer(s) for short, '|' separated
  marks         DECIMAL(5,2) NOT NULL DEFAULT 1,
  explanation   TEXT NULL,
  topic_tag     VARCHAR(80) NULL,
  chapter_id    BIGINT UNSIGNED NULL,
  seq           INT NOT NULL DEFAULT 0,
  FOREIGN KEY (test_id) REFERENCES tests(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS attempts (
  id              BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  test_id         BIGINT UNSIGNED NOT NULL,
  student_id      BIGINT UNSIGNED NOT NULL,
  started_at      DATETIME NOT NULL,
  deadline_at     DATETIME NOT NULL,             -- server-enforced timer
  submitted_at    DATETIME NULL,
  time_taken_sec  INT UNSIGNED NULL,
  score           DECIMAL(7,2) NULL,
  max_score       DECIMAL(7,2) NULL,
  correct_count   INT UNSIGNED NULL,
  wrong_count     INT UNSIGNED NULL,
  skipped_count   INT UNSIGNED NULL,
  percent         DECIMAL(5,2) NULL,
  passed          TINYINT(1) NULL,
  xp              INT UNSIGNED NOT NULL DEFAULT 0,
  rank_in_test    INT UNSIGNED NULL,
  auto_submitted  TINYINT(1) NOT NULL DEFAULT 0,
  status          ENUM('in_progress','submitted') NOT NULL DEFAULT 'in_progress',
  UNIQUE KEY uq_attempt (test_id, student_id),   -- one attempt per test (v1.0)
  INDEX idx_attempts_student (student_id, submitted_at),
  FOREIGN KEY (test_id)    REFERENCES tests(id) ON DELETE CASCADE,
  FOREIGN KEY (student_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS attempt_answers (
  attempt_id     BIGINT UNSIGNED NOT NULL,
  question_id    BIGINT UNSIGNED NOT NULL,
  selected_index TINYINT NULL,
  answer_text    VARCHAR(255) NULL,
  is_correct     TINYINT(1) NULL,
  marks_awarded  DECIMAL(5,2) NOT NULL DEFAULT 0,
  marked_review  TINYINT(1) NOT NULL DEFAULT 0,
  PRIMARY KEY (attempt_id, question_id),
  FOREIGN KEY (attempt_id)  REFERENCES attempts(id)  ON DELETE CASCADE,
  FOREIGN KEY (question_id) REFERENCES questions(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ---------------------------------------------------------------------
-- 8. Notices, fees, doubts
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS notices (
  id          BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  batch_id    BIGINT UNSIGNED NULL,              -- NULL = all batches
  category    ENUM('schedule','holiday','reschedule','test','homework','fee','general') NOT NULL DEFAULT 'general',
  title       VARCHAR(190) NOT NULL,
  body        TEXT NOT NULL,
  event_at    DATETIME NULL,
  is_pinned   TINYINT(1) NOT NULL DEFAULT 0,
  created_by  BIGINT UNSIGNED NOT NULL,
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_notices_batch (batch_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS fee_records (
  id          BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  batch_id    BIGINT UNSIGNED NOT NULL,
  student_id  BIGINT UNSIGNED NOT NULL,
  period      CHAR(7) NOT NULL,                  -- "2026-12"
  amount      DECIMAL(10,2) NOT NULL,
  status      ENUM('due','paid','waived') NOT NULL DEFAULT 'due',
  due_date    DATE NULL,
  paid_at     DATETIME NULL,
  note        VARCHAR(255) NULL,
  invoice_no  VARCHAR(30) NULL,                  -- v1.6 stage 3: fee_records is the invoice ledger
  paid_amount DECIMAL(10,2) NOT NULL DEFAULT 0,  -- sum of approved payments (partial payments)
  issued_at   DATETIME NULL,
  last_payment_at DATETIME NULL,
  UNIQUE KEY uq_fee (student_id, batch_id, period),
  UNIQUE KEY uq_fee_invoice (invoice_no),
  FOREIGN KEY (batch_id)   REFERENCES batches(id) ON DELETE CASCADE,
  FOREIGN KEY (student_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS doubts (
  id          BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  chapter_id  BIGINT UNSIGNED NOT NULL,
  author_id   BIGINT UNSIGNED NOT NULL,
  title       VARCHAR(190) NOT NULL,
  body        TEXT NOT NULL,
  is_resolved TINYINT(1) NOT NULL DEFAULT 0,
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (chapter_id) REFERENCES chapters(id) ON DELETE CASCADE,
  FOREIGN KEY (author_id)  REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS doubt_replies (
  id          BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  doubt_id    BIGINT UNSIGNED NOT NULL,
  author_id   BIGINT UNSIGNED NOT NULL,
  body        TEXT NOT NULL,
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (doubt_id)  REFERENCES doubts(id) ON DELETE CASCADE,
  FOREIGN KEY (author_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------------------------------------------------------------------
-- 9. Leaderboard calculation (view over submitted attempts)
--    points = Σ xp ; accuracy = Σcorrect / Σ(correct+wrong) ; avg = AVG(percent)
-- ---------------------------------------------------------------------
CREATE OR REPLACE VIEW v_student_stats AS
SELECT a.student_id,
       t.batch_id,
       t.subject_id,
       COUNT(*)                                   AS tests_taken,
       ROUND(AVG(a.percent), 2)                   AS avg_percent,
       SUM(a.xp)                                  AS total_xp,
       ROUND(100 * SUM(a.correct_count) /
             NULLIF(SUM(a.correct_count + a.wrong_count), 0), 2) AS accuracy,
       SUM(a.passed)                              AS passed_count
FROM attempts a
JOIN tests t ON t.id = a.test_id
WHERE a.status = 'submitted'
GROUP BY a.student_id, t.batch_id, t.subject_id;

-- ---------------------------------------------------------------------
-- v1.4 Live online classes (Jitsi video rooms) and advertising leads
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS live_classes (
  id           BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  batch_id     BIGINT UNSIGNED NOT NULL,
  title        VARCHAR(190) NOT NULL,
  description  VARCHAR(1000) NULL,
  starts_at    DATETIME NOT NULL,
  duration_min SMALLINT UNSIGNED NOT NULL DEFAULT 60,
  room         VARCHAR(80) NOT NULL UNIQUE,          -- random, hard-to-guess video room name
  status       ENUM('scheduled','live','ended','cancelled') NOT NULL DEFAULT 'scheduled',
  started_at   DATETIME NULL,
  ended_at     DATETIME NULL,
  created_by   BIGINT UNSIGNED NOT NULL,
  created_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_live_batch (batch_id, status, starts_at),
  FOREIGN KEY (batch_id) REFERENCES batches(id) ON DELETE CASCADE,
  FOREIGN KEY (created_by) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS live_class_joins (               -- online attendance
  live_class_id   BIGINT UNSIGNED NOT NULL,
  user_id         BIGINT UNSIGNED NOT NULL,
  first_joined_at DATETIME NOT NULL,
  last_joined_at  DATETIME NOT NULL,
  joins           INT UNSIGNED NOT NULL DEFAULT 1,
  PRIMARY KEY (live_class_id, user_id),
  FOREIGN KEY (live_class_id) REFERENCES live_classes(id) ON DELETE CASCADE,
  FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Requests from the public "Find a tutor" / "Become a tutor" ad pages (TikTok / PPC)
CREATE TABLE IF NOT EXISTS course_enrollments (       -- v1.4 paid course enrolment requests
  id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, batch_id BIGINT UNSIGNED NOT NULL, student_id BIGINT UNSIGNED NOT NULL,
  status ENUM('pending','active','rejected','expired','cancelled') NOT NULL DEFAULT 'pending',
  amount DECIMAL(10,2) NULL, method VARCHAR(40) NULL, txn_ref VARCHAR(80) NULL, note VARCHAR(500) NULL, admin_note VARCHAR(500) NULL,
  requested_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, decided_at DATETIME NULL, decided_by BIGINT UNSIGNED NULL,
  starts_at DATETIME NULL, expires_at DATETIME NULL,
  proof_file_id BIGINT UNSIGNED NULL, ocr_json TEXT NULL, expected_amount DECIMAL(10,2) NULL, -- v1.5 payment screenshot
  free_request TINYINT(1) NOT NULL DEFAULT 0,                                                  -- v1.5 teacher asks for free access
  INDEX idx_enrol_course (batch_id, student_id, status), INDEX idx_enrol_status (status, expires_at),
  FOREIGN KEY (batch_id) REFERENCES batches(id) ON DELETE CASCADE,
  FOREIGN KEY (student_id) REFERENCES users(id) ON DELETE CASCADE,
  CONSTRAINT fk_enrol_proof FOREIGN KEY (proof_file_id) REFERENCES files(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- v1.5: paid-course access granted to a teacher (view only; teaching rights come from subjects / class creator)
CREATE TABLE IF NOT EXISTS teacher_access (
  batch_id BIGINT UNSIGNED NOT NULL, teacher_id BIGINT UNSIGNED NOT NULL,
  access_until DATETIME NULL, granted_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (batch_id, teacher_id), INDEX idx_ta_teacher (teacher_id),
  FOREIGN KEY (batch_id) REFERENCES batches(id) ON DELETE CASCADE,
  FOREIGN KEY (teacher_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- v1.5: a teacher asks the admin to add / remove a student or to teach a subject
CREATE TABLE IF NOT EXISTS teacher_requests (
  id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  kind ENUM('add_student','remove_student','teach_subject') NOT NULL,
  teacher_id BIGINT UNSIGNED NOT NULL, batch_id BIGINT UNSIGNED NOT NULL,
  subject_id BIGINT UNSIGNED NULL, student_id BIGINT UNSIGNED NULL,
  status ENUM('pending','approved','rejected','cancelled') NOT NULL DEFAULT 'pending',
  note VARCHAR(500) NULL, admin_note VARCHAR(500) NULL,
  requested_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, decided_at DATETIME NULL, decided_by BIGINT UNSIGNED NULL,
  INDEX idx_treq_status (status, kind), INDEX idx_treq_teacher (teacher_id, status),
  FOREIGN KEY (teacher_id) REFERENCES users(id) ON DELETE CASCADE,
  FOREIGN KEY (batch_id) REFERENCES batches(id) ON DELETE CASCADE,
  FOREIGN KEY (subject_id) REFERENCES subjects(id) ON DELETE CASCADE,
  FOREIGN KEY (student_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS leads (
  id               BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  kind             ENUM('find_tutor','become_tutor') NOT NULL,
  name             VARCHAR(120) NOT NULL,
  phone            VARCHAR(20) NOT NULL,
  whatsapp         VARCHAR(20) NULL,
  city             VARCHAR(80) NULL,
  area             VARCHAR(160) NULL,
  class_level      VARCHAR(60) NULL,
  subjects         VARCHAR(500) NULL,
  mode             ENUM('home','online','either') NULL,
  preferred_timing VARCHAR(200) NULL,
  budget           VARCHAR(60) NULL,
  qualification    VARCHAR(160) NULL,
  experience_years TINYINT UNSIGNED NULL,
  message          VARCHAR(1000) NULL,
  status           ENUM('new','contacted','converted','closed') NOT NULL DEFAULT 'new',
  admin_note       VARCHAR(1000) NULL,
  utm_source       VARCHAR(80) NULL,
  utm_medium       VARCHAR(80) NULL,
  utm_campaign     VARCHAR(120) NULL,
  utm_content      VARCHAR(120) NULL,
  ttclid           VARCHAR(200) NULL,                  -- TikTok click id from the ad URL
  landing_path     VARCHAR(255) NULL,
  created_at       DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at       DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  INDEX idx_leads_list (kind, status, created_at),
  INDEX idx_leads_phone (phone)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

SET FOREIGN_KEY_CHECKS = 1;

-- ---------------------------------------------------------------------
-- v1.3 Students' discussion room (one room per tuition batch)
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS discussion_messages (
  id          BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  batch_id    BIGINT UNSIGNED NOT NULL,
  user_id     BIGINT UNSIGNED NOT NULL,
  body        VARCHAR(2000) NOT NULL,
  reply_to    BIGINT UNSIGNED NULL,
  is_pinned   TINYINT(1) NOT NULL DEFAULT 0,
  is_deleted  TINYINT(1) NOT NULL DEFAULT 0,
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_disc_batch (batch_id, id),
  FOREIGN KEY (batch_id) REFERENCES batches(id) ON DELETE CASCADE,
  FOREIGN KEY (user_id)  REFERENCES users(id)   ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------------------------------------------------------------------
-- v1.6 admin-managed lists, audit log, notification inbox
-- (lists are filled by cron/migrate_v16.php; run it once after importing this file)
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS lookups (
  id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  kind VARCHAR(30) NOT NULL, name VARCHAR(120) NOT NULL, grp VARCHAR(60) NULL,
  seq INT NOT NULL DEFAULT 0, is_active TINYINT(1) NOT NULL DEFAULT 1,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uq_lookup (kind, name), INDEX idx_lookup_kind (kind, is_active, seq)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

ALTER TABLE batches
  ADD CONSTRAINT fk_batches_course_type FOREIGN KEY (course_type_id) REFERENCES lookups(id) ON DELETE SET NULL,
  ADD CONSTRAINT fk_batches_category FOREIGN KEY (category_id) REFERENCES lookups(id) ON DELETE SET NULL;

CREATE TABLE IF NOT EXISTS audit_log (
  id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT UNSIGNED NULL, action VARCHAR(60) NOT NULL,
  target_type VARCHAR(40) NULL, target_id BIGINT UNSIGNED NULL,
  details TEXT NULL, ip VARCHAR(45) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_audit_time (created_at), INDEX idx_audit_target (target_type, target_id), INDEX idx_audit_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS notifications (
  id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT UNSIGNED NOT NULL, kind VARCHAR(40) NOT NULL,
  title VARCHAR(190) NOT NULL, body VARCHAR(1000) NULL, link VARCHAR(255) NULL,
  read_at DATETIME NULL, created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_notif_user (user_id, read_at, id),
  FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- v1.6 stage 2: per-user permission overrides (missing row = default from LFA\Perms::CATALOG)
CREATE TABLE IF NOT EXISTS user_permissions (
  user_id BIGINT UNSIGNED NOT NULL, perm VARCHAR(40) NOT NULL, allowed TINYINT(1) NOT NULL,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (user_id, perm),
  FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- v1.6 stage 3: fee payments submitted by students (Pending Verification until an admin decides)
CREATE TABLE IF NOT EXISTS payments (
  id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  ref VARCHAR(30) NOT NULL UNIQUE,
  student_id BIGINT UNSIGNED NOT NULL, fee_id BIGINT UNSIGNED NULL, batch_id BIGINT UNSIGNED NULL,
  amount DECIMAL(10,2) NOT NULL, method VARCHAR(20) NOT NULL, txn_ref VARCHAR(80) NOT NULL, paid_on DATE NOT NULL,
  proof_file_id BIGINT UNSIGNED NULL, ocr_json TEXT NULL, note VARCHAR(500) NULL,
  status ENUM('pending','approved','rejected') NOT NULL DEFAULT 'pending',
  admin_note VARCHAR(500) NULL, decided_by BIGINT UNSIGNED NULL, decided_at DATETIME NULL, receipt_no VARCHAR(30) NULL UNIQUE,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_pay_status (status, created_at), INDEX idx_pay_student (student_id, created_at), INDEX idx_pay_txn (txn_ref),
  FOREIGN KEY (student_id) REFERENCES users(id) ON DELETE CASCADE,
  FOREIGN KEY (fee_id) REFERENCES fee_records(id) ON DELETE SET NULL,
  FOREIGN KEY (batch_id) REFERENCES batches(id) ON DELETE SET NULL,
  FOREIGN KEY (proof_file_id) REFERENCES files(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- v1.8 third-party API keys (encrypted, see LFA\Integrations) and WhatsApp messages prepared for parents
CREATE TABLE IF NOT EXISTS integration_keys (
  integration VARCHAR(40) NOT NULL,
  field       VARCHAR(40) NOT NULL,
  value_enc   TEXT NOT NULL,
  updated_by  BIGINT UNSIGNED NULL,
  updated_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (integration, field)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS whatsapp_log (
  id         BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  kind       VARCHAR(20) NOT NULL,
  ref_id     BIGINT UNSIGNED NOT NULL,
  student_id BIGINT UNSIGNED NULL,
  to_phone   VARCHAR(20) NULL,
  sent_by    BIGINT UNSIGNED NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_wa_student (student_id, created_at),
  FOREIGN KEY (student_id) REFERENCES users(id) ON DELETE SET NULL,
  FOREIGN KEY (sent_by) REFERENCES users(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- v1.9 News: articles with pictures and videos for every signed-in user
CREATE TABLE IF NOT EXISTS news_posts (
  id           BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  title        VARCHAR(190) NOT NULL,
  body         MEDIUMTEXT NULL,
  video_url    VARCHAR(500) NULL,
  is_published TINYINT(1) NOT NULL DEFAULT 0,
  is_pinned    TINYINT(1) NOT NULL DEFAULT 0,
  published_at DATETIME NULL,
  created_by   BIGINT UNSIGNED NULL,
  created_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  INDEX idx_news_pub (is_published, is_pinned, published_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS news_media (
  post_id BIGINT UNSIGNED NOT NULL,
  file_id BIGINT UNSIGNED NOT NULL,
  seq     INT NOT NULL DEFAULT 0,
  PRIMARY KEY (post_id, file_id),
  INDEX idx_news_media_file (file_id),
  FOREIGN KEY (post_id) REFERENCES news_posts(id) ON DELETE CASCADE,
  FOREIGN KEY (file_id) REFERENCES files(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- v2.0 Education updates: news feeds (English + Urdu) and collected headlines (admin review is mandatory)
CREATE TABLE IF NOT EXISTS edu_sources (
  id              BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  name            VARCHAR(160) NOT NULL,
  url             VARCHAR(1000) NOT NULL,
  lang            ENUM('en','ur') NOT NULL DEFAULT 'en',
  category        VARCHAR(20) NULL,
  education_only  TINYINT(1) NOT NULL DEFAULT 0,
  is_active       TINYINT(1) NOT NULL DEFAULT 1,
  last_fetched_at DATETIME NULL,
  last_status     VARCHAR(220) NULL,
  last_new        INT NOT NULL DEFAULT 0,
  created_by      BIGINT UNSIGNED NULL,
  created_at      DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS edu_items (
  id           BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  source_id    BIGINT UNSIGNED NULL,
  url_hash     CHAR(40) NOT NULL UNIQUE,
  title        VARCHAR(300) NOT NULL,
  summary      VARCHAR(400) NULL,
  url          VARCHAR(1000) NOT NULL,
  image_url    VARCHAR(600) NULL,
  source_name  VARCHAR(160) NULL,
  lang         ENUM('en','ur') NOT NULL DEFAULT 'en',
  category     VARCHAR(20) NOT NULL DEFAULT 'general',
  status       ENUM('pending','approved','rejected') NOT NULL DEFAULT 'pending',
  is_pinned    TINYINT(1) NOT NULL DEFAULT 0,
  published_at DATETIME NULL,
  decided_by   BIGINT UNSIGNED NULL,
  decided_at   DATETIME NULL,
  created_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_edu_status (status, category, lang, published_at),
  INDEX idx_edu_created (created_at),
  FOREIGN KEY (source_id) REFERENCES edu_sources(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- v2.3: links of deleted Education updates, so the collector does not bring them back (kept 60 days)
CREATE TABLE IF NOT EXISTS edu_removed (
  url_hash   CHAR(40) NOT NULL PRIMARY KEY,
  removed_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX (removed_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;


-- v2.5 Google Play readiness: deletion requests, discussion reports and blocks
CREATE TABLE IF NOT EXISTS account_deletion_requests (
  id          BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  name        VARCHAR(120) NOT NULL,
  phone       VARCHAR(20) NOT NULL,
  note        VARCHAR(500) NULL,
  user_id     BIGINT UNSIGNED NULL,
  status      ENUM('open','done','rejected') NOT NULL DEFAULT 'open',
  handled_by  BIGINT UNSIGNED NULL,
  handled_at  DATETIME NULL,
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX (status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS discussion_reports (
  id          BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  message_id  BIGINT UNSIGNED NOT NULL,
  reporter_id BIGINT UNSIGNED NOT NULL,
  reason      VARCHAR(300) NULL,
  status      ENUM('open','removed','dismissed') NOT NULL DEFAULT 'open',
  handled_by  BIGINT UNSIGNED NULL,
  handled_at  DATETIME NULL,
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uq_report (message_id, reporter_id),
  INDEX (status, created_at),
  FOREIGN KEY (message_id) REFERENCES discussion_messages(id) ON DELETE CASCADE,
  FOREIGN KEY (reporter_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS discussion_blocks (
  user_id     BIGINT UNSIGNED NOT NULL,
  blocked_id  BIGINT UNSIGNED NOT NULL,
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (user_id, blocked_id),
  FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
  FOREIGN KEY (blocked_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS play_purchases (
  id             BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  token_hash     CHAR(64) NOT NULL UNIQUE,
  user_id        BIGINT UNSIGNED NULL,
  batch_id       BIGINT UNSIGNED NULL,
  product_id     VARCHAR(100) NOT NULL,
  order_id       VARCHAR(120) NULL,
  enrollment_id  BIGINT UNSIGNED NULL,
  status         ENUM('granted','pending','rejected') NOT NULL DEFAULT 'granted',
  created_at     DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX (user_id), INDEX (order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
