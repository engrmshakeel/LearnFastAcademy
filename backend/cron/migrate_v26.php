<?php
/**
 * Learn Fast Academy v2.6 upgrade (short sign-up, profile reminders, Freelancing Courses by interest) — CLI only,
 * safe to run more than once, additive only.
 *  - user_profiles.freelance_interest: 1 = show Freelancing Courses, 0 = hide them, NULL = never asked (older accounts keep seeing them).
 *  - user_profiles.quran_interests: Arabic / Quran courses a student wants to learn, or a teacher can teach.
 */
declare(strict_types=1);

if (PHP_SAPI !== 'cli') { http_response_code(404); exit; }
require dirname(__DIR__) . '/src/bootstrap.php';

use LFA\Db;

$log = [];
$cols = [
    'freelance_interest' => 'TINYINT(1) NULL',
    'quran_interests' => 'VARCHAR(300) NULL',
];
foreach ($cols as $col => $type) {
    if (!Db::value("SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'user_profiles' AND COLUMN_NAME = ?", [$col])) {
        Db::exec("ALTER TABLE user_profiles ADD COLUMN $col $type");
        $log[] = "user_profiles.$col";
    }
}
echo $log ? 'Added: ' . implode(', ', $log) . "\n" : "Nothing to do (already applied).\n";
echo "v2.6 migration done.\n";
