<?php
declare(strict_types=1);

namespace LFA;

/**
 * v1.6 per-user notification inbox (table `notifications`). The web app and the Android app read it with
 * GET /notifications. Sending a notification never breaks the action that triggered it.
 */
final class Notify
{
    /** @param int|list<int> $userIds */
    public static function users(int|array $userIds, string $kind, string $title, ?string $body = null, ?string $link = null): void
    {
        $ids = array_values(array_unique(array_map('intval', (array) $userIds)));
        if (!$ids) return;
        try {
            foreach ($ids as $id) {
                Db::insert('notifications', [
                    'user_id' => $id, 'kind' => mb_substr($kind, 0, 40), 'title' => mb_substr($title, 0, 190),
                    'body' => $body !== null ? mb_substr($body, 0, 1000) : null, 'link' => $link !== null ? mb_substr($link, 0, 255) : null,
                ]);
            }
        } catch (\Throwable) {
            // not migrated yet
        }
    }

    /** Every active admin and co-admin. */
    public static function admins(string $kind, string $title, ?string $body = null, ?string $link = null): void
    {
        try {
            $ids = array_column(Db::all("SELECT id FROM users WHERE is_active = 1 AND (role = 'admin' OR (role = 'teacher' AND extended_access = 1))"), 'id');
        } catch (\Throwable) {
            return;
        }
        self::users(array_map('intval', $ids), $kind, $title, $body, $link);
    }

    /** v1.9: every active, approved user with one of the roles (News, new courses, academy-wide notices). */
    public static function everyone(string $kind, string $title, ?string $body = null, ?string $link = null, array $roles = ['student', 'teacher']): void
    {
        try {
            $in = implode(',', array_fill(0, count($roles), '?'));
            $ids = array_column(Db::all("SELECT id FROM users WHERE is_active = 1 AND approval_status = 'approved' AND role IN ($in)", $roles), 'id');
        } catch (\Throwable) {
            return;
        }
        self::users(array_map('intval', $ids), $kind, $title, $body, $link);
    }

    /** Active students of a class or course. */
    public static function batchStudents(int $batchId, string $kind, string $title, ?string $body = null, ?string $link = null): void
    {
        $ids = array_column(Db::all(
            "SELECT bs.student_id FROM batch_students bs JOIN users u ON u.id = bs.student_id
             WHERE bs.batch_id = ? AND u.is_active = 1 AND (bs.access_until IS NULL OR bs.access_until > NOW())", [$batchId]), 'student_id');
        self::users(array_map('intval', $ids), $kind, $title, $body, $link);
    }
}
