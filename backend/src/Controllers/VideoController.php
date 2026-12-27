<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Auth, Citations, Db, HttpError, Request, Scope, Storage, V};

/** Video lessons uploaded by the teacher; streamed (Range) or downloaded offline by students. */
final class VideoController
{
    private const RULES = [
        'batch_id' => 'required|int', 'subject_id' => 'int', 'chapter_id' => 'int',
        'title' => 'required|max:190', 'description' => 'max:5000', 'file_id' => 'required|int',
        'thumbnail_file_id' => 'int', 'duration_sec' => 'int', 'width' => 'int', 'height' => 'int',
        'allow_download' => 'bool', 'seq' => 'int',
    ];

    public static function index(Request $r): array
    {
        [$where, $p] = Scope::where($r, 'v');
        if ($r->user['role'] === 'student') $where .= ($where ? ' AND' : 'WHERE') . ' v.is_archived = 0'; // v2.4
        $rows = Db::all(
            "SELECT v.*, f.size_bytes, f.mime, s.name AS subject_name, c.title AS chapter_title,
                    vp.position_sec AS my_position, vp.completed AS my_completed
             FROM videos v JOIN files f ON f.id = v.file_id
             LEFT JOIN subjects s ON s.id = v.subject_id LEFT JOIN chapters c ON c.id = v.chapter_id
             LEFT JOIN video_progress vp ON vp.video_id = v.id AND vp.user_id = ?
             $where ORDER BY v.seq, v.created_at DESC",
            array_merge([$r->user['id']], $p),
        );
        return self::hydrate($rows);
    }

    public static function show(Request $r): array
    {
        $rows = Db::all(
            'SELECT v.*, f.size_bytes, f.mime, s.name AS subject_name, c.title AS chapter_title,
                    vp.position_sec AS my_position, vp.completed AS my_completed
             FROM videos v JOIN files f ON f.id = v.file_id
             LEFT JOIN subjects s ON s.id = v.subject_id LEFT JOIN chapters c ON c.id = v.chapter_id
             LEFT JOIN video_progress vp ON vp.video_id = v.id AND vp.user_id = ?
             WHERE v.id = ?',
            [$r->user['id'], $r->int('id')],
        );
        if (!$rows || ($r->user['role'] === 'student' && (int) $rows[0]['is_archived'])) throw HttpError::notFound('Video'); // v2.4
        Auth::assertBatchAccess($r->user, (int) $rows[0]['batch_id']);
        return self::hydrate($rows)[0];
    }

    public static function create(Request $r): array
    {
        $d = V::check($r->body(), self::RULES);
        Auth::assertBatchAccess($r->user, $d['batch_id']);
        Scope::assertHierarchy($d['batch_id'], $d['subject_id'] ?? null, $d['chapter_id'] ?? null);
        if (!Db::value("SELECT 1 FROM files WHERE id = ? AND purpose = 'video'", [$d['file_id']])) {
            throw HttpError::validation(['file_id' => 'Upload the video file first.']);
        }
        $id = Db::tx(static function () use ($d, $r) {
            $id = Db::insert('videos', $d + ['created_by' => $r->user['id']]);
            self::saveMarkers($id, $r->input('markers'));
            Citations::replace('video', $id, $r->input('citations'));
            return $id;
        });
        $r->params['id'] = (string) $id;
        return self::show($r);
    }

    public static function update(Request $r): array
    {
        Auth::guardRow($r->user, 'videos', $r->int('id'));
        $id = $r->int('id');
        $old = Db::one('SELECT * FROM videos WHERE id = ?', [$id]) ?? throw HttpError::notFound('Video');
        $d = V::check($r->body(), array_map(fn($x) => str_replace('required|', '', $x), self::RULES));
        Db::tx(static function () use ($id, $d, $r, $old) {
            Db::update('videos', $id, $d);
            self::saveMarkers($id, $r->input('markers'));
            Citations::replace('video', $id, $r->input('citations'));
            if (isset($d['file_id']) && (int) $d['file_id'] !== (int) $old['file_id']) Storage::delete((int) $old['file_id']);
        });
        return self::show($r);
    }

    public static function delete(Request $r): ?array
    {
        Auth::guardRow($r->user, 'videos', $r->int('id'));
        $v = Db::one('SELECT * FROM videos WHERE id = ?', [$r->int('id')]) ?? throw HttpError::notFound('Video');
        Db::exec('DELETE FROM videos WHERE id = ?', [$v['id']]);
        Citations::deleteFor('video', (int) $v['id']);
        Storage::delete((int) $v['file_id']);
        if ($v['thumbnail_file_id']) Storage::delete((int) $v['thumbnail_file_id']);
        return null;
    }

    /** Resume position sync (called every ~15 s by the player and on pause/exit). */
    public static function saveProgress(Request $r): array
    {
        $d = V::check($r->body(), ['position_sec' => 'required|int', 'completed' => 'bool']);
        $vid = $r->int('id');
        $batch = Db::value('SELECT batch_id FROM videos WHERE id = ?', [$vid]) ?? throw HttpError::notFound('Video');
        Auth::assertBatchAccess($r->user, (int) $batch);
        Db::exec(
            'INSERT INTO video_progress (user_id, video_id, position_sec, completed) VALUES (?, ?, ?, ?)
             ON DUPLICATE KEY UPDATE position_sec = VALUES(position_sec), completed = GREATEST(completed, VALUES(completed))',
            [$r->user['id'], $vid, max(0, $d['position_sec']), $d['completed'] ?? 0],
        );
        return ['ok' => true];
    }

    private static function saveMarkers(int $videoId, mixed $markers): void
    {
        if (!is_array($markers)) return;
        Db::exec('DELETE FROM video_markers WHERE video_id = ?', [$videoId]);
        foreach ($markers as $m) {
            if (empty($m['title'])) continue;
            Db::insert('video_markers', [
                'video_id' => $videoId, 'title' => mb_substr((string) $m['title'], 0, 190),
                'position_sec' => max(0, (int) ($m['position_sec'] ?? 0)),
            ]);
        }
    }

    private static function hydrate(array $rows): array
    {
        $ids = array_map('intval', array_column($rows, 'id'));
        $markers = [];
        if ($ids) {
            foreach (Db::all('SELECT * FROM video_markers WHERE video_id IN (' . implode(',', $ids) . ') ORDER BY position_sec') as $m) {
                $markers[(int) $m['video_id']][] = ['title' => $m['title'], 'position_sec' => (int) $m['position_sec']];
            }
        }
        $cites = Citations::forOwners('video', $ids);
        return array_map(static fn($v) => [
            'id' => (int) $v['id'], 'batch_id' => (int) $v['batch_id'],
            'subject_id' => $v['subject_id'] ? (int) $v['subject_id'] : null, 'subject_name' => $v['subject_name'],
            'chapter_id' => $v['chapter_id'] ? (int) $v['chapter_id'] : null, 'chapter_title' => $v['chapter_title'],
            'title' => $v['title'], 'description' => $v['description'],
            'file_id' => (int) $v['file_id'], 'mime' => $v['mime'], 'size_bytes' => (int) $v['size_bytes'],
            'thumbnail_file_id' => $v['thumbnail_file_id'] ? (int) $v['thumbnail_file_id'] : null,
            'duration_sec' => $v['duration_sec'] !== null ? (int) $v['duration_sec'] : null,
            'allow_download' => (bool) $v['allow_download'], 'seq' => (int) $v['seq'], 'is_archived' => !empty($v['is_archived']), // v2.4
            'markers' => $markers[(int) $v['id']] ?? [], 'citations' => $cites[(int) $v['id']] ?? [],
            'my_position_sec' => (int) ($v['my_position'] ?? 0), 'my_completed' => (bool) ($v['my_completed'] ?? false),
            'created_at' => $v['created_at'],
        ], $rows);
    }
}
