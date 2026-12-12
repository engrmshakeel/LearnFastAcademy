<?php
declare(strict_types=1);

namespace LFA;

/** Structured PDF book citations attachable to materials, videos, assignments, questions. */
final class Citations
{
    public static function forOwners(string $type, array $ids): array
    {
        if (!$ids) return [];
        $in = implode(',', array_fill(0, count($ids), '?'));
        $rows = Db::all(
            "SELECT * FROM citations WHERE owner_type = ? AND owner_id IN ($in) ORDER BY id",
            array_merge([$type], array_values($ids)),
        );
        $out = [];
        foreach ($rows as $r) $out[(int) $r['owner_id']][] = self::map($r);
        return $out;
    }

    public static function map(array $r): array
    {
        return [
            'id' => (int) $r['id'],
            'material_id' => $r['material_id'] !== null ? (int) $r['material_id'] : null,
            'book_title' => $r['book_title'],
            'author' => $r['author'],
            'publisher' => $r['publisher'],
            'chapter_label' => $r['chapter_label'],
            'page' => $r['page'] !== null ? (int) $r['page'] : null,
            'video_id' => $r['video_id'] !== null ? (int) $r['video_id'] : null,
            'timestamp_sec' => $r['timestamp_sec'] !== null ? (int) $r['timestamp_sec'] : null,
            'note' => $r['note'],
        ];
    }

    /** Replace the full citation list of an owner (called on create/update when "citations" is sent). */
    public static function replace(string $type, int $ownerId, ?array $list): void
    {
        if ($list === null) return;
        Db::exec('DELETE FROM citations WHERE owner_type = ? AND owner_id = ?', [$type, $ownerId]);
        foreach ($list as $i => $c) {
            if (!is_array($c)) continue;
            $materialId = isset($c['material_id']) ? (int) $c['material_id'] : null;
            $title = trim((string) ($c['book_title'] ?? ''));
            if ($materialId && $title === '') {
                $title = (string) Db::value('SELECT title FROM materials WHERE id = ?', [$materialId]);
            }
            if ($title === '') throw HttpError::validation(["citations.$i.book_title" => 'Book title is required.']);
            Db::insert('citations', [
                'owner_type' => $type,
                'owner_id' => $ownerId,
                'material_id' => $materialId ?: null,
                'book_title' => mb_substr($title, 0, 190),
                'author' => $c['author'] ?? null,
                'publisher' => $c['publisher'] ?? null,
                'chapter_label' => $c['chapter_label'] ?? null,
                'page' => isset($c['page']) ? max(1, (int) $c['page']) : null,
                'video_id' => isset($c['video_id']) ? (int) $c['video_id'] : null,
                'timestamp_sec' => isset($c['timestamp_sec']) ? max(0, (int) $c['timestamp_sec']) : null,
                'note' => isset($c['note']) ? mb_substr((string) $c['note'], 0, 255) : null,
            ]);
        }
    }

    public static function deleteFor(string $type, int $ownerId): void
    {
        Db::exec('DELETE FROM citations WHERE owner_type = ? AND owner_id = ?', [$type, $ownerId]);
    }
}
