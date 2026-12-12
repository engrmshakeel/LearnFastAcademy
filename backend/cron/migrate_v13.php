<?php
/**
 * Learn Fast Academy v1.3 database upgrade (CLI only, safe to run more than once).
 *  - users: 'admin' role, approval_status, whatsapp
 *  - user_profiles, app_settings, discussion_messages tables
 *  - creates (or promotes) the academy admin account for mobile 0318-4097608
 * The admin password is stored only as this bcrypt hash; change it in the app after the first sign-in.
 */
declare(strict_types=1);

if (PHP_SAPI !== 'cli') { http_response_code(404); exit; }
require dirname(__DIR__) . '/src/bootstrap.php';

use LFA\{Db, Settings};

const ADMIN_PHONE = '+923184097608';
const ADMIN_HASH = '$2y$12$j0kyVDTuwXXRmxryngJ.EOwk1j0XBEJ2OOzFdA6doR36zO.BrPql.';

$log = [];
$col = static fn (string $t, string $c) => (bool) Db::value(
    'SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?', [$t, $c]);

Db::exec("ALTER TABLE users MODIFY role ENUM('admin','teacher','student') NOT NULL DEFAULT 'student'");
if (!$col('users', 'whatsapp')) { Db::exec('ALTER TABLE users ADD COLUMN whatsapp VARCHAR(20) NULL AFTER guardian_phone'); $log[] = 'users.whatsapp'; }
if (!$col('users', 'approval_status')) {
    Db::exec("ALTER TABLE users ADD COLUMN approval_status ENUM('approved','pending','rejected') NOT NULL DEFAULT 'approved' AFTER whatsapp");
    $log[] = 'users.approval_status';
}
Db::exec("CREATE TABLE IF NOT EXISTS user_profiles (
  user_id BIGINT UNSIGNED PRIMARY KEY, class_level VARCHAR(60) NULL, subjects VARCHAR(500) NULL,
  preferred_timing VARCHAR(200) NULL, parent_name VARCHAR(120) NULL, area VARCHAR(160) NULL,
  qualification VARCHAR(160) NULL, experience_years TINYINT UNSIGNED NULL, bio VARCHAR(600) NULL,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");
Db::exec("CREATE TABLE IF NOT EXISTS app_settings (
  setting_key VARCHAR(60) PRIMARY KEY, value VARCHAR(255) NOT NULL,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
Db::exec("CREATE TABLE IF NOT EXISTS discussion_messages (
  id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, batch_id BIGINT UNSIGNED NOT NULL, user_id BIGINT UNSIGNED NOT NULL,
  body VARCHAR(2000) NOT NULL, reply_to BIGINT UNSIGNED NULL, is_pinned TINYINT(1) NOT NULL DEFAULT 0,
  is_deleted TINYINT(1) NOT NULL DEFAULT 0, created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_disc_batch (batch_id, id),
  FOREIGN KEY (batch_id) REFERENCES batches(id) ON DELETE CASCADE,
  FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");
foreach (Settings::DEFAULTS as $k => $v) {
    Db::exec('INSERT IGNORE INTO app_settings (setting_key, value) VALUES (?, ?)', [$k, $v ? '1' : '0']);
}

$admin = Db::one('SELECT id, role FROM users WHERE phone = ?', [ADMIN_PHONE]);
if (!$admin) {
    Db::insert('users', ['role' => 'admin', 'name' => 'Academy Admin', 'phone' => ADMIN_PHONE, 'password_hash' => ADMIN_HASH,
        'approval_status' => 'approved', 'is_active' => 1]);
    $log[] = 'admin created';
} elseif ($admin['role'] !== 'admin') {
    // The number already had an account (e.g. the teacher's own): keep its data, make it the admin.
    Db::exec("UPDATE users SET role = 'admin', password_hash = ?, approval_status = 'approved', is_active = 1 WHERE id = ?", [ADMIN_HASH, $admin['id']]);
    Db::exec('UPDATE refresh_tokens SET revoked = 1 WHERE user_id = ?', [$admin['id']]);
    $log[] = "account #{$admin['id']} ({$admin['role']}) promoted to admin";
} else {
    $log[] = 'admin already exists (unchanged)';
}
printf("[%s] migrate_v13 ok: %s\n", date('Y-m-d H:i:s'), implode('; ', $log ?: ['nothing to change']));
