<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Auth, Citations, Db, HttpError, Request, Scope, Storage, V};

/** Books, notes and PDFs stored on the hosting cloud. */
final class MaterialController
{
    private const RULES = [
        'batch_id' => 'required|int', 'subject_id' => 'int', 'chapter_id' => 'int',
        'kind' => 'required|in:book,note,pdf', 'title' => 'required|max:190', 'author' => 'max:190',
        'publisher' => 'max:190', 'edition' => 'max:60', 'description' => 'max:5000',
        'file_id' => 'required|int', 'page_count' => 'int', 'seq' => 'int',
    ];

    public static function index(Request $r): array
    {
        [$where, $p] = Scope::where($r, 'm');
        if ($r->user['role'] === 'student') $where .= ($where ? ' AND' : 'WHERE') . ' m.is_archived = 0'; // v2.4
        if (!empty($r->query['kind'])) {
            $where .= ($where ? ' AND' : 'WHERE') . ' m.kind = ?';
            $p[] = $r->query['kind'];
        }
        if (!empty($r->query['q'])) {
            $where .= ($where ? ' AND' : 'WHERE') . ' (m.title LIKE ? OR m.author LIKE ?)';
            $p[] = '%' . $r->query['q'] . '%';
            $p[] = '%' . $r->query['q'] . '%';
        }
        $rows = Db::all(
            "SELECT m.*, f.size_bytes, f.sha256, s.name AS subject_name, c.title AS chapter_title
             FROM materials m JOIN files f ON f.id = m.file_id
             LEFT JOIN subjects s ON s.id = m.subject_id LEFT JOIN chapters c ON c.id = m.chapter_id
             $where ORDER BY m.seq, m.created_at DESC",
            $p,
        );
        $cites = Citations::forOwners('material', array_column($rows, 'id'));
        return array_map(static fn($m) => self::map($m, $cites[(int) $m['id']] ?? []), $rows);
    }

    public static function show(Request $r): array
    {
        $m = self::find($r->int('id'));
        Auth::assertBatchAccess($r->user, (int) $m['batch_id']);
        if ($r->user['role'] === 'student' && (int) $m['is_archived']) throw HttpError::notFound('Material'); // v2.4
        return self::map($m, Citations::forOwners('material', [$m['id']])[(int) $m['id']] ?? []);
    }

    public static function create(Request $r): array
    {
        $d = V::check($r->body(), self::RULES);
        Auth::assertBatchAccess($r->user, $d['batch_id']);
        Scope::assertHierarchy($d['batch_id'], $d['subject_id'] ?? null, $d['chapter_id'] ?? null);
        $file = Db::one("SELECT * FROM files WHERE id = ? AND mime = 'application/pdf'", [$d['file_id']]);
        if (!$file) throw HttpError::validation(['file_id' => 'Upload a PDF file first.']);
        $id = Db::tx(static function () use ($d, $r) {
            $id = Db::insert('materials', $d + ['created_by' => $r->user['id']]);
            Citations::replace('material', $id, $r->input('citations'));
            return $id;
        });
        $r->params['id'] = (string) $id;
        return self::show($r);
    }

    public static function update(Request $r): array
    {
        Auth::guardRow($r->user, 'materials', $r->int('id'));
        $id = $r->int('id');
        $m = self::find($id);
        $rules = array_map(fn($x) => str_replace('required|', '', $x), self::RULES);
        $d = V::check($r->body(), $rules);
        Scope::assertHierarchy((int) ($d['batch_id'] ?? $m['batch_id']), $d['subject_id'] ?? null, $d['chapter_id'] ?? null);
        Db::tx(static function () use ($id, $d, $r, $m) {
            Db::update('materials', $id, $d);
            Citations::replace('material', $id, $r->input('citations'));
            if (isset($d['file_id']) && (int) $d['file_id'] !== (int) $m['file_id']) Storage::delete((int) $m['file_id']);
        });
        return self::show($r);
    }

    public static function delete(Request $r): ?array
    {
        Auth::guardRow($r->user, 'materials', $r->int('id'));
        $m = self::find($r->int('id'));
        Db::exec('DELETE FROM materials WHERE id = ?', [$m['id']]);
        Citations::deleteFor('material', (int) $m['id']);
        Storage::delete((int) $m['file_id']);
        return null;
    }

    private static function find(int $id): array
    {
        return Db::one(
            'SELECT m.*, f.size_bytes, f.sha256, s.name AS subject_name, c.title AS chapter_title
             FROM materials m JOIN files f ON f.id = m.file_id
             LEFT JOIN subjects s ON s.id = m.subject_id LEFT JOIN chapters c ON c.id = m.chapter_id
             WHERE m.id = ?',
            [$id],
        ) ?? throw HttpError::notFound('Material');
    }

    private static function map(array $m, array $citations): array
    {
        return [
            'id' => (int) $m['id'], 'batch_id' => (int) $m['batch_id'],
            'subject_id' => $m['subject_id'] ? (int) $m['subject_id'] : null, 'subject_name' => $m['subject_name'],
            'chapter_id' => $m['chapter_id'] ? (int) $m['chapter_id'] : null, 'chapter_title' => $m['chapter_title'],
            'kind' => $m['kind'], 'title' => $m['title'], 'author' => $m['author'], 'publisher' => $m['publisher'],
            'edition' => $m['edition'], 'description' => $m['description'],
            'file_id' => (int) $m['file_id'], 'size_bytes' => (int) $m['size_bytes'], 'sha256' => $m['sha256'],
            'page_count' => $m['page_count'] !== null ? (int) $m['page_count'] : null,
            'seq' => (int) $m['seq'], 'updated_at' => $m['updated_at'], 'citations' => $citations,
            'is_archived' => !empty($m['is_archived']), // v2.4
        ];
    }
}
