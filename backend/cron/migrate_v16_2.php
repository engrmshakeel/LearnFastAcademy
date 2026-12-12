<?php
/**
 * Learn Fast Academy v1.6 stage 2 upgrade — CLI only, safe to run more than once, additive only.
 *  - user_permissions: per-user permission overrides (missing row = default, so nobody loses anything on upgrade).
 */
declare(strict_types=1);

if (PHP_SAPI !== 'cli') { http_response_code(404); exit; }
require dirname(__DIR__) . '/src/bootstrap.php';

use LFA\Db;

$existed = (bool) Db::value("SELECT 1 FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'user_permissions'");
Db::exec("CREATE TABLE IF NOT EXISTS user_permissions (
  user_id BIGINT UNSIGNED NOT NULL, perm VARCHAR(40) NOT NULL, allowed TINYINT(1) NOT NULL,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (user_id, perm),
  FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");

echo '[' . date('Y-m-d H:i:s') . '] migrate_v16_2 ok: ' . ($existed ? 'tables checked' : 'user_permissions') . PHP_EOL;
