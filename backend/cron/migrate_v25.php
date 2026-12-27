<?php
/**
 * Learn Fast Academy v2.5 upgrade (Google Play readiness) — CLI only, safe to run more than once, additive only.
 *  - users.deleted_at: set when a person deletes their own account (the row stays, anonymised, so fee records keep a link).
 *  - account_deletion_requests: requests sent from the public /delete-account page by people who cannot sign in.
 *  - discussion_reports: messages reported in a class discussion room, reviewed by the class teacher or an admin.
 *  - discussion_blocks: people a user chose not to see in discussion rooms.
 */
declare(strict_types=1);

if (PHP_SAPI !== 'cli') { http_response_code(404); exit; }
require dirname(__DIR__) . '/src/bootstrap.php';

use LFA\Db;

$log = [];
if (!Db::value("SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users' AND COLUMN_NAME = 'deleted_at'")) {
    Db::exec('ALTER TABLE users ADD COLUMN deleted_at DATETIME NULL');
    $log[] = 'users.deleted_at';
}
Db::exec("CREATE TABLE IF NOT EXISTS account_deletion_requests (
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");
Db::exec("CREATE TABLE IF NOT EXISTS discussion_reports (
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");
Db::exec("CREATE TABLE IF NOT EXISTS discussion_blocks (
  user_id     BIGINT UNSIGNED NOT NULL,
  blocked_id  BIGINT UNSIGNED NOT NULL,
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (user_id, blocked_id),
  FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
  FOREIGN KEY (blocked_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");
// Google Play Billing (Play edition): the Play product of each paid course, and every purchase token we accepted (each only once)
if (!Db::value("SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'batches' AND COLUMN_NAME = 'play_product_id'")) {
    Db::exec('ALTER TABLE batches ADD COLUMN play_product_id VARCHAR(100) NULL');
    $log[] = 'batches.play_product_id';
}
Db::exec("CREATE TABLE IF NOT EXISTS play_purchases (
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");
echo '[' . date('Y-m-d H:i:s') . '] migrate_v25 ok: ' . ($log ? implode(', ', $log) . ', ' : '') . 'deletion requests, discussion reports and blocks ready' . PHP_EOL;
