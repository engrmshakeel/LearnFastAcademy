<?php
/**
 * Learn Fast Academy v1.6 (stage 1) database upgrade — CLI only, safe to run more than once, additive only
 * (no column or table is dropped, no existing value is changed except widening app_settings.value to TEXT).
 *  - users.username (optional, unique) — sign in with a username as well as mobile / email / roll no.
 *  - user_profiles: father_name, dob, gender, school, guardian_whatsapp, skills, other_skills
 *  - lookups: admin-managed lists (class levels, subjects, course types, freelancing categories, teacher skills)
 *  - batches.course_type_id / category_id / duration_text for paid courses
 *  - audit_log (important admin actions) and notifications (per-user inbox)
 */
declare(strict_types=1);

if (PHP_SAPI !== 'cli') { http_response_code(404); exit; }
require dirname(__DIR__) . '/src/bootstrap.php';

use LFA\{Db, Lookups};

$log = [];
$col = static fn (string $t, string $c) => (bool) Db::value(
    'SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?', [$t, $c]);
$add = static function (string $t, string $c, string $def) use ($col, &$log): void {
    if (!$col($t, $c)) { Db::exec("ALTER TABLE $t ADD COLUMN $c $def"); $log[] = "$t.$c"; }
};

// app_settings.value was VARCHAR(255) but payment instructions may be up to 1000 characters.
if (stripos((string) Db::value("SELECT DATA_TYPE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_settings' AND COLUMN_NAME = 'value'"), 'text') === false) {
    Db::exec('ALTER TABLE app_settings MODIFY value TEXT NOT NULL');
    $log[] = 'app_settings.value TEXT';
}

$add('users', 'username', 'VARCHAR(40) NULL AFTER phone');
if (!Db::value("SELECT 1 FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users' AND INDEX_NAME = 'uq_users_username'")) {
    Db::exec('ALTER TABLE users ADD UNIQUE KEY uq_users_username (username)');
    $log[] = 'uq_users_username';
}
foreach ([
    'father_name' => 'VARCHAR(120) NULL', 'dob' => 'DATE NULL', 'gender' => 'VARCHAR(10) NULL', 'school' => 'VARCHAR(160) NULL',
    'guardian_whatsapp' => 'VARCHAR(20) NULL', 'skills' => 'VARCHAR(500) NULL', 'other_skills' => 'VARCHAR(300) NULL',
] as $c => $def) $add('user_profiles', $c, $def);

Db::exec("CREATE TABLE IF NOT EXISTS lookups (
  id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  kind VARCHAR(30) NOT NULL, name VARCHAR(120) NOT NULL, grp VARCHAR(60) NULL,
  seq INT NOT NULL DEFAULT 0, is_active TINYINT(1) NOT NULL DEFAULT 1,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uq_lookup (kind, name), INDEX idx_lookup_kind (kind, is_active, seq)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");
$seeded = 0;
foreach (Lookups::SEED as $kind => $groups) {
    $seq = 0;
    foreach ($groups as $grp => $names) {
        foreach ($names as $name) {
            $seeded += Db::exec('INSERT IGNORE INTO lookups (kind, name, grp, seq) VALUES (?, ?, ?, ?)', [$kind, $name, $grp ?: null, ++$seq]);
        }
    }
}
if ($seeded) $log[] = "$seeded list item(s) added";

$add('batches', 'course_type_id', 'BIGINT UNSIGNED NULL');
$add('batches', 'category_id', 'BIGINT UNSIGNED NULL');
$add('batches', 'duration_text', 'VARCHAR(60) NULL');
foreach (['fk_batches_course_type' => 'course_type_id', 'fk_batches_category' => 'category_id'] as $fk => $c) {
    if (!Db::value("SELECT 1 FROM information_schema.TABLE_CONSTRAINTS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'batches' AND CONSTRAINT_NAME = ?", [$fk])) {
        Db::exec("ALTER TABLE batches ADD CONSTRAINT $fk FOREIGN KEY ($c) REFERENCES lookups(id) ON DELETE SET NULL");
        $log[] = $fk;
    }
}

Db::exec("CREATE TABLE IF NOT EXISTS audit_log (
  id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT UNSIGNED NULL, action VARCHAR(60) NOT NULL,
  target_type VARCHAR(40) NULL, target_id BIGINT UNSIGNED NULL,
  details TEXT NULL, ip VARCHAR(45) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_audit_time (created_at), INDEX idx_audit_target (target_type, target_id), INDEX idx_audit_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");

Db::exec("CREATE TABLE IF NOT EXISTS notifications (
  id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT UNSIGNED NOT NULL, kind VARCHAR(40) NOT NULL,
  title VARCHAR(190) NOT NULL, body VARCHAR(1000) NULL, link VARCHAR(255) NULL,
  read_at DATETIME NULL, created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_notif_user (user_id, read_at, id),
  FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");

echo '[' . date('Y-m-d H:i:s') . '] migrate_v16 ok: ' . ($log ? implode(', ', $log) : 'tables checked') . PHP_EOL;
