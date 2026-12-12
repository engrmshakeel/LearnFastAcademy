<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Audit, HttpError, Integrations, Jaas, Request};

/**
 * v1.8 Admin → Integrations: the main admin pastes third-party API keys. Only the main admin can see or change them;
 * secrets are never sent back (masked only) and the audit log records field names, never values.
 */
final class IntegrationController
{
    /** GET /admin/integrations */
    public static function index(Request $r): array
    {
        self::mainOnly($r);
        return ['integrations' => Integrations::describe()];
    }

    /** PUT /admin/integrations/{name} {field: value, …} (empty fields keep what is saved) */
    public static function save(Request $r): array
    {
        self::mainOnly($r);
        $name = (string) ($r->params['name'] ?? '');
        $changed = Integrations::save($name, $r->body(), (int) $r->user['id']);
        if ($changed) Audit::log($r->user, 'integration.update', 'integration', null, ['integration' => $name, 'fields' => $changed]);
        return ['changed' => $changed, 'integrations' => Integrations::describe()];
    }

    /** DELETE /admin/integrations/{name} — forget everything saved for it */
    public static function clear(Request $r): array
    {
        self::mainOnly($r);
        $name = (string) ($r->params['name'] ?? '');
        $n = Integrations::clear($name);
        if ($n) Audit::log($r->user, 'integration.clear', 'integration', null, ['integration' => $name]);
        return ['removed' => $n, 'integrations' => Integrations::describe()];
    }

    /** POST /admin/integrations/{name}/test — checks the keys without sending anything to the service. */
    public static function test(Request $r): array
    {
        self::mainOnly($r);
        $name = (string) ($r->params['name'] ?? '');
        if ($name !== 'jaas') throw HttpError::validation(['name' => 'There is no test for this service yet.']);
        if (!Jaas::enabled()) return ['ok' => false, 'message' => 'App ID, key ID and private key are all needed.'];
        try {
            Jaas::token('lfa-key-check', ['id' => (int) $r->user['id']], 'Key check', false, 60);
        } catch (HttpError) {
            return ['ok' => false, 'message' => 'The private key could not sign a class token. Paste the key again.'];
        }
        return ['ok' => true, 'message' => 'Keys look right: a live-class token was signed. Start a live class to check it with 8x8.'];
    }

    private static function mainOnly(Request $r): void
    {
        if (empty($r->user['is_main_admin'])) throw HttpError::forbidden('Only the main admin can see or change API keys.');
    }
}
