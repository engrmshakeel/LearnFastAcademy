<?php
declare(strict_types=1);

namespace LFA;

final class Response
{
    public static function json(mixed $data, int $status = 200): void
    {
        http_response_code($status);
        header('Content-Type: application/json; charset=utf-8');
        header('Cache-Control: no-store');
        echo json_encode($data, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES | JSON_PRESERVE_ZERO_FRACTION);
    }

    public static function error(HttpError $e): void
    {
        $err = ['code' => $e->errorCode, 'message' => $e->getMessage()];
        if ($e->fields) $err['fields'] = $e->fields;
        if ($e->status === 429) header('Retry-After: 60');
        self::json(['error' => $err], $e->status);
    }

    /** Set when a handler has already written its own body (CSV, file stream). */
    public static bool $sent = false;

    public static function csv(string $filename, array $header, iterable $rows): void
    {
        self::$sent = true;
        http_response_code(200);
        header('Content-Type: text/csv; charset=utf-8');
        header('Content-Disposition: attachment; filename="' . $filename . '"');
        $out = fopen('php://output', 'w');
        fwrite($out, "\xEF\xBB\xBF"); // UTF-8 BOM so Excel opens Urdu text correctly
        fputcsv($out, $header);
        foreach ($rows as $r) fputcsv($out, $r);
        fclose($out);
    }
}
