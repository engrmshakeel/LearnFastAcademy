<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Auth, Db, HttpError, Request, V};

/** Lightweight per-chapter Q&A threads. */
final class DoubtController
{
    private static function chapterBatch(int $chapterId): int
    {
        return (int) (Db::value('SELECT s.batch_id FROM chapters c JOIN subjects s ON s.id = c.subject_id WHERE c.id = ?', [$chapterId])
            ?? throw HttpError::notFound('Chapter'));
    }

    public static function index(Request $r): array
    {
        $cid = $r->int('id');
        Auth::assertBatchAccess($r->user, self::chapterBatch($cid));
        return array_map([self::class, 'map'], Db::all(
            'SELECT d.id, d.title, d.body, d.is_resolved, d.created_at, u.name AS author_name, u.role AS author_role,
                    (SELECT COUNT(*) FROM doubt_replies x WHERE x.doubt_id = d.id) AS reply_count
             FROM doubts d JOIN users u ON u.id = d.author_id WHERE d.chapter_id = ?
             ORDER BY d.is_resolved, d.created_at DESC',
            [$cid],
        ));
    }

    private static function map(array $d): array
    {
        $out = [
            'id' => (int) $d['id'], 'chapter_id' => isset($d['chapter_id']) ? (int) $d['chapter_id'] : null,
            'title' => $d['title'], 'body' => $d['body'], 'is_resolved' => (bool) $d['is_resolved'],
            'created_at' => $d['created_at'], 'author_name' => $d['author_name'], 'author_role' => $d['author_role'],
            'reply_count' => (int) ($d['reply_count'] ?? 0),
        ];
        if (isset($d['replies'])) {
            $out['replies'] = array_map(fn($x) => ['id' => (int) $x['id'], 'body' => $x['body'], 'created_at' => $x['created_at'],
                'author_name' => $x['author_name'], 'author_role' => $x['author_role']], $d['replies']);
            $out['reply_count'] = count($out['replies']);
        }
        return $out;
    }

    public static function create(Request $r): array
    {
        $cid = $r->int('id');
        Auth::assertBatchAccess($r->user, self::chapterBatch($cid));
        $d = V::check($r->body(), ['title' => 'required|max:190', 'body' => 'required|max:5000']);
        $id = Db::insert('doubts', $d + ['chapter_id' => $cid, 'author_id' => $r->user['id']]);
        $r->params['id'] = (string) $id;
        return self::show($r);
    }

    public static function show(Request $r): array
    {
        $d = self::find($r);
        $d['replies'] = Db::all(
            'SELECT x.id, x.body, x.created_at, u.name AS author_name, u.role AS author_role
             FROM doubt_replies x JOIN users u ON u.id = x.author_id WHERE x.doubt_id = ? ORDER BY x.created_at',
            [$d['id']],
        );
        return self::map($d);
    }

    public static function reply(Request $r): array
    {
        $d = self::find($r);
        $v = V::check($r->body(), ['body' => 'required|max:5000']);
        Db::insert('doubt_replies', ['doubt_id' => $d['id'], 'author_id' => $r->user['id'], 'body' => $v['body']]);
        return self::show($r);
    }

    public static function resolve(Request $r): array
    {
        $d = self::find($r);
        if (!Auth::teaches($r->user, self::chapterBatch((int) $d['chapter_id'])) && (int) $d['author_id'] !== (int) $r->user['id']) throw HttpError::forbidden();
        Db::update('doubts', (int) $d['id'], ['is_resolved' => $r->input('is_resolved', true) ? 1 : 0]);
        return self::show($r);
    }

    public static function delete(Request $r): ?array
    {
        $d = self::find($r);
        if (!Auth::teaches($r->user, self::chapterBatch((int) $d['chapter_id'])) && (int) $d['author_id'] !== (int) $r->user['id']) throw HttpError::forbidden();
        Db::exec('DELETE FROM doubts WHERE id = ?', [$d['id']]);
        return null;
    }

    private static function find(Request $r): array
    {
        $d = Db::one(
            'SELECT d.*, u.name AS author_name, u.role AS author_role FROM doubts d JOIN users u ON u.id = d.author_id WHERE d.id = ?',
            [$r->int('id')],
        ) ?? throw HttpError::notFound('Doubt');
        Auth::assertBatchAccess($r->user, self::chapterBatch((int) $d['chapter_id']));
        return $d;
    }
}
