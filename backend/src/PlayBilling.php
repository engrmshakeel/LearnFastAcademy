<?php
declare(strict_types=1);

namespace LFA;

/**
 * v2.5 Google Play Billing (Play edition of the Android app): confirms a course purchase with Google before the course is
 * unlocked, then "consumes" it so the same course can be bought again after time-limited access ends. Uses the Google Play
 * Developer API with the service account key saved in Admin → Integrations (encrypted). The app's own word is never trusted.
 */
final class PlayBilling
{
    private static ?array $token = null;

    public static function configured(): bool
    {
        return Integrations::get('google_play', 'service_account_json') !== '';
    }

    public static function packageName(): string
    {
        return Integrations::get('google_play', 'package_name') ?: 'site.learnfastacademy.app';
    }

    /** Google's API address. Tests point it to a local stand-in with LFA_PLAY_API (never set on the live server). */
    private static function api(): string
    {
        return rtrim(getenv('LFA_PLAY_API') ?: 'https://androidpublisher.googleapis.com', '/');
    }

    /**
     * GET purchases.products — returns Google's record: purchaseState (0 bought, 1 cancelled, 2 pending), consumptionState,
     * acknowledgementState, orderId, obfuscatedExternalAccountId, …
     */
    public static function product(string $productId, string $purchaseToken): array
    {
        return self::call('GET', self::path($productId, $purchaseToken));
    }

    /** Marks the purchase as used up (also acknowledges it). Without this Google refunds it automatically after 3 days. */
    public static function consume(string $productId, string $purchaseToken): void
    {
        self::call('POST', self::path($productId, $purchaseToken) . ':consume');
    }

    private static function path(string $productId, string $token): string
    {
        return '/androidpublisher/v3/applications/' . rawurlencode(self::packageName()) . '/purchases/products/'
            . rawurlencode($productId) . '/tokens/' . rawurlencode($token);
    }

    private static function call(string $method, string $path): array
    {
        $ch = curl_init(self::api() . $path);
        curl_setopt_array($ch, [
            CURLOPT_CUSTOMREQUEST => $method, CURLOPT_RETURNTRANSFER => true, CURLOPT_TIMEOUT => 20,
            CURLOPT_HTTPHEADER => ['Authorization: Bearer ' . self::accessToken(), 'Content-Type: application/json'],
            CURLOPT_POSTFIELDS => $method === 'POST' ? '{}' : null,
        ]);
        $body = curl_exec($ch);
        $code = (int) curl_getinfo($ch, CURLINFO_RESPONSE_CODE);
        curl_close($ch);
        if ($body === false) throw new HttpError(502, 'play_unreachable', 'Could not reach Google Play to confirm the purchase. Please try again.');
        $json = $body === '' ? [] : (json_decode((string) $body, true) ?? []);
        if ($code === 404 || $code === 400 || $code === 410) throw new HttpError(422, 'play_invalid', 'Google Play does not recognise this purchase.');
        if ($code === 401 || $code === 403) throw new HttpError(502, 'play_access', 'The academy\'s Google Play connection is not allowed to check purchases yet. Please contact the academy.');
        if ($code >= 300) throw new HttpError(502, 'play_error', 'Google Play could not confirm the purchase right now. Please try again.');
        return $json;
    }

    /** OAuth access token for the service account (signed JWT → token), cached for the request. */
    private static function accessToken(): string
    {
        if (self::$token && self::$token['until'] > time() + 60) return self::$token['value'];
        $sa = json_decode(Integrations::get('google_play', 'service_account_json'), true);
        if (!is_array($sa) || empty($sa['private_key'])) throw new HttpError(503, 'play_not_configured', 'Buying courses with Google Play is not set up yet. Please contact the academy.');
        $uri = $sa['token_uri'] ?? 'https://oauth2.googleapis.com/token';
        $b64 = static fn (string $s) => rtrim(strtr(base64_encode($s), '+/', '-_'), '=');
        $now = time();
        $unsigned = $b64(json_encode(['alg' => 'RS256', 'typ' => 'JWT'])) . '.' . $b64(json_encode([
            'iss' => $sa['client_email'], 'scope' => 'https://www.googleapis.com/auth/androidpublisher',
            'aud' => $uri, 'iat' => $now, 'exp' => $now + 3600,
        ]));
        if (!openssl_sign($unsigned, $sig, (string) $sa['private_key'], OPENSSL_ALGO_SHA256)) throw new HttpError(503, 'play_not_configured', 'The Google Play key could not be used. Please contact the academy.');
        $ch = curl_init($uri);
        curl_setopt_array($ch, [CURLOPT_POST => true, CURLOPT_RETURNTRANSFER => true, CURLOPT_TIMEOUT => 20,
            CURLOPT_POSTFIELDS => http_build_query(['grant_type' => 'urn:ietf:params:oauth:grant-type:jwt-bearer', 'assertion' => $unsigned . '.' . $b64($sig)])]);
        $res = json_decode((string) curl_exec($ch), true);
        curl_close($ch);
        if (empty($res['access_token'])) throw new HttpError(502, 'play_access', 'The academy\'s Google Play connection did not work. Please contact the academy.');
        self::$token = ['value' => $res['access_token'], 'until' => $now + (int) ($res['expires_in'] ?? 3000)];
        return self::$token['value'];
    }

    /** The value the app sends to Google with each purchase, so a purchase can only be claimed by the account that made it. */
    public static function accountTag(int $userId): string
    {
        return substr(hash('sha256', 'lfa-play:' . $userId), 0, 64);
    }
}
