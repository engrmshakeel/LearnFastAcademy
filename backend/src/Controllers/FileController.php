<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Auth, Config, Db, HttpError, Request, Storage, V};

/**
 * Uploads to and downloads from the learnfastacademy.site hosting cloud.
 *  - Small files (PDF pages, photos): POST /files (multipart: file, purpose)
 *  - Large files (videos, books):    POST /uploads → PUT /uploads/{id}/chunks/{n} → POST /uploads/{id}/complete
 *  - Download/stream:                GET /files/{id}/content  (Bearer or ?st=signed token; supports Range)
 */
final class FileController
{
    public static function upload(Request $r): array
    {
        $purpose = (string) ($_POST['purpose'] ?? '');
        self::assertPurposeAllowed($r->user, $purpose);
        $f = $_FILES['file'] ?? throw new HttpError(400, 'upload_failed', 'No file was received.');
        return Storage::storeUploaded($f, $purpose, (int) $r->user['id']);
    }

    public static function initChunked(Request $r): array
    {
        $d = V::check($r->body(), [
            'purpose' => 'required|max:30', 'file_name' => 'required|max:255',
            'mime' => 'required|max:100', 'total_bytes' => 'required|int',
        ]);
        self::assertPurposeAllowed($r->user, $d['purpose']);
        Storage::assertAllowed($d['purpose'], $d['mime'], $d['total_bytes']);
        $chunk = (int) Config::get('chunk_bytes', 8 * 1024 * 1024);
        $total = (int) ceil($d['total_bytes'] / $chunk);
        $id = bin2hex(random_bytes(16));
        Db::insert('upload_sessions', [
            'id' => $id, 'user_id' => $r->user['id'], 'purpose' => $d['purpose'],
            'original_name' => Storage::cleanName($d['file_name']), 'mime' => $d['mime'],
            'total_bytes' => $d['total_bytes'], 'chunk_bytes' => $chunk, 'total_chunks' => $total,
            'received_mask' => str_repeat('0', $total),
            'expires_at' => date('Y-m-d H:i:s', time() + 86400 * 2),
        ]);
        @mkdir(self::tmpDir($id), 0750, true);
        return self::sessionPayload(self::session($r, $id));
    }

    /** Resuming clients call this to learn which chunks are missing. */
    public static function chunkStatus(Request $r): array
    {
        return self::sessionPayload(self::session($r, $r->params['id']));
    }

    /** Raw body = chunk bytes. Idempotent: re-sending a chunk overwrites it. */
    public static function putChunk(Request $r): array
    {
        $s = self::session($r, $r->params['id']);
        if ($s['status'] !== 'open') throw new HttpError(409, 'upload_closed', 'This upload is already finished.');
        $index = $r->int('index');
        if ($index < 0 || $index >= (int) $s['total_chunks']) throw HttpError::validation(['index' => 'Chunk index out of range.']);
        $expected = $index === $s['total_chunks'] - 1
            ? $s['total_bytes'] - $s['chunk_bytes'] * ($s['total_chunks'] - 1)
            : (int) $s['chunk_bytes'];
        $path = self::tmpDir($s['id']) . "/$index.part";
        $in = fopen('php://input', 'rb');
        $out = fopen($path, 'wb');
        $bytes = stream_copy_to_stream($in, $out);
        fclose($in);
        fclose($out);
        if ($bytes !== (int) $expected) {
            @unlink($path);
            throw new HttpError(400, 'chunk_size_mismatch', "Chunk $index was incomplete ($bytes of $expected bytes). Retrying…");
        }
        // Mark received (row lock prevents concurrent mask overwrites)
        Db::tx(static function () use ($s, $index) {
            $mask = Db::value('SELECT received_mask FROM upload_sessions WHERE id = ? FOR UPDATE', [$s['id']]);
            $mask[$index] = '1';
            Db::exec('UPDATE upload_sessions SET received_mask = ? WHERE id = ?', [$mask, $s['id']]);
        });
        return self::sessionPayload(self::session($r, $s['id']));
    }

    public static function completeChunked(Request $r): array
    {
        $s = self::session($r, $r->params['id']);
        if ($s['status'] === 'complete') return Storage::fileRow((int) $s['file_id']);
        if (str_contains($s['received_mask'], '0')) {
            throw new HttpError(409, 'chunks_missing', 'Some parts of the file are missing. Resuming upload…');
        }
        @set_time_limit(0);
        $rel = Storage::newRelPath($s['purpose'], $s['original_name']);
        $abs = Storage::dir() . '/' . $rel;
        @mkdir(dirname($abs), 0750, true);
        $out = fopen($abs, 'wb');
        for ($i = 0; $i < $s['total_chunks']; $i++) {
            $part = self::tmpDir($s['id']) . "/$i.part";
            $in = fopen($part, 'rb');
            stream_copy_to_stream($in, $out);
            fclose($in);
        }
        fclose($out);
        $mime = Storage::sniff($abs, $s['original_name']);
        try {
            Storage::assertAllowed($s['purpose'], $mime, filesize($abs));
        } catch (HttpError $e) {
            @unlink($abs);
            throw $e;
        }
        $file = Storage::record((int) $s['user_id'], $s['purpose'], $s['original_name'], $mime, $abs, $rel);
        Db::exec("UPDATE upload_sessions SET status = 'complete', file_id = ? WHERE id = ?", [$file['id'], $s['id']]);
        self::rmTmp($s['id']);
        return $file;
    }

    public static function abortChunked(Request $r): ?array
    {
        $s = self::session($r, $r->params['id']);
        Db::exec("UPDATE upload_sessions SET status = 'aborted' WHERE id = ?", [$s['id']]);
        self::rmTmp($s['id']);
        return null;
    }

    public static function meta(Request $r): array
    {
        $f = self::accessible($r->user, $r->int('id'));
        return Storage::fileRow((int) $f['id']);
    }

    /** A plain URL the player/downloader can use without custom headers. */
    public static function signedUrl(Request $r): array
    {
        $f = self::accessible($r->user, $r->int('id'));
        $token = Auth::streamToken((int) $f['id'], (int) $r->user['id']);
        return [
            'url' => rtrim((string) Config::get('base_url'), '/') . "/files/{$f['id']}/content?st=" . rawurlencode($token),
            'expires_in' => (int) Config::get('stream_ttl_sec', 21600),
            'mime' => $f['mime'],
            'size_bytes' => (int) $f['size_bytes'],
        ];
    }

    public static function content(Request $r): ?array
    {
        $user = Auth::authenticate($r);
        if (!$user && isset($r->query['st'])) {
            $uid = Auth::verifyStreamToken($r->int('id'), (string) $r->query['st']);
            $row = $uid ? Db::one('SELECT * FROM users WHERE id = ? AND is_active = 1', [$uid]) : null;
            $user = $row && Auth::mayUseApp($row) ? Auth::effective($row) : null; // v2.6: waiting teachers watch free courses too
        }
        if (!$user) throw new HttpError(401, 'unauthenticated', 'This link has expired. Please reopen the lesson.');
        $f = self::accessible($user, $r->int('id'));
        Storage::stream($f, isset($r->query['download']));
        return null;
    }

    // ---------------------------------------------------------------------
    /** Teachers can read every file; students only their own or ones attached to their batches. */
    public static function accessible(array $user, int $fileId): array
    {
        $f = Db::one('SELECT * FROM files WHERE id = ?', [$fileId]) ?? throw HttpError::notFound('File');
        if ((int) $f['owner_id'] === (int) $user['id']) return $f;
        // v1.5: payment screenshots are private to the payer and the academy admins.
        if ($f['purpose'] === 'payment') {
            if (!empty($user['is_admin'])) return $f;
            throw HttpError::forbidden('You do not have access to this file.');
        }
        if ($user['role'] === 'teacher') return $f;
        // v1.9: pictures and videos of published News posts are for every signed-in user
        if (in_array($f['purpose'], ['news_image', 'news_video'], true)
            && Db::value('SELECT 1 FROM news_media m JOIN news_posts n ON n.id = m.post_id WHERE m.file_id = ? AND n.is_published = 1 LIMIT 1', [$fileId])) {
            return $f;
        }
        $batches = Auth::batchIds($user) ?: [0];
        $in = implode(',', $batches);
        $ok = Db::value(
            "SELECT 1 FROM materials WHERE file_id = :f AND batch_id IN ($in) AND is_archived = 0
             UNION SELECT 1 FROM videos WHERE (file_id = :f2 OR thumbnail_file_id = :f3) AND batch_id IN ($in) AND is_archived = 0
             UNION SELECT 1 FROM assignments WHERE prompt_file_id = :f4 AND batch_id IN ($in)
             LIMIT 1",
            ['f' => $fileId, 'f2' => $fileId, 'f3' => $fileId, 'f4' => $fileId],
        );
        if (!$ok) throw HttpError::forbidden('You do not have access to this file.');
        return $f;
    }

    private static function assertPurposeAllowed(array $user, string $purpose): void
    {
        $studentAllowed = ['submission', 'avatar', 'payment'];
        if ($user['role'] === 'student' && !in_array($purpose, $studentAllowed, true)) {
            throw HttpError::forbidden('Students can only upload assignment submissions and payment screenshots.');
        }
        if (!isset(Storage::ALLOWED[$purpose])) throw HttpError::validation(['purpose' => 'Unknown upload purpose.']);
    }

    private static function session(Request $r, string $id): array
    {
        if (!preg_match('/^[a-f0-9]{32}$/', $id)) throw HttpError::notFound('Upload');
        $s = Db::one('SELECT * FROM upload_sessions WHERE id = ? AND user_id = ?', [$id, $r->user['id']]);
        if (!$s) throw HttpError::notFound('Upload');
        if (strtotime($s['expires_at']) < time() && $s['status'] === 'open') {
            throw new HttpError(410, 'upload_expired', 'This upload expired. Please start again.');
        }
        foreach (['total_bytes', 'chunk_bytes', 'total_chunks'] as $k) $s[$k] = (int) $s[$k];
        return $s;
    }

    private static function sessionPayload(array $s): array
    {
        $missing = [];
        for ($i = 0; $i < strlen($s['received_mask']); $i++) if ($s['received_mask'][$i] === '0') $missing[] = $i;
        return [
            'upload_id' => $s['id'], 'status' => $s['status'], 'chunk_bytes' => $s['chunk_bytes'],
            'total_chunks' => $s['total_chunks'], 'missing_chunks' => $missing,
            'file_id' => $s['file_id'] !== null ? (int) $s['file_id'] : null,
        ];
    }

    private static function tmpDir(string $id): string
    {
        return Storage::dir() . "/tmp/$id";
    }

    private static function rmTmp(string $id): void
    {
        $dir = self::tmpDir($id);
        foreach (glob("$dir/*.part") ?: [] as $p) @unlink($p);
        @rmdir($dir);
    }
}
