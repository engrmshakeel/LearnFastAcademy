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
        }
        $node = self::$cfg;
        foreach (explode('.', $key) as $part) {
            if (!is_array($node) || !array_key_exists($part, $node)) return $default;
            $node = $node[$part];
        }
        return $node;
    }
}
