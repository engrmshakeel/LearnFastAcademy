<?php
/**
 * Learn Fast Academy v1.4 database upgrade (CLI only, safe to run more than once).
 *  - users.extended_access (co-admin teachers)
 *  - live_classes, live_class_joins (live online classes)
 *  - leads (TikTok / PPC "Find a tutor" and "Become a tutor" forms)
 *  - paid courses: course fields on batches, batch_students.access_until, course_enrollments
 *  - open student sign-up: subjects.teacher_id (default subject teacher), student_subject_teachers
 *    (per-student subject teacher), students waiting for sign-up approval are approved (classes need approval now)
 *  - new access-rule defaults
 */
declare(strict_types=1);

if (PHP_SAPI !== 'cli') { http_response_code(404); exit; }
require dirname(__DIR__) . '/src/bootstrap.php';

use LFA\{Db, Settings};

$log = [];
$col = static fn (string $t, string $c) => (bool) Db::value(
    'SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?', [$t, $c]);

if (!$col('users', 'extended_access')) {
    Db::exec('ALTER TABLE users ADD COLUMN extended_access TINYINT(1) NOT NULL DEFAULT 0 AFTER approval_status');
    $log[] = 'users.extended_access';
}
Db::exec("CREATE TABLE IF NOT EXISTS live_classes (
  id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, batch_id BIGINT UNSIGNED NOT NULL, title VARCHAR(190) NOT NULL,
  description VARCHAR(1000) NULL, starts_at DATETIME NOT NULL, duration_min SMALLINT UNSIGNED NOT NULL DEFAULT 60,
  room VARCHAR(80) NOT NULL UNIQUE, status ENUM('scheduled','live','ended','cancelled') NOT NULL DEFAULT 'scheduled',
  started_at DATETIME NULL, ended_at DATETIME NULL, created_by BIGINT UNSIGNED NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_live_batch (batch_id, status, starts_at),
  FOREIGN KEY (batch_id) REFERENCES batches(id) ON DELETE CASCADE,
  FOREIGN KEY (created_by) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");
Db::exec("CREATE TABLE IF NOT EXISTS live_class_joins (
  live_class_id BIGINT UNSIGNED NOT NULL, user_id BIGINT UNSIGNED NOT NULL,
  first_joined_at DATETIME NOT NULL, last_joined_at DATETIME NOT NULL, joins INT UNSIGNED NOT NULL DEFAULT 1,
  PRIMARY KEY (live_class_id, user_id),
  FOREIGN KEY (live_class_id) REFERENCES live_classes(id) ON DELETE CASCADE,
  FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
Db::exec("CREATE TABLE IF NOT EXISTS leads (
  id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, kind ENUM('find_tutor','become_tutor') NOT NULL,
  name VARCHAR(120) NOT NULL, phone VARCHAR(20) NOT NULL, whatsapp VARCHAR(20) NULL, city VARCHAR(80) NULL, area VARCHAR(160) NULL,
  class_level VARCHAR(60) NULL, subjects VARCHAR(500) NULL, mode ENUM('home','online','either') NULL, preferred_timing VARCHAR(200) NULL,
  budget VARCHAR(60) NULL, qualification VARCHAR(160) NULL, experience_years TINYINT UNSIGNED NULL, message VARCHAR(1000) NULL,
  status ENUM('new','contacted','converted','closed') NOT NULL DEFAULT 'new', admin_note VARCHAR(1000) NULL,
  utm_source VARCHAR(80) NULL, utm_medium VARCHAR(80) NULL, utm_campaign VARCHAR(120) NULL, utm_content VARCHAR(120) NULL,
  ttclid VARCHAR(200) NULL, landing_path VARCHAR(255) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  INDEX idx_leads_list (kind, status, created_at), INDEX idx_leads_phone (phone)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");
// Paid courses (a course is a batch with is_course = 1; access = batch membership until access_until)
foreach ([
    'is_course' => "TINYINT(1) NOT NULL DEFAULT 0",
    'price' => "DECIMAL(10,2) NULL",
    'description' => "TEXT NULL",
    'access_days' => "SMALLINT UNSIGNED NULL",
    'is_published' => "TINYINT(1) NOT NULL DEFAULT 0",
] as $c => $def) {
    if (!$col('batches', $c)) { Db::exec("ALTER TABLE batches ADD COLUMN $c $def"); $log[] = "batches.$c"; }
}
if (!$col('batch_students', 'access_until')) {
    Db::exec('ALTER TABLE batch_students ADD COLUMN access_until DATETIME NULL');
    $log[] = 'batch_students.access_until';
}
Db::exec("CREATE TABLE IF NOT EXISTS course_enrollments (
  id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, batch_id BIGINT UNSIGNED NOT NULL, student_id BIGINT UNSIGNED NOT NULL,
  status ENUM('pending','active','rejected','expired','cancelled') NOT NULL DEFAULT 'pending',
  amount DECIMAL(10,2) NULL, method VARCHAR(40) NULL, txn_ref VARCHAR(80) NULL, note VARCHAR(500) NULL, admin_note VARCHAR(500) NULL,
  requested_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, decided_at DATETIME NULL, decided_by BIGINT UNSIGNED NULL,
  starts_at DATETIME NULL, expires_at DATETIME NULL,
  INDEX idx_enrol_course (batch_id, student_id, status), INDEX idx_enrol_status (status, expires_at),
  FOREIGN KEY (batch_id) REFERENCES batches(id) ON DELETE CASCADE,
  FOREIGN KEY (student_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");
// Open sign-up + per-student subject teachers
if (!$col('subjects', 'teacher_id')) {
    Db::exec('ALTER TABLE subjects ADD COLUMN teacher_id BIGINT UNSIGNED NULL AFTER seq,
              ADD CONSTRAINT fk_subjects_teacher FOREIGN KEY (teacher_id) REFERENCES users(id) ON DELETE SET NULL');
    // The teacher who created a class keeps teaching its subjects until the admin changes them.
    Db::exec("UPDATE subjects s JOIN batches b ON b.id = s.batch_id JOIN users u ON u.id = b.created_by
              SET s.teacher_id = u.id WHERE u.role = 'teacher'");
    $log[] = 'subjects.teacher_id';
}
Db::exec("CREATE TABLE IF NOT EXISTS student_subject_teachers (
  batch_id BIGINT UNSIGNED NOT NULL, subject_id BIGINT UNSIGNED NOT NULL, student_id BIGINT UNSIGNED NOT NULL,
  teacher_id BIGINT UNSIGNED NULL, assigned_by BIGINT UNSIGNED NULL, assigned_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (subject_id, student_id), INDEX idx_sst_teacher (teacher_id, batch_id), INDEX idx_sst_student (student_id, batch_id),
  FOREIGN KEY (batch_id) REFERENCES batches(id) ON DELETE CASCADE,
  FOREIGN KEY (subject_id) REFERENCES subjects(id) ON DELETE CASCADE,
  FOREIGN KEY (student_id) REFERENCES users(id) ON DELETE CASCADE,
  FOREIGN KEY (teacher_id) REFERENCES users(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
$n = Db::exec("UPDATE users SET approval_status = 'approved' WHERE role = 'student' AND approval_status = 'pending'");
if ($n) $log[] = "$n waiting students approved";
Db::exec("UPDATE app_settings SET value = '0' WHERE setting_key = 'student_approval_required'");
foreach (Settings::DEFAULTS as $k => $v) {
    Db::exec('INSERT IGNORE INTO app_settings (setting_key, value) VALUES (?, ?)', [$k, $v ? '1' : '0']);
}
foreach (Settings::TEXT_DEFAULTS as $k => $v) {
    Db::exec('INSERT IGNORE INTO app_settings (setting_key, value) VALUES (?, ?)', [$k, $v]);
}
printf("[%s] migrate_v14 ok: %s\n", date('Y-m-d H:i:s'), implode('; ', $log ?: ['tables checked']));
