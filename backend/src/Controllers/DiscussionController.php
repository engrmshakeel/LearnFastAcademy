<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Auth, Db, HttpError, RateLimiter, Request, Settings, V};

/** Students' discussion room (v1.3): one chat room per tuition batch, moderated by teachers/admin. */
final class DiscussionController
{
    /** GET /discussions?batch_id=&after_id=&before_id= — newest 60, oldest first. */
    public static function index(Request $r): array
    {
        $batchId = (int) ($r->query['batch_id'] ?? 0);
        self::assertRoom($r->user, $batchId);
        $where = 'm.batch_id = ?';
        $args = [$batchId];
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
