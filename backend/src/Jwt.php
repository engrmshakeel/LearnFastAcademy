<?php
declare(strict_types=1);

namespace LFA;

/** Minimal HS256 JWT (no Composer dependency needed on shared hosting). */
final class Jwt
{
    public static function encode(array $claims): string
    {
        $h = self::b64(json_encode(['alg' => 'HS256', 'typ' => 'JWT']));
        $p = self::b64(json_encode($claims));
        $s = self::b64(hash_hmac('sha256', "$h.$p", Config::get('jwt_secret'), true));
        return "$h.$p.$s";
    }

    public static function decode(string $jwt): ?array
    {
        $parts = explode('.', $jwt);
        if (count($parts) !== 3) return null;
        [$h, $p, $s] = $parts;
        $expected = self::b64(hash_hmac('sha256', "$h.$p", Config::get('jwt_secret'), true));
        if (!hash_equals($expected, $s)) return null;
        $claims = json_decode(self::unb64($p), true);
        if (!is_array($claims) || ($claims['exp'] ?? 0) < time()) return null;
        return $claims;
    }

    private static function b64(string $s): string
    {
        return rtrim(strtr(base64_encode($s), '+/', '-_'), '=');
    }

    private static function unb64(string $s): string
    {
        return base64_decode(strtr($s, '-_', '+/')) ?: '';
    }
}
