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

    public static function version(Request $r): array
    {
        return [
            'app' => Config::get('app_name', 'Learn Fast Academy'),
            'latest_version_name' => '1.4',
            'latest_version_code' => 4,
            'min_supported_version_code' => 1,
            'domain' => 'learnfastacademy.site',
        ];
    }
}
