<?php
/**
 * Learn Fast Academy v2.3 upgrade — CLI only, safe to run more than once, additive only.
 *  - edu_removed: links of Education updates an admin deleted (or the automatic clean-up removed), so the
 *    collector never brings them back. Forgotten after 60 days.
 *  - The "keep approved updates for … days" choice is a normal text setting (edu_keep_approved_days, default 120).
 */
declare(strict_types=1);

if (PHP_SAPI !== 'cli') { http_response_code(404); exit; }
require dirname(__DIR__) . '/src/bootstrap.php';

use LFA\Db;

Db::exec('CREATE TABLE IF NOT EXISTS edu_removed (
  url_hash   CHAR(40) NOT NULL PRIMARY KEY,
  removed_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX (removed_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci');
echo '[' . date('Y-m-d H:i:s') . '] migrate_v23 ok: edu_removed ready' . PHP_EOL;
