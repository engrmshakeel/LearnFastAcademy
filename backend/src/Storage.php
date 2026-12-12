<?php
declare(strict_types=1);

namespace LFA;

/**
 * File storage on the learnfastacademy.site hosting account.
 * Files live in STORAGE_DIR (outside public_html) and are only reachable
 * through authenticated API routes.
 */
final class Storage
{
    /** purpose => allowed MIME types */
    public const ALLOWED = [
        'material' => ['application/pdf'],
        'video' => ['video/mp4', 'video/quicktime', 'video/x-matroska', 'video/webm', 'video/3gpp'],
        'thumbnail' => ['image/jpeg', 'image/png', 'image/webp'],
        'assignment_prompt' => ['application/pdf', 'image/jpeg', 'image/png', 'image/webp'],
        'submission' => ['application/pdf', 'image/jpeg', 'image/png', 'image/webp', 'image/heic'],
        'avatar' => ['image/jpeg', 'image/png', 'image/webp'],
        'import' => ['text/csv', 'application/json', 'text/plain'],
        'payment' => ['image/jpeg', 'image/png', 'image/webp', 'image/heic'], // v1.5 payment screenshots
        'news_image' => ['image/jpeg', 'image/png', 'image/webp', 'image/gif'], // v1.9 News pictures
        'news_video' => ['video/mp4', 'video/quicktime', 'video/webm', 'video/3gpp'], // v1.9 News videos
    ];

    public const MAX_BYTES = [
        'material' => 200 * 1024 * 1024,
        'video' => 2 * 1024 * 1024 * 1024,
        'thumbnail' => 5 * 1024 * 1024,
        'assignment_prompt' => 50 * 1024 * 1024,
        'submission' => 25 * 1024 * 1024,
        'avatar' => 5 * 1024 * 1024,
        'import' => 10 * 1024 * 1024,
        'payment' => 10 * 1024 * 1024,
        'news_image' => 10 * 1024 * 1024,
        'news_video' => 500 * 1024 * 1024,
    ];

    public static function dir(): string
    {
        $d = rtrim((string) Config::get('storage_dir', LFA_ROOT . '/storage'), '/');
        if (!is_dir($d)) mkdir($d, 0750, true);
        return $d;
    }

    public static function assertAllowed(string $purpose, string $mime, int $size): void
    {
        if (!isset(self::ALLOWED[$purpose])) {
            throw HttpError::validation(['purpose' => 'Unknown upload purpose.']);
        }
        if (!in_array($mime, self::ALLOWED[$purpose], true)) {
            throw new HttpError(415, 'unsupported_type', "This file type ($mime) is not allowed here.");
        }
        if ($size <= 0 || $size > self::MAX_BYTES[$purpose]) {
            $mb = intdiv(self::MAX_BYTES[$purpose], 1024 * 1024);
            throw new HttpError(413, 'file_too_large', "File is too large. Maximum is {$mb} MB.");
        }
    }

    /** Detect the real MIME type from the file bytes (do not trust the client). */
    public static function sniff(string $path, string $fallbackName): string
    {
        $mime = (new \finfo(FILEINFO_MIME_TYPE))->file($path) ?: 'application/octet-stream';
        if ($mime === 'text/plain' || $mime === 'application/octet-stream') {
            $ext = strtolower(pathinfo($fallbackName, PATHINFO_EXTENSION));
            $mime = match ($ext) {
                'csv' => 'text/csv',
                'json' => 'application/json',
                'mp4', 'm4v' => 'video/mp4',
                default => $mime,
            };
        }
        return $mime;
    }

    /** Store a single-request multipart upload ($_FILES entry). */
    public static function storeUploaded(array $f, string $purpose, int $ownerId): array
    {
        if (($f['error'] ?? UPLOAD_ERR_NO_FILE) !== UPLOAD_ERR_OK) {
            $msg = match ($f['error'] ?? 4) {
                UPLOAD_ERR_INI_SIZE, UPLOAD_ERR_FORM_SIZE => 'File exceeds the server upload limit. Use chunked upload.',
                UPLOAD_ERR_PARTIAL => 'Upload was interrupted. Please retry.',
                UPLOAD_ERR_NO_FILE => 'No file was received.',
                default => 'Upload failed on the server.',
            };
            throw new HttpError(400, 'upload_failed', $msg);
        }
        $name = self::cleanName($f['name']);
        $mime = self::sniff($f['tmp_name'], $name);
        self::assertAllowed($purpose, $mime, (int) $f['size']);
        $rel = self::newRelPath($purpose, $name);
        $abs = self::dir() . '/' . $rel;
        @mkdir(dirname($abs), 0750, true);
        if (!move_uploaded_file($f['tmp_name'], $abs)) {
            throw new HttpError(500, 'storage_error', 'Could not save the file on the server.');
        }
        return self::record($ownerId, $purpose, $name, $mime, $abs, $rel);
    }

    public static function record(int $ownerId, string $purpose, string $name, string $mime, string $abs, string $rel): array
    {
        $id = Db::insert('files', [
            'owner_id' => $ownerId,
            'purpose' => $purpose,
            'original_name' => $name,
            'mime' => $mime,
            'size_bytes' => filesize($abs),
            'storage_path' => $rel,
            'sha256' => filesize($abs) < 300 * 1024 * 1024 ? hash_file('sha256', $abs) : null,
        ]);
        return self::fileRow($id);
    }

    public static function fileRow(int $id): array
    {
        $f = Db::one('SELECT * FROM files WHERE id = ?', [$id]) ?? throw HttpError::notFound('File');
        return [
            'id' => (int) $f['id'],
            'name' => $f['original_name'],
            'mime' => $f['mime'],
            'size_bytes' => (int) $f['size_bytes'],
            'sha256' => $f['sha256'],
            'purpose' => $f['purpose'],
            'created_at' => $f['created_at'],
        ];
    }

    public static function newRelPath(string $purpose, string $name): string
    {
        $ext = strtolower(pathinfo($name, PATHINFO_EXTENSION)) ?: 'bin';
        return sprintf('%s/%s/%s.%s', $purpose, date('Y/m'), bin2hex(random_bytes(12)), preg_replace('/[^a-z0-9]/', '', $ext));
    }

    public static function cleanName(string $name): string
    {
        $name = preg_replace('/[^\w.\- ()\p{L}]+/u', '_', basename($name)) ?? 'file';
        return mb_substr($name, -150) ?: 'file';
    }

    /**
     * Stream a stored file with HTTP Range support. ExoPlayer seeks and the
     * Android offline downloader resumes partial downloads via Range.
     */
    public static function stream(array $file, bool $asAttachment): void
    {
        Response::$sent = true;
        $abs = self::dir() . '/' . $file['storage_path'];
        if (!is_file($abs)) throw HttpError::notFound('File');
        $size = filesize($abs);
        $start = 0;
        $end = $size - 1;
        $etag = '"' . ($file['sha256'] ? substr($file['sha256'], 0, 32) : md5($file['id'] . $size)) . '"';

        header('Accept-Ranges: bytes');
        header('ETag: ' . $etag);
        header('Content-Type: ' . $file['mime']);
        header('Cache-Control: private, max-age=86400');
        header('X-Content-Type-Options: nosniff');
        $disp = $asAttachment ? 'attachment' : 'inline';
        header("Content-Disposition: $disp; filename=\"" . rawurlencode($file['original_name']) . '"');

        $range = $_SERVER['HTTP_RANGE'] ?? null;
        if ($range && preg_match('/bytes=(\d*)-(\d*)/', $range, $m)) {
            if ($m[1] === '' && $m[2] !== '') {          // suffix range: last N bytes
                $start = max(0, $size - (int) $m[2]);
            } else {
                $start = (int) $m[1];
                if ($m[2] !== '') $end = min((int) $m[2], $size - 1);
            }
            if ($start > $end || $start >= $size) {
                http_response_code(416);
                header("Content-Range: bytes */$size");
                return;
            }
            http_response_code(206);
            header("Content-Range: bytes $start-$end/$size");
        } else {
            http_response_code(200);
        }
        $length = $end - $start + 1;
        header("Content-Length: $length");
        if (($_SERVER['REQUEST_METHOD'] ?? 'GET') === 'HEAD') return;

        @set_time_limit(0);
        while (ob_get_level() > 0) ob_end_clean();
        $fp = fopen($abs, 'rb');
        fseek($fp, $start);
        $remaining = $length;
        while ($remaining > 0 && !feof($fp) && !connection_aborted()) {
            $buf = fread($fp, (int) min(256 * 1024, $remaining));
            echo $buf;
            flush();
            $remaining -= strlen($buf);
        }
        fclose($fp);
    }

    public static function delete(int $fileId): void
    {
        $f = Db::one('SELECT storage_path FROM files WHERE id = ?', [$fileId]);
        if (!$f) return;
        try {
            Db::exec('DELETE FROM files WHERE id = ?', [$fileId]);
        } catch (\PDOException) {
            return; // still referenced elsewhere — keep it
        }
        @unlink(self::dir() . '/' . $f['storage_path']);
    }
}
