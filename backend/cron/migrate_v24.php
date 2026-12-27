<?php
/**
 * Learn Fast Academy v2.4 upgrade — CLI only, safe to run more than once, additive only.
 *  - materials.is_archived, videos.is_archived: an admin can archive study material from Admin → Content library.
 *    Archived items are hidden from students but kept (teachers and admins still see them and can restore them).
 */
declare(strict_types=1);

if (PHP_SAPI !== 'cli') { http_response_code(404); exit; }
require dirname(__DIR__) . '/src/bootstrap.php';

use LFA\Db;

$log = [];
$col = static fn (string $t, string $c) => (bool) Db::value(
    'SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?', [$t, $c]);
foreach (['materials', 'videos'] as $t) {
    if (!$col($t, 'is_archived')) { Db::exec("ALTER TABLE $t ADD COLUMN is_archived TINYINT(1) NOT NULL DEFAULT 0"); $log[] = "$t.is_archived"; }
}
echo '[' . date('Y-m-d H:i:s') . '] migrate_v24 ok: ' . ($log ? implode(', ', $log) : 'columns already there') . PHP_EOL;
