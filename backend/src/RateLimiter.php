<?php
declare(strict_types=1);

namespace LFA;

final class RateLimiter
{
    /** Fixed-window limiter stored in MySQL (no Redis on shared hosting). */
    public static function hit(string $bucket, int $max, int $windowSec): void
    {
        $row = Db::one('SELECT hits, window_start FROM rate_limits WHERE bucket = ?', [$bucket]);
        $now = time();
        if (!$row || strtotime($row['window_start']) + $windowSec < $now) {
            Db::exec(
                'REPLACE INTO rate_limits (bucket, hits, window_start) VALUES (?, 1, ?)',
                [$bucket, date('Y-m-d H:i:s', $now)],
            );
            return;
        }
        if ((int) $row['hits'] >= $max) {
            throw new HttpError(429, 'rate_limited', 'Too many attempts. Please wait a minute and try again.');
        }
        Db::exec('UPDATE rate_limits SET hits = hits + 1 WHERE bucket = ?', [$bucket]);
    }
}
