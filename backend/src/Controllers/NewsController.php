<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Audit, Db, HttpError, Notify, Perms, Request, V};

/**
 * v1.9 News: the admin posts articles with pictures and a video (uploaded, or a YouTube / web link). Every signed-in
 * student and teacher can read published posts. Publishing a post sends everyone an in-app notification, which the
 * Android app also shows on the phone.
 */
final class NewsController
{
    private const RULES = [
        'title' => 'required|min:3|max:190', 'body' => 'max:20000', 'video_url' => 'max:500',
        'media_file_ids' => 'array', 'is_published' => 'bool', 'is_pinned' => 'bool',
    ];

    /** GET /news?limit=&before= — published posts (admins also see drafts with ?all=1) */
    public static function index(Request $r): array
    {
        $staff = !empty($r->user['is_admin']) && !empty($r->query['all']);
        $limit = max(1, min(50, (int) ($r->query['limit'] ?? 20)));
        $where = $staff ? '1 = 1' : 'n.is_published = 1';
        $args = [];
        if (!empty($r->query['before'])) { $where .= ' AND n.id < ?'; $args[] = (int) $r->query['before']; }
        $rows = Db::all(self::SQL . " WHERE $where ORDER BY n.is_pinned DESC, COALESCE(n.published_at, n.created_at) DESC, n.id DESC LIMIT $limit", $args);
        return array_map([self::class, 'map'], $rows);
    }

    /** GET /news/{id} */
    public static function show(Request $r): array
    {
        $n = Db::one(self::SQL . ' WHERE n.id = ?', [$r->int('id')]);
        if (!$n || (!(int) $n['is_published'] && empty($r->user['is_admin']))) throw HttpError::notFound('News post');
        return self::map($n);
    }

    /** POST /news (admin with news.manage) */
    public static function create(Request $r): array
    {
        Perms::require($r->user, 'news.manage');
        $d = self::valid(V::check($r->body(), self::RULES), true);
        $media = $d['media_file_ids'] ?? [];
        unset($d['media_file_ids']);
        $publish = !empty($d['is_published']);
        $id = Db::tx(static function () use ($d, $media, $r, $publish) {
            $id = Db::insert('news_posts', $d + ['created_by' => $r->user['id'], 'published_at' => $publish ? date('Y-m-d H:i:s') : null]);
            self::setMedia($id, $media);
            return $id;
        });
        Audit::log($r->user, 'news.create', 'news', $id, ['title' => $d['title'], 'published' => $publish]);
        if ($publish) self::announce($id, $d['title'], $d['body'] ?? '');
        $r->params['id'] = (string) $id;
        return self::show($r);
    }

    /** PATCH /news/{id} */
    public static function update(Request $r): array
    {
        Perms::require($r->user, 'news.manage');
        $id = $r->int('id');
        $old = Db::one('SELECT * FROM news_posts WHERE id = ?', [$id]) ?? throw HttpError::notFound('News post');
        $rules = self::RULES;
        $rules['title'] = 'min:3|max:190';
        $d = self::valid(V::check($r->body(), $rules), false);
        $media = array_key_exists('media_file_ids', $d) ? ($d['media_file_ids'] ?? []) : null;
        unset($d['media_file_ids']);
        $firstPublish = !empty($d['is_published']) && !(int) $old['is_published'] && $old['published_at'] === null;
        if ($firstPublish) $d['published_at'] = date('Y-m-d H:i:s');
        Db::tx(static function () use ($id, $d, $media) {
            if ($d) Db::update('news_posts', $id, $d);
            if ($media !== null) self::setMedia($id, $media);
        });
        Audit::log($r->user, 'news.update', 'news', $id, array_keys($d));
        if ($firstPublish) self::announce($id, $d['title'] ?? $old['title'], $d['body'] ?? $old['body'] ?? '');
        return self::show($r);
    }

    /** DELETE /news/{id} */
    public static function delete(Request $r): ?array
    {
        Perms::require($r->user, 'news.manage');
        $n = Db::one('SELECT id, title FROM news_posts WHERE id = ?', [$r->int('id')]) ?? throw HttpError::notFound('News post');
        Db::exec('DELETE FROM news_posts WHERE id = ?', [$n['id']]);
        Audit::log($r->user, 'news.delete', 'news', (int) $n['id'], ['title' => $n['title']]);
        return null;
    }

    // ------------------------------------------------------------------ helpers
    private const SQL = 'SELECT n.*, u.name AS author_name FROM news_posts n LEFT JOIN users u ON u.id = n.created_by';

    private static function valid(array $d, bool $create): array
    {
        $errors = [];
        if (isset($d['title'])) $d['title'] = trim($d['title']);
        if (isset($d['body'])) $d['body'] = trim(str_replace("\r\n", "\n", $d['body']));
        if (isset($d['video_url'])) {
            $d['video_url'] = trim($d['video_url']) ?: null;
            if ($d['video_url'] !== null && !preg_match('#^https://[^\s<>"]+$#i', $d['video_url'])) $errors['video_url'] = 'Paste a full https:// link (YouTube or another video page).';
        }
        if (array_key_exists('media_file_ids', $d)) {
            $ids = array_values(array_unique(array_map('intval', (array) $d['media_file_ids'])));
            if (count($ids) > 12) $errors['media_file_ids'] = 'Up to 12 pictures and videos per post.';
            elseif ($ids) {
                $in = implode(',', array_fill(0, count($ids), '?'));
                $ok = Db::all("SELECT id FROM files WHERE id IN ($in) AND purpose IN ('news_image', 'news_video')", $ids);
                if (count($ok) !== count($ids)) $errors['media_file_ids'] = 'Upload the pictures again.';
            }
            $d['media_file_ids'] = $ids;
        }
        if ($create && trim((string) ($d['body'] ?? '')) === '' && empty($d['media_file_ids']) && empty($d['video_url'])) {
            $errors['body'] = 'Write something, or add a picture or video.';
        }
        if ($errors) throw HttpError::validation($errors);
        foreach (['is_published', 'is_pinned'] as $k) if (isset($d[$k])) $d[$k] = $d[$k] ? 1 : 0;
        return $d;
    }

    private static function setMedia(int $postId, array $fileIds): void
    {
        Db::exec('DELETE FROM news_media WHERE post_id = ?', [$postId]);
        foreach (array_values($fileIds) as $i => $fid) {
            Db::exec('INSERT INTO news_media (post_id, file_id, seq) VALUES (?, ?, ?)', [$postId, $fid, $i]);
        }
    }

    private static function announce(int $id, string $title, string $body): void
    {
        $short = mb_strlen($body) > 140 ? rtrim(mb_substr($body, 0, 137)) . '…' : $body;
        Notify::everyone('news', '📰 ' . $title, $short !== '' ? $short : null, '/app/news/' . $id);
    }

    public static function map(array $n): array
    {
        $media = Db::all('SELECT f.id, f.mime, f.purpose, f.original_name, f.size_bytes FROM news_media m JOIN files f ON f.id = m.file_id
                          WHERE m.post_id = ? ORDER BY m.seq', [$n['id']]);
        $body = (string) ($n['body'] ?? '');
        return [
            'id' => (int) $n['id'], 'title' => $n['title'], 'body' => $body,
            'summary' => mb_strlen($body) > 220 ? rtrim(mb_substr($body, 0, 217)) . '…' : $body,
            'video_url' => $n['video_url'], 'youtube_id' => self::youtubeId($n['video_url']),
            'media' => array_map(static fn ($f) => ['file_id' => (int) $f['id'], 'kind' => $f['purpose'] === 'news_video' ? 'video' : 'image',
                'mime' => $f['mime'], 'name' => $f['original_name'], 'size' => isset($f['size_bytes']) ? (int) $f['size_bytes'] : null], $media),
            'is_published' => (bool) $n['is_published'], 'is_pinned' => (bool) $n['is_pinned'],
            'published_at' => $n['published_at'], 'created_at' => $n['created_at'], 'updated_at' => $n['updated_at'],
            'author_name' => $n['author_name'] ?? null,
        ];
    }

    public static function youtubeId(?string $url): ?string
    {
        if (!$url) return null;
        return preg_match('#(?:youtube\.com/(?:watch\?(?:.*&)?v=|embed/|shorts/|live/)|youtu\.be/)([A-Za-z0-9_-]{11})#', $url, $m) ? $m[1] : null;
    }
}
