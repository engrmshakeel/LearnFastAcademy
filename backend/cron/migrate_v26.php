<?php
/**
 * Learn Fast Academy v2.6 upgrade (short sign-up, teachers in before approval) — CLI only, safe to run more than once, additive only.
 *  - users.show_freelancing: show Freelancing Courses to this person. Existing accounts keep seeing them (default 1);
 *    new students choose on the sign-up form and can change it in their profile.
 */
declare(strict_types=1);

if (PHP_SAPI !== 'cli') { http_response_code(404); exit; }
require dirname(__DIR__) . '/src/bootstrap.php';

use LFA\Db;

$log = [];
if (!Db::value("SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users' AND COLUMN_NAME = 'show_freelancing'")) {
    Db::exec('ALTER TABLE users ADD COLUMN show_freelancing TINYINT(1) NOT NULL DEFAULT 1');
    $log[] = 'users.show_freelancing';
}
echo '[' . date('Y-m-d H:i:s') . '] migrate_v26 ok' . ($log ? ': ' . implode(', ', $log) : ': nothing to do') . PHP_EOL;
