<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Db, Request, Scope, V};

/** v1.6 notification inbox and the admin audit log. */
final class NotificationController
{
    /** GET /notifications?limit=&offset= → {unread, items:[{id, kind, title, body, link, read, created_at}]} */
    public static function index(Request $r): array
    {
        [$limit, $offset] = Scope::page($r);
        $uid = (int) $r->user['id'];
        // v2.0: Education updates are in-app only. Android apps before 2.0 turn every inbox item into a phone
        // notification, so they do not get these items.
        $hide = preg_match('#LearnFastAcademy/(\d+)\.(\d+)#', (string) $r->header('User-Agent'), $m) && (int) $m[1] < 2 ? " AND kind <> 'edu_updates'" : '';
        try {
            $rows = Db::all("SELECT * FROM notifications WHERE user_id = ?$hide ORDER BY id DESC LIMIT $limit OFFSET $offset", [$uid]);
            $unread = (int) Db::value("SELECT COUNT(*) FROM notifications WHERE user_id = ? AND read_at IS NULL$hide", [$uid]);
        } catch (\PDOException) {
            return ['unread' => 0, 'items' => []];
        }
        return ['unread' => $unread, 'items' => array_map(static fn ($n) => [
            'id' => (int) $n['id'], 'kind' => $n['kind'], 'title' => $n['title'], 'body' => $n['body'], 'link' => $n['link'],
            'read' => $n['read_at'] !== null, 'created_at' => $n['created_at'],
        ], $rows)];
    }

    /** POST /notifications/read {ids?: [..]} — no ids = mark everything read. */
    public static function markRead(Request $r): array
    {
        $d = V::check($r->body(), ['ids' => 'array']);
        $uid = (int) $r->user['id'];
        $ids = array_values(array_filter(array_map('intval', (array) ($d['ids'] ?? [])), static fn ($i) => $i > 0));
        if ($ids) {
            Db::exec('UPDATE notifications SET read_at = NOW() WHERE user_id = ? AND read_at IS NULL AND id IN (' . implode(',', $ids) . ')', [$uid]);
        } else {
            Db::exec('UPDATE notifications SET read_at = NOW() WHERE user_id = ? AND read_at IS NULL', [$uid]);
        }
        return ['unread' => (int) Db::value('SELECT COUNT(*) FROM notifications WHERE user_id = ? AND read_at IS NULL', [$uid])];
    }

    /** GET /admin/audit?action=&limit=&offset= — newest first. */
    public static function audit(Request $r): array
    {
        [$limit, $offset] = Scope::page($r);
        $where = '';
        $args = [];
        if (($a = trim((string) ($r->query['action'] ?? ''))) !== '') { $where = 'WHERE a.action LIKE ?'; $args[] = $a . '%'; }
        $rows = Db::all("SELECT a.*, u.name AS user_name FROM audit_log a LEFT JOIN users u ON u.id = a.user_id $where
                         ORDER BY a.id DESC LIMIT $limit OFFSET $offset", $args);
        return array_map(static fn ($a) => [
            'id' => (int) $a['id'], 'user_id' => $a['user_id'] !== null ? (int) $a['user_id'] : null, 'user_name' => $a['user_name'],
            'action' => $a['action'], 'target_type' => $a['target_type'], 'target_id' => $a['target_id'] !== null ? (int) $a['target_id'] : null,
            'details' => $a['details'] !== null ? json_decode($a['details'], true) : null, 'created_at' => $a['created_at'],
        ], $rows);
    }
}
