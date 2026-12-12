<?php
declare(strict_types=1);

namespace LFA;

final class Config
{
    private static ?array $cfg = null;

    public static function get(string $key, mixed $default = null): mixed
    {
        if (self::$cfg === null) {
            $file = getenv('LFA_CONFIG') ?: LFA_ROOT . '/config/config.php';
            if (!is_file($file)) {
                throw new HttpError(500, 'server_not_configured', 'Server configuration missing.');
            }
            self::$cfg = require $file;
            // v1.5: optional jaas.php beside the config file holds the JaaS live-class keys.
            $extra = dirname($file) . '/jaas.php';
            if (is_file($extra) && is_array($j = require $extra)) self::$cfg = $j + self::$cfg;
        }
        $node = self::$cfg;
        foreach (explode('.', $key) as $part) {
            if (!is_array($node) || !array_key_exists($part, $node)) return $default;
            $node = $node[$part];
        }
        return $node;
    }
}
