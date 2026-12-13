<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Config, Db, Request};

final class MetaController
{
    public static function health(Request $r): array
    {
        $db = true;
        try { Db::value('SELECT 1'); } catch (\Throwable) { $db = false; }
        return ['status' => $db ? 'ok' : 'degraded', 'db' => $db, 'time' => date('c')];
    }

    /**
     * GET /app/version — the latest Android app. v1.7: when public_html/download/latest.json exists (uploaded with each
     * signed APK) it supplies the version, the APK's address, SHA-256, size and release notes for the in-app updater.
     */
    public static function version(Request $r): array
    {
        $out = [
            'app' => Config::get('app_name', 'Learn Fast Academy'),
            'latest_version_name' => '2.3',
            'latest_version_code' => 13,
            'min_supported_version_code' => 1,
            'domain' => 'learnfastacademy.site',
            'download_url' => null, 'apk_sha256' => null, 'apk_size' => null, 'release_notes' => [],
        ];
        $rel = self::release();
        if ($rel !== null) {
            $out['latest_version_name'] = (string) $rel['version_name'];
            $out['latest_version_code'] = (int) $rel['version_code'];
            $out['download_url'] = 'https://learnfastacademy.site/download/' . rawurlencode((string) $rel['file']);
            $out['apk_sha256'] = strtolower((string) ($rel['sha256'] ?? '')) ?: null;
            $out['apk_size'] = isset($rel['size']) ? (int) $rel['size'] : null;
            $out['release_notes'] = array_values(array_filter(array_map('strval', (array) ($rel['notes'] ?? []))));
        }
        return $out;
    }

    /** download/latest.json from public_html (either hosting layout), or null when it is missing or invalid. */
    private static function release(): ?array
    {
        foreach ([LFA_ROOT . '/public_html', dirname(LFA_ROOT)] as $pub) {
            $f = "$pub/download/latest.json";
            if (!is_file($f)) continue;
            $j = json_decode((string) file_get_contents($f), true);
            if (is_array($j) && !empty($j['file']) && !empty($j['version_code']) && !empty($j['version_name'])
                && preg_match('/^[A-Za-z0-9._-]+\.apk$/', (string) $j['file'])) {
                return $j;
            }
        }
        return null;
    }
}
