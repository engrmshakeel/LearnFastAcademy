<?php
/**
 * Learn Fast Academy v1.5 database upgrade (CLI only, safe to run more than once).
 *  - payment screenshots: files.purpose 'payment'; course_enrollments.proof_file_id, ocr_json, expected_amount,
 *    free_request (teachers asking for free access)
 *  - teacher_access: paid-course access granted to a teacher (view only, not teaching)
 *  - teacher_requests: a teacher asks the admin to add / remove a student or to teach a subject
 *  - every subject has a teacher: subjects without one get the class creator
 */
declare(strict_types=1);

if (PHP_SAPI !== 'cli') { http_response_code(404); exit; }
require dirname(__DIR__) . '/src/bootstrap.php';

use LFA\Db;

$log = [];
$col = static fn (string $t, string $c) => (bool) Db::value(
    'SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?', [$t, $c]);

$purpose = (string) Db::value("SELECT COLUMN_TYPE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'files' AND COLUMN_NAME = 'purpose'");
if (!str_contains($purpose, "'payment'")) {
    Db::exec("ALTER TABLE files MODIFY purpose ENUM('material','video','thumbnail','assignment_prompt','submission','avatar','import','payment') NOT NULL");
    $log[] = 'files.purpose payment';
}
foreach ([
    'proof_file_id' => 'BIGINT UNSIGNED NULL',
    'ocr_json' => 'TEXT NULL',
    'expected_amount' => 'DECIMAL(10,2) NULL',
    'free_request' => 'TINYINT(1) NOT NULL DEFAULT 0',
] as $c => $def) {
    if (!$col('course_enrollments', $c)) { Db::exec("ALTER TABLE course_enrollments ADD COLUMN $c $def"); $log[] = "course_enrollments.$c"; }
}
if (!Db::value("SELECT 1 FROM information_schema.TABLE_CONSTRAINTS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'course_enrollments' AND CONSTRAINT_NAME = 'fk_enrol_proof'")) {
    Db::exec('ALTER TABLE course_enrollments ADD CONSTRAINT fk_enrol_proof FOREIGN KEY (proof_file_id) REFERENCES files(id) ON DELETE SET NULL');
    $log[] = 'fk_enrol_proof';
}
Db::exec("CREATE TABLE IF NOT EXISTS teacher_access (
  batch_id BIGINT UNSIGNED NOT NULL, teacher_id BIGINT UNSIGNED NOT NULL,
  access_until DATETIME NULL, granted_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (batch_id, teacher_id), INDEX idx_ta_teacher (teacher_id),
  FOREIGN KEY (batch_id) REFERENCES batches(id) ON DELETE CASCADE,
  FOREIGN KEY (teacher_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
Db::exec("CREATE TABLE IF NOT EXISTS teacher_requests (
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");

// Every subject has a teacher: fill gaps with the class creator (teacher or admin).
$n = Db::exec("UPDATE subjects s JOIN batches b ON b.id = s.batch_id JOIN users u ON u.id = b.created_by
               SET s.teacher_id = u.id WHERE s.teacher_id IS NULL AND u.role IN ('teacher', 'admin') AND u.is_active = 1");
if ($n) $log[] = "$n subject(s) given their class creator as teacher";

echo '[' . date('Y-m-d H:i:s') . '] migrate_v15 ok: ' . ($log ? implode(', ', $log) : 'tables checked') . PHP_EOL;
