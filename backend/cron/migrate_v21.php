<?php
/**
 * Learn Fast Academy v2.1 upgrade — CLI only, safe to run more than once, additive only.
 *  - users.must_change_password: a student given a temporary password by the admin sets their own at first sign-in.
 *  - users.show_credits: the main admin can hide "About & Credits" for one person (default shown).
 *  - user_profiles.skill_interests: freelancing / professional courses a student wants to learn (sign-up).
 */
declare(strict_types=1);

if (PHP_SAPI !== 'cli') { http_response_code(404); exit; }
require dirname(__DIR__) . '/src/bootstrap.php';

use LFA\Db;

$log = [];
$col = static fn (string $t, string $c) => (bool) Db::value(
    'SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?', [$t, $c]);
foreach ([
    ['users', 'must_change_password', 'TINYINT(1) NOT NULL DEFAULT 0'],
    ['users', 'show_credits', 'TINYINT(1) NOT NULL DEFAULT 1'],
    ['user_profiles', 'skill_interests', 'VARCHAR(500) NULL'],
] as [$t, $c, $def]) {
    if (!$col($t, $c)) { Db::exec("ALTER TABLE $t ADD COLUMN $c $def"); $log[] = "$t.$c"; }
}
echo '[' . date('Y-m-d H:i:s') . '] migrate_v21 ok: ' . ($log ? implode(', ', $log) : 'columns already there') . PHP_EOL;
