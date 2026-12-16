<?php
declare(strict_types=1);

namespace LFA;

/**
 * v1.8: API keys of third-party services, pasted by the main admin in the app or website (Admin → Integrations).
 *
 * Values are stored encrypted (AES-256-GCM, key derived from the server's jwt_secret, which never leaves the server) in
 * integration_keys. They are never sent back in full: secrets come back masked ("••••1234") and only "set / not set" is
 * shown for them. The audit log records which fields changed, never the values.
 *
 * Keys saved here win over the server config files (e.g. jaas.php), so the admin can replace them without FTP.
 * Services that cost money (WhatsApp Cloud API) are only stored here; nothing is sent through them until the owner
 * approves turning them on.
 */
final class Integrations
{
    /**
     * integration => [label, hint, fields]; field => [label, secret, multiline, placeholder]
     */
    public const CATALOG = [
        'jaas' => ['Live classes — JaaS (8x8)', 'Opens live classes inside the app and website. From jaas.8x8.vc → API Keys.', [
            'app_id'      => ['App ID', false, false, 'vpaas-magic-cookie-…'],
            'key_id'      => ['API key ID', false, false, 'vpaas-magic-cookie-…/abc123'],
            'private_key' => ['Private key (PEM)', true, true, '-----BEGIN PRIVATE KEY-----'],
        ]],
        'whatsapp_cloud' => ['WhatsApp Business Cloud API', 'Saved for later only. Messages to parents are sent free with one tap from WhatsApp; automatic sending through the paid Cloud API stays off until you approve it.', [
            'phone_number_id'     => ['Phone number ID', false, false, '1234567890'],
            'business_account_id' => ['WhatsApp Business account ID', false, false, '1234567890'],
            'access_token'        => ['Permanent access token', true, false, 'EAAG…'],
        ]],
        'zoom' => ['Zoom (Server-to-Server OAuth)', 'For Zoom meeting links in live classes (planned).', [
            'account_id'    => ['Account ID', false, false, ''],
            'client_id'     => ['Client ID', false, false, ''],
            'client_secret' => ['Client secret', true, false, ''],
        ]],
        'google' => ['Google (Meet / Sign-in)', 'For Google Meet links and Google sign-in (planned).', [
            'client_id'     => ['OAuth client ID', false, false, '….apps.googleusercontent.com'],
            'client_secret' => ['OAuth client secret', true, false, 'GOCSPX-…'],
            'api_key'       => ['API key', true, false, 'AIza…'],
        ]],
        // v2.5: lets the server confirm Google Play purchases of paid courses with Google before unlocking them
        'google_play' => ['Google Play (course purchases)', 'For paid courses bought in the Google Play app. Play Console → Setup → API access: link a Google Cloud project, create a service account with "View financial data" and "Manage orders", and paste its JSON key here.', [
            'package_name'         => ['App package name', false, false, 'site.learnfastacademy.app'],
            'service_account_json' => ['Service account key (JSON)', true, true, '{"type": "service_account", …}'],
        ]],
        'smtp' => ['Email (SMTP)', 'For password-reset and notice emails (planned). Hostinger mail: smtp.hostinger.com, port 465.', [
            'host'       => ['SMTP server', false, false, 'smtp.hostinger.com'],
            'port'       => ['Port', false, false, '465'],
            'username'   => ['Username', false, false, 'info@learnfastacademy.site'],
            'password'   => ['Password', true, false, ''],
            'from_email' => ['From address', false, false, 'info@learnfastacademy.site'],
        ]],
    ];

    /** Keys still read from the server config file when nothing was saved here (shown as "set on the server"). */
    private const CONFIG_FALLBACK = [
        'jaas.app_id' => 'jaas_app_id', 'jaas.key_id' => 'jaas_key_id', 'jaas.private_key' => 'jaas_private_key',
    ];

    private static ?array $cache = null;

    /** The saved value, or the server config fallback, or ''. */
    public static function get(string $integration, string $field): string
    {
        $v = self::stored()[$integration][$field] ?? '';
        if ($v !== '') return $v;
        $cfg = self::CONFIG_FALLBACK["$integration.$field"] ?? null;
        return $cfg ? (string) Config::get($cfg, '') : '';
    }

    /** For the admin screen: every integration with masked values (secrets never leave the server). */
    public static function describe(): array
    {
        $stored = self::stored();
        $meta = self::meta();
        $out = [];
        foreach (self::CATALOG as $name => [$label, $hint, $fields]) {
            $fs = [];
            $any = false;
            foreach ($fields as $key => [$flabel, $secret, $multi, $ph]) {
                $v = $stored[$name][$key] ?? '';
                $source = $v !== '' ? 'admin' : '';
                if ($v === '' && isset(self::CONFIG_FALLBACK["$name.$key"]) && (string) Config::get(self::CONFIG_FALLBACK["$name.$key"], '') !== '') {
                    $source = 'server';
                    $v = (string) Config::get(self::CONFIG_FALLBACK["$name.$key"]);
                }
                if ($source !== '') $any = true;
                $fs[] = [
                    'key' => $key, 'label' => $flabel, 'secret' => $secret, 'multiline' => $multi, 'placeholder' => $ph,
                    'is_set' => $source !== '', 'source' => $source ?: null,
                    'value' => !$secret && $source !== '' ? $v : null,
                    'masked' => $secret && $source !== '' ? self::mask($v) : null,
                ];
            }
            $out[] = [
                'name' => $name, 'label' => $label, 'hint' => $hint, 'configured' => $any, 'fields' => $fs,
                'updated_at' => $meta[$name]['updated_at'] ?? null, 'updated_by_name' => $meta[$name]['updated_by_name'] ?? null,
                'testable' => $name === 'jaas',
            ];
        }
        return $out;
    }

    /**
     * Save the non-empty fields of one integration (an empty field keeps the saved value).
     * @return list<string> the field names that changed
     */
    public static function save(string $name, array $values, int $userId): array
    {
        $fields = self::CATALOG[$name][2] ?? throw HttpError::notFound('Integration');
        $clean = [];
        $errors = [];
        foreach ($values as $k => $v) {
            if (!isset($fields[$k])) { $errors[$k] = 'Unknown field.'; continue; }
            if (!is_scalar($v)) { $errors[$k] = 'Must be text.'; continue; }
            $v = str_replace("\r\n", "\n", trim((string) $v));
            if ($v === '') continue;
            $multi = $fields[$k][2];
            if (mb_strlen($v) > ($multi ? 8000 : 500)) { $errors[$k] = 'Too long.'; continue; }
            if (preg_match($multi ? '/[\x00-\x09\x0B-\x1F\x7F]/' : '/[\x00-\x1F\x7F]/', $v)) { $errors[$k] = 'Remove line breaks and hidden characters.'; continue; }
            if ($e = self::check($name, $k, $v, $values)) { $errors[$k] = $e; continue; }
            $clean[$k] = $v;
        }
        if ($errors) throw HttpError::validation($errors);
        foreach ($clean as $k => $v) {
            Db::exec('INSERT INTO integration_keys (integration, field, value_enc, updated_by) VALUES (?, ?, ?, ?)
                      ON DUPLICATE KEY UPDATE value_enc = VALUES(value_enc), updated_by = VALUES(updated_by), updated_at = NOW()',
                [$name, $k, self::encrypt($v), $userId]);
        }
        self::$cache = null;
        return array_keys($clean);
    }

    /** Remove everything saved for one integration (server config fallbacks, if any, apply again). */
    public static function clear(string $name): int
    {
        if (!isset(self::CATALOG[$name])) throw HttpError::notFound('Integration');
        $n = Db::exec('DELETE FROM integration_keys WHERE integration = ?', [$name]);
        self::$cache = null;
        return $n;
    }

    private static function check(string $name, string $k, string $v, array $all): ?string
    {
        switch ("$name.$k") {
            case 'jaas.app_id':
                return preg_match('/^vpaas-magic-cookie-[a-f0-9]{32}$/', $v) ? null : 'The App ID looks like vpaas-magic-cookie- followed by 32 letters/numbers.';
            case 'jaas.key_id':
                if (!preg_match('#^vpaas-magic-cookie-[a-f0-9]{32}/[A-Za-z0-9]+$#', $v)) return 'The key ID looks like vpaas-magic-cookie-…/abc123 (App ID, slash, key).';
                $app = trim((string) ($all['app_id'] ?? '')) ?: self::get('jaas', 'app_id');
                return $app !== '' && !str_starts_with($v, "$app/") ? 'This key ID belongs to a different App ID.' : null;
            case 'jaas.private_key':
                return openssl_pkey_get_private($v) ? null : 'This is not a valid private key. Paste the whole file, including the BEGIN and END lines.';
            case 'google_play.package_name':
                return preg_match('/^[a-z][a-z0-9_]*(\.[a-z0-9_]+)+$/', $v) ? null : 'Enter the package name, e.g. site.learnfastacademy.app.';
            case 'google_play.service_account_json':
                $j = json_decode($v, true);
                if (!is_array($j) || ($j['type'] ?? '') !== 'service_account' || empty($j['client_email']) || empty($j['private_key'])) {
                    return 'Paste the whole JSON key file of the service account (it starts with {"type": "service_account" …).';
                }
                return openssl_pkey_get_private((string) $j['private_key']) ? null : 'The private key inside this JSON file is not valid.';
            case 'smtp.port':
                return ctype_digit($v) && (int) $v >= 1 && (int) $v <= 65535 ? null : 'Enter a port number such as 465 or 587.';
            case 'smtp.from_email':
            case 'smtp.username':
                return $k === 'from_email' && !filter_var($v, FILTER_VALIDATE_EMAIL) ? 'Enter an email address.' : null;
            case 'smtp.host':
                return preg_match('/^[A-Za-z0-9.\-]{3,190}$/', $v) ? null : 'Enter a server name such as smtp.hostinger.com.';
            case 'whatsapp_cloud.phone_number_id':
            case 'whatsapp_cloud.business_account_id':
                return ctype_digit($v) ? null : 'Use digits only.';
        }
        return null;
    }

    public static function mask(string $v): string
    {
        $v = trim($v);
        if (str_contains($v, 'PRIVATE KEY')) return 'Private key saved (' . strlen($v) . ' characters)';
        return '••••' . (strlen($v) > 8 ? substr($v, -4) : '');
    }

    /** @return array<string, array<string, string>> decrypted values */
    private static function stored(): array
    {
        if (self::$cache !== null) return self::$cache;
        $out = [];
        try {
            foreach (Db::all('SELECT integration, field, value_enc FROM integration_keys') as $row) {
                $v = self::decrypt((string) $row['value_enc']);
                if ($v !== null) $out[$row['integration']][$row['field']] = $v;
            }
        } catch (\PDOException) {
            // Not migrated yet: behave like v1.7 (server config only).
        }
        return self::$cache = $out;
    }

    private static function meta(): array
    {
        $out = [];
        try {
            foreach (Db::all('SELECT k.integration, MAX(k.updated_at) AS updated_at,
                    (SELECT u.name FROM integration_keys k2 LEFT JOIN users u ON u.id = k2.updated_by WHERE k2.integration = k.integration ORDER BY k2.updated_at DESC LIMIT 1) AS updated_by_name
                FROM integration_keys k GROUP BY k.integration') as $row) {
                $out[$row['integration']] = $row;
            }
        } catch (\PDOException) {
        }
        return $out;
    }

    private static function key(): string
    {
        $secret = (string) Config::get('jwt_secret', '');
        if (strlen($secret) < 16) throw new HttpError(500, 'server_not_configured', 'Server secret missing.');
        return hash_hmac('sha256', 'lfa-integrations-v1', $secret, true);
    }

    public static function encrypt(string $plain): string
    {
        $iv = random_bytes(12);
        $ct = openssl_encrypt($plain, 'aes-256-gcm', self::key(), OPENSSL_RAW_DATA, $iv, $tag);
        if ($ct === false) throw new HttpError(500, 'encrypt_failed', 'Could not save the key.');
        return 'v1:' . base64_encode($iv . $tag . $ct);
    }

    public static function decrypt(string $enc): ?string
    {
        if (!str_starts_with($enc, 'v1:')) return null;
        $raw = base64_decode(substr($enc, 3), true);
        if ($raw === false || strlen($raw) < 29) return null;
        $plain = openssl_decrypt(substr($raw, 28), 'aes-256-gcm', self::key(), OPENSSL_RAW_DATA, substr($raw, 0, 12), substr($raw, 12, 16));
        return $plain === false ? null : $plain;
    }
}
