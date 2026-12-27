<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Audit, Citations, Db, HttpError, Perms, Request, Storage, V};

/**
 * v2.4 Admin → Content library: every book, note, PDF and video uploaded by any teacher, across all classes.
 * Search and filter, edit the details, archive (hidden from students, kept) or delete (typed title). Needs the
 * "academics.manage" permission (main admin always).
 */
final class ContentController
{
    private const TYPES = ['material', 'video'];

    /** GET /admin/content?type=all|material|video&status=active|archived|all&batch_id=&teacher_id=&q=&page= */
    public static function index(Request $r): array
    {
        Perms::require($r->user, 'academics.manage');
        $q = $r->query;
        $type = in_array($q['type'] ?? '', self::TYPES, true) ? $q['type'] : 'all';
        $status = in_array($q['status'] ?? '', ['active', 'archived', 'all'], true) ? $q['status'] : 'all';
        $page = max(1, (int) ($q['page'] ?? 1));
        $limit = 50;
        $where = [];
        $args = [];
        if ($status !== 'all') { $where[] = 'x.is_archived = ?'; $args[] = $status === 'archived' ? 1 : 0; }
        if (!empty($q['batch_id'])) { $where[] = 'x.batch_id = ?'; $args[] = (int) $q['batch_id']; }
        if (!empty($q['teacher_id'])) { $where[] = 'x.created_by = ?'; $args[] = (int) $q['teacher_id']; }
        if (trim((string) ($q['q'] ?? '')) !== '') { $where[] = '(x.title LIKE ? OR x.description LIKE ?)'; $like = '%' . trim((string) $q['q']) . '%'; array_push($args, $like, $like); }
        $w = $where ? 'WHERE ' . implode(' AND ', $where) : '';
        $parts = [];
        $partArgs = [];
        if ($type !== 'video') {
            $parts[] = "SELECT 'material' AS type, x.id, x.kind, x.title, x.description, x.author, x.batch_id, x.subject_id, x.chapter_id,
                x.created_by, x.created_at, x.is_archived, x.file_id, NULL AS duration_sec, f.size_bytes
                FROM materials x JOIN files f ON f.id = x.file_id $w";
            $partArgs = array_merge($partArgs, $args);
        }
        if ($type !== 'material') {
            $parts[] = "SELECT 'video' AS type, x.id, 'video' AS kind, x.title, x.description, NULL AS author, x.batch_id, x.subject_id, x.chapter_id,
                x.created_by, x.created_at, x.is_archived, x.file_id, x.duration_sec, f.size_bytes
                FROM videos x JOIN files f ON f.id = x.file_id $w";
            $partArgs = array_merge($partArgs, $args);
        }
        $union = implode(' UNION ALL ', $parts);
        $off = ($page - 1) * $limit;
        $rows = Db::all("SELECT c.*, b.name AS batch_name, s.name AS subject_name, ch.title AS chapter_title, u.name AS teacher_name
            FROM ($union) c LEFT JOIN batches b ON b.id = c.batch_id LEFT JOIN subjects s ON s.id = c.subject_id
            LEFT JOIN chapters ch ON ch.id = c.chapter_id LEFT JOIN users u ON u.id = c.created_by
            ORDER BY c.created_at DESC, c.id DESC LIMIT " . ($limit + 1) . " OFFSET $off", $partArgs);
        $more = count($rows) > $limit;
        $tot = Db::one("SELECT COUNT(*) AS n, COALESCE(SUM(size_bytes), 0) AS bytes, COALESCE(SUM(is_archived), 0) AS archived FROM ($union) c", $partArgs);
        return [
            'items' => array_map([self::class, 'map'], array_slice($rows, 0, $limit)),
            'page' => $page, 'has_more' => $more,
            'total' => (int) $tot['n'], 'total_bytes' => (int) $tot['bytes'], 'archived' => (int) $tot['archived'],
            'batches' => array_map(static fn ($b) => ['id' => (int) $b['id'], 'name' => $b['name']],
                Db::all('SELECT DISTINCT b.id, b.name FROM batches b WHERE b.id IN (SELECT batch_id FROM materials UNION SELECT batch_id FROM videos) ORDER BY b.name')),
            'teachers' => array_map(static fn ($u) => ['id' => (int) $u['id'], 'name' => $u['name']],
                Db::all('SELECT DISTINCT u.id, u.name FROM users u WHERE u.id IN (SELECT created_by FROM materials UNION SELECT created_by FROM videos) ORDER BY u.name')),
        ];
    }

    /** PATCH /admin/content/{type}/{id} {title?, description?, author?, is_archived?} */
    public static function update(Request $r): array
    {
        Perms::require($r->user, 'academics.manage');
        [$type, $table, $row] = self::row($r);
        $rules = ['title' => 'min:2|max:190', 'description' => 'max:5000', 'is_archived' => 'bool'] + ($type === 'material' ? ['author' => 'max:190'] : []);
        $d = V::check($r->body(), $rules);
        $d = array_intersect_key($d, $rules);
        if (!$d) throw HttpError::validation(['title' => 'Nothing to change.']);
        Db::update($table, (int) $row['id'], $d);
        $action = isset($d['is_archived']) && count($d) === 1 ? ($d['is_archived'] ? 'content.archive' : 'content.restore') : 'content.update';
        Audit::log($r->user, $action, $type, (int) $row['id'], ['title' => $row['title'], 'fields' => array_keys($d)]);
        return self::one($type, (int) $row['id']);
    }

    /** DELETE /admin/content/{type}/{id}?confirm_title= — removes the item and its file. The title must be typed. */
    public static function delete(Request $r): array
    {
        Perms::require($r->user, 'academics.manage');
        [$type, $table, $row] = self::row($r);
        if (trim((string) ($r->query['confirm_title'] ?? '')) !== trim((string) $row['title'])) {
            throw new HttpError(409, 'confirm_delete', 'Type the exact title to confirm.');
        }
        Db::exec("DELETE FROM $table WHERE id = ?", [$row['id']]);
        Citations::deleteFor($type, (int) $row['id']);
        Storage::delete((int) $row['file_id']);
        if ($type === 'video' && $row['thumbnail_file_id']) Storage::delete((int) $row['thumbnail_file_id']);
        Audit::log($r->user, 'content.delete', $type, (int) $row['id'], ['title' => $row['title'], 'batch_id' => (int) $row['batch_id']]);
        return ['deleted' => true, 'type' => $type, 'id' => (int) $row['id']];
    }

    // ------------------------------------------------------------------ helpers
    /** @return array{0:string,1:string,2:array} */
    private static function row(Request $r): array
    {
        $type = (string) ($r->params['type'] ?? '');
        if (!in_array($type, self::TYPES, true)) throw HttpError::notFound('Content');
        $table = $type === 'material' ? 'materials' : 'videos';
        $row = Db::one("SELECT * FROM $table WHERE id = ?", [$r->int('id')]) ?? throw HttpError::notFound($type === 'material' ? 'Material' : 'Video');
        return [$type, $table, $row];
    }

    private static function one(string $type, int $id): array
    {
        $sql = $type === 'material'
            ? "SELECT 'material' AS type, x.id, x.kind, x.title, x.description, x.author, x.batch_id, x.subject_id, x.chapter_id, x.created_by, x.created_at, x.is_archived, x.file_id, NULL AS duration_sec, f.size_bytes FROM materials x JOIN files f ON f.id = x.file_id WHERE x.id = ?"
            : "SELECT 'video' AS type, x.id, 'video' AS kind, x.title, x.description, NULL AS author, x.batch_id, x.subject_id, x.chapter_id, x.created_by, x.created_at, x.is_archived, x.file_id, x.duration_sec, f.size_bytes FROM videos x JOIN files f ON f.id = x.file_id WHERE x.id = ?";
        $c = Db::one("SELECT c.*, b.name AS batch_name, s.name AS subject_name, ch.title AS chapter_title, u.name AS teacher_name
            FROM ($sql) c LEFT JOIN batches b ON b.id = c.batch_id LEFT JOIN subjects s ON s.id = c.subject_id
            LEFT JOIN chapters ch ON ch.id = c.chapter_id LEFT JOIN users u ON u.id = c.created_by", [$id]);
        return self::map($c);
    }

    private static function map(array $c): array
    {
        return [
            'type' => $c['type'], 'id' => (int) $c['id'], 'kind' => $c['kind'], 'title' => $c['title'],
            'description' => $c['description'], 'author' => $c['author'],
            'batch_id' => (int) $c['batch_id'], 'batch_name' => $c['batch_name'], 'subject_name' => $c['subject_name'], 'chapter_title' => $c['chapter_title'],
            'teacher_id' => (int) $c['created_by'], 'teacher_name' => $c['teacher_name'], 'created_at' => $c['created_at'],
            'is_archived' => (bool) $c['is_archived'], 'file_id' => (int) $c['file_id'],
            'duration_sec' => $c['duration_sec'] !== null ? (int) $c['duration_sec'] : null, 'size_bytes' => (int) $c['size_bytes'],
        ];
    }
}
