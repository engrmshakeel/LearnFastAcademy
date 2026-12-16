<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Audit, Auth, Db, HttpError, Notify, RateLimiter, Request, Settings, V};

/** Students' discussion room (v1.3): one chat room per tuition batch, moderated by teachers/admin. */
final class DiscussionController
{
    /** GET /discussions?batch_id=&after_id=&before_id= — newest 60, oldest first. */
    public static function index(Request $r): array
    {
        $batchId = (int) ($r->query['batch_id'] ?? 0);
        self::assertRoom($r->user, $batchId);
        $where = 'm.batch_id = ? AND m.user_id NOT IN (SELECT blocked_id FROM discussion_blocks WHERE user_id = ?)'; // v2.5 blocked people are hidden
        $args = [$batchId, (int) $r->user['id']];
        if (($after = (int) ($r->query['after_id'] ?? 0)) > 0) { $where .= ' AND m.id > ?'; $args[] = $after; }
        if (($before = (int) ($r->query['before_id'] ?? 0)) > 0) { $where .= ' AND m.id < ?'; $args[] = $before; }
        $rows = Db::all(
            "SELECT m.*, u.name AS author_name, u.role AS author_role,
                    rm.body AS reply_body, ru.name AS reply_author
             FROM discussion_messages m
             JOIN users u ON u.id = m.user_id
             LEFT JOIN discussion_messages rm ON rm.id = m.reply_to AND rm.is_deleted = 0
             LEFT JOIN users ru ON ru.id = rm.user_id
             WHERE $where ORDER BY m.id DESC LIMIT 60",
            $args,
        );
        $me = (int) $r->user['id'];
        return [
            'can_post' => self::canPost($r->user),
            'blocked' => array_map(static fn ($b) => ['id' => (int) $b['id'], 'name' => $b['name']],
                Db::all('SELECT u.id, u.name FROM discussion_blocks b JOIN users u ON u.id = b.blocked_id WHERE b.user_id = ? ORDER BY u.name', [$me])),
            'messages' => array_reverse(array_map(static fn ($m) => self::map($m, $me), $rows)),
        ];
    }

    public static function create(Request $r): array
    {
        $d = V::check($r->body(), ['batch_id' => 'required|int', 'body' => 'required|max:2000', 'reply_to' => 'int']);
        self::assertRoom($r->user, $d['batch_id']);
        if (!self::canPost($r->user)) throw HttpError::forbidden('This discussion room is read-only for students right now.');
        RateLimiter::hit('disc:' . $r->user['id'], 20, 60);
        if (!empty($d['reply_to']) && !Db::value('SELECT 1 FROM discussion_messages WHERE id = ? AND batch_id = ?', [$d['reply_to'], $d['batch_id']])) {
            $d['reply_to'] = null;
        }
        $id = Db::insert('discussion_messages', [
            'batch_id' => $d['batch_id'], 'user_id' => $r->user['id'], 'body' => $d['body'], 'reply_to' => $d['reply_to'] ?? null,
        ]);
        return self::map(self::one($id), (int) $r->user['id']);
    }

    /** Authors delete their own messages; teachers/admin moderate any. */
    public static function delete(Request $r): ?array
    {
        $m = self::one($r->int('id'));
        if ($r->user['role'] !== 'teacher' && (int) $m['user_id'] !== (int) $r->user['id']) throw HttpError::forbidden();
        Db::exec('UPDATE discussion_messages SET is_deleted = 1, is_pinned = 0 WHERE id = ?', [$m['id']]);
        return null;
    }

    // ------------------------------------------------------------------ v2.5 reports and blocks (Google Play user-content rules)
    /** POST /discussions/{id}/report {reason?} — anyone in the room reports a message; the class teacher or an admin reviews it. */
    public static function report(Request $r): array
    {
        $m = self::one($r->int('id'));
        self::assertRoom($r->user, (int) $m['batch_id']);
        if ((int) $m['user_id'] === (int) $r->user['id']) throw HttpError::validation(['reason' => 'You cannot report your own message — delete it instead.']);
        if ($m['is_deleted']) throw HttpError::validation(['reason' => 'This message was already removed.']);
        $d = V::check($r->body(), ['reason' => 'max:300']);
        RateLimiter::hit('report:' . $r->user['id'], 20, 3600);
        Db::exec('INSERT IGNORE INTO discussion_reports (message_id, reporter_id, reason) VALUES (?, ?, ?)', [$m['id'], $r->user['id'], $d['reason'] ?? null]);
        $teachers = array_map('intval', array_column(Db::all('SELECT DISTINCT teacher_id FROM subjects WHERE batch_id = ? AND teacher_id IS NOT NULL', [$m['batch_id']]), 'teacher_id'));
        if ($teachers) Notify::users($teachers, 'discussion_report', '🚩 A message was reported', 'Open the discussion reports to review it.', '/app/discussion/reports');
        Notify::admins('discussion_report', '🚩 A message was reported', 'Open the discussion reports to review it.', '/app/discussion/reports');
        return ['reported' => true, 'message' => 'Thank you. A teacher or the admin will review this message.'];
    }

    /** POST /discussions/block {user_id} — hide everything this person writes, for me only. Teachers and admins cannot be blocked. */
    public static function block(Request $r): array
    {
        $d = V::check($r->body(), ['user_id' => 'required|int']);
        $u = Db::one('SELECT id, role FROM users WHERE id = ?', [$d['user_id']]) ?? throw HttpError::notFound('Person');
        if ((int) $u['id'] === (int) $r->user['id']) throw HttpError::validation(['user_id' => 'You cannot block yourself.']);
        if ($u['role'] !== 'student') throw HttpError::validation(['user_id' => 'Teachers and the academy cannot be blocked. Report the message instead.']);
        Db::exec('INSERT IGNORE INTO discussion_blocks (user_id, blocked_id) VALUES (?, ?)', [$r->user['id'], $u['id']]);
        return ['blocked' => true];
    }

    /** DELETE /discussions/block/{id} — show that person's messages again. */
    public static function unblock(Request $r): ?array
    {
        Db::exec('DELETE FROM discussion_blocks WHERE user_id = ? AND blocked_id = ?', [$r->user['id'], $r->int('id')]);
        return null;
    }

    /** GET /discussions/reports?status=open|removed|dismissed (teacher/admin) — reports in the classes this person manages. */
    public static function reports(Request $r): array
    {
        $status = in_array($r->query['status'] ?? '', ['open', 'removed', 'dismissed'], true) ? $r->query['status'] : 'open';
        [$scope, $args] = self::reportScope($r->user);
        $rows = Db::all("SELECT rp.id, rp.reason, rp.status, rp.created_at, rp.message_id, m.body, m.is_deleted, m.created_at AS message_at, m.batch_id,
                b.name AS batch_name, a.id AS author_id, a.name AS author_name, x.name AS reporter_name,
                (SELECT COUNT(*) FROM discussion_reports r2 WHERE r2.message_id = rp.message_id) AS report_count
            FROM discussion_reports rp JOIN discussion_messages m ON m.id = rp.message_id JOIN batches b ON b.id = m.batch_id
            JOIN users a ON a.id = m.user_id JOIN users x ON x.id = rp.reporter_id
            WHERE rp.status = ? $scope ORDER BY rp.id DESC LIMIT 200", array_merge([$status], $args));
        return ['open' => (int) Db::value("SELECT COUNT(*) FROM discussion_reports rp JOIN discussion_messages m ON m.id = rp.message_id WHERE rp.status = 'open' $scope", $args),
            'items' => array_map(static fn ($x) => [
                'id' => (int) $x['id'], 'message_id' => (int) $x['message_id'], 'body' => $x['body'], 'message_removed' => (bool) $x['is_deleted'],
                'batch_id' => (int) $x['batch_id'], 'batch_name' => $x['batch_name'], 'author_id' => (int) $x['author_id'], 'author_name' => $x['author_name'],
                'reporter_name' => $x['reporter_name'], 'reason' => $x['reason'], 'status' => $x['status'], 'report_count' => (int) $x['report_count'],
                'created_at' => $x['created_at'], 'message_at' => $x['message_at'],
            ], $rows)];
    }

    /** POST /discussions/reports/{id} {action: remove|dismiss} — remove hides the message for everyone; every report on it is closed. */
    public static function handleReport(Request $r): array
    {
        $rp = Db::one('SELECT rp.*, m.batch_id FROM discussion_reports rp JOIN discussion_messages m ON m.id = rp.message_id WHERE rp.id = ?', [$r->int('id')])
            ?? throw HttpError::notFound('Report');
        Auth::assertBatchAccess($r->user, (int) $rp['batch_id']);
        $d = V::check($r->body(), ['action' => 'required|in:remove,dismiss']);
        $status = $d['action'] === 'remove' ? 'removed' : 'dismissed';
        if ($status === 'removed') Db::exec('UPDATE discussion_messages SET is_deleted = 1, is_pinned = 0 WHERE id = ?', [$rp['message_id']]);
        Db::exec("UPDATE discussion_reports SET status = ?, handled_by = ?, handled_at = NOW() WHERE message_id = ? AND status = 'open'",
            [$status, $r->user['id'], $rp['message_id']]);
        Audit::log($r->user, 'discussion.report_' . $d['action'], 'discussion_message', (int) $rp['message_id'], []);
        return ['ok' => true, 'status' => $status];
    }

    /** Admins see every class; other teachers only the classes they teach. */
    private static function reportScope(array $user): array
    {
        if (!empty($user['is_admin'])) return ['', []];
        $ids = Auth::batchIds($user) ?: [0];
        return [' AND m.batch_id IN (' . implode(',', array_map('intval', $ids)) . ')', []];
    }

    /** POST /discussions/{id}/pin (teacher/admin) toggles a pinned announcement. */
    public static function pin(Request $r): array
    {
        $m = self::one($r->int('id'));
        Db::exec('UPDATE discussion_messages SET is_pinned = 1 - is_pinned WHERE id = ?', [$m['id']]);
        return self::map(self::one((int) $m['id']), (int) $r->user['id']);
    }

    private static function canPost(array $user): bool
    {
        return $user['role'] === 'teacher' || Settings::on('discussion_students_can_post');
    }

    private static function assertRoom(array $user, int $batchId): void
    {
        if ($user['role'] !== 'teacher' && !Settings::on('discussion_enabled')) {
            throw new HttpError(403, 'discussion_closed', 'The discussion room is closed by the academy right now.');
        }
        if ($batchId <= 0) throw HttpError::validation(['batch_id' => 'Choose a batch.']);
        Auth::assertBatchAccess($user, $batchId);
    }

    private static function one(int $id): array
    {
        return Db::one(
            "SELECT m.*, u.name AS author_name, u.role AS author_role, rm.body AS reply_body, ru.name AS reply_author
             FROM discussion_messages m JOIN users u ON u.id = m.user_id
             LEFT JOIN discussion_messages rm ON rm.id = m.reply_to AND rm.is_deleted = 0
             LEFT JOIN users ru ON ru.id = rm.user_id
             WHERE m.id = ?",
            [$id],
        ) ?? throw HttpError::notFound('Message');
    }

    private static function map(array $m, int $me): array
    {
        $deleted = (bool) $m['is_deleted'];
        return [
            'id' => (int) $m['id'],
            'batch_id' => (int) $m['batch_id'],
            'author_id' => (int) $m['user_id'],
            'author_name' => $m['author_name'],
            'author_role' => $m['author_role'],
            'body' => $deleted ? '' : $m['body'],
            'is_deleted' => $deleted,
            'is_pinned' => (bool) $m['is_pinned'],
            'is_mine' => (int) $m['user_id'] === $me,
            'reply_to' => $m['reply_to'] !== null ? (int) $m['reply_to'] : null,
            'reply_preview' => $m['reply_body'] !== null ? mb_substr($m['reply_body'], 0, 120) : null,
            'reply_author' => $m['reply_author'],
            'created_at' => $m['created_at'],
        ];
    }
}
