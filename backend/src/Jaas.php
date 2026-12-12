<?php
declare(strict_types=1);

namespace LFA;

/**
 * v1.5 in-app live classes through JaaS (Jitsi as a Service by 8x8).
 * Needs three entries in the server config file (never in the code): jaas_app_id ("vpaas-magic-cookie-…"),
 * jaas_key_id (the API key ID shown in the JaaS console) and jaas_private_key (the matching RSA private key, PEM).
 * Without them live classes keep opening on meet.jit.si in the browser, as in v1.4.
 */
final class Jaas
{
    public const DOMAIN = '8x8.vc';

    public static function enabled(): bool
    {
        return self::appId() !== '' && (string) Config::get('jaas_key_id', '') !== '' && (string) Config::get('jaas_private_key', '') !== '';
    }

    public static function appId(): string
    {
        return (string) Config::get('jaas_app_id', '');
    }

    /** RS256 token for one room; the teacher is moderator, everyone else joins as a participant. */
    public static function token(string $room, array $user, string $displayName, bool $moderator, int $ttlSec = 4 * 3600): string
    {
        $app = self::appId();
        $now = time();
        $header = ['alg' => 'RS256', 'typ' => 'JWT', 'kid' => Config::get('jaas_key_id')];
        $payload = [
            'aud' => 'jitsi', 'iss' => 'chat', 'sub' => $app, 'room' => $room,
            'iat' => $now, 'nbf' => $now - 10, 'exp' => $now + $ttlSec,
            'context' => [
                'user' => [
                    'id' => 'lfa-' . (int) $user['id'], 'name' => $displayName, 'email' => '',
                    'avatar' => '', 'moderator' => $moderator ? 'true' : 'false',
                ],
                'features' => ['livestreaming' => 'false', 'recording' => 'false', 'transcription' => 'false', 'outbound-call' => 'false'],
            ],
        ];
        $b64 = static fn (string $s) => rtrim(strtr(base64_encode($s), '+/', '-_'), '=');
        $input = $b64(json_encode($header)) . '.' . $b64(json_encode($payload, JSON_UNESCAPED_UNICODE));
        $key = openssl_pkey_get_private((string) Config::get('jaas_private_key'));
        if (!$key || !openssl_sign($input, $sig, $key, OPENSSL_ALGO_SHA256)) {
            throw new HttpError(500, 'live_setup', 'Live classes are not set up correctly on the server. Ask the academy admin.');
        }
        return $input . '.' . $b64($sig);
    }

    /** What the apps need to open the room inside the app. */
    public static function embed(string $room, array $user, string $displayName, bool $moderator, string $subject): array
    {
        $app = self::appId();
        $jwt = self::token($room, $user, $displayName, $moderator);
        return [
            'provider' => 'jaas',
            'domain' => self::DOMAIN,
            'room' => "$app/$room",
            'jwt' => $jwt,
            'script_url' => 'https://' . self::DOMAIN . "/$app/external_api.js",
            'display_name' => $displayName,
            'subject' => $subject,
            'is_moderator' => $moderator,
            'url' => 'https://' . self::DOMAIN . "/$app/$room?jwt=" . rawurlencode($jwt),
        ];
    }
}
