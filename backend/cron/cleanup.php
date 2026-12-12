<?php
/**
 * Learn Fast Academy — daily housekeeping.
 *
 * Run from cron (CLI only):  php /path/to/cron/cleanup.php
 * Removes stale rate-limit buckets, dead refresh tokens,
 * abandoned chunked uploads and their temporary parts. Never touches real
 * user files (PDFs, videos, submissions).
 */
declare(strict_types=1);

if (PHP_SAPI !== 'cli') {
    http_response_code(404);
    exit;
}

require dirname(__DIR__) . '/src/bootstrap.php';

use LFA\{Db, Storage};

$started = microtime(true);
$out = [];

// 1. Rate-limit buckets whose window started over a day ago (all windows are shorter).
$out['rate_limits'] = Db::exec(
    'DELETE FROM rate_limits WHERE window_start < NOW() - INTERVAL 1 DAY'
);

// 2. Refresh tokens: expired, or revoked more than 7 days ago (kept briefly for reuse detection).
$out['refresh_tokens'] = Db::exec(
    'DELETE FROM refresh_tokens
      WHERE expires_at < NOW()
         OR (revoked = 1 AND created_at < NOW() - INTERVAL 7 DAY)'
);

// 3. Abandoned chunked uploads: mark expired open sessions as aborted.
$out['uploads_aborted'] = Db::exec(
    "UPDATE upload_sessions SET status = 'aborted' WHERE status = 'open' AND expires_at < NOW()"
);

// 4. Remove temp chunk folders that no longer belong to an open session,
//    or that are older than 3 days whatever their state.
$tmpRoot = Storage::dir() . '/tmp';
$removed = 0;
if (is_dir($tmpRoot)) {
    $open = array_flip(array_column(
        Db::all("SELECT id FROM upload_sessions WHERE status = 'open'"), 'id'
    ));
    foreach (scandir($tmpRoot) ?: [] as $name) {
        if ($name === '.' || $name === '..' || !preg_match('/^[a-f0-9]{32}$/', $name)) continue;
        $dir = "$tmpRoot/$name";
        if (!is_dir($dir)) continue;
        $stale = filemtime($dir) < time() - 3 * 86400;
        if (isset($open[$name]) && !$stale) continue;
        foreach (glob("$dir/*.part") ?: [] as $p) @unlink($p);
        if (@rmdir($dir)) $removed++;
    }
}
$out['tmp_dirs_removed'] = $removed;

// 5. Finished/aborted upload session rows older than 7 days.
$out['upload_sessions'] = Db::exec(
    "DELETE FROM upload_sessions
      WHERE status IN ('complete','aborted') AND expires_at < NOW() - INTERVAL 7 DAY"
);

// 5. v1.4 paid courses: mark finished enrolments expired, drop memberships whose access ended.
\LFA\Controllers\CourseController::expireDue();

$parts = [];
foreach ($out as $k => $v) $parts[] = "$k=$v";
printf("[%s] cleanup ok %s (%.2fs)\n", date('Y-m-d H:i:s'), implode(' ', $parts), microtime(true) - $started);
