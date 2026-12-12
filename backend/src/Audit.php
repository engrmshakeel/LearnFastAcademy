<?php
declare(strict_types=1);

namespace LFA;

/** v1.6 audit log of important admin actions. Logging never breaks the action it records. */
final class Audit
{
    public static function log(?array $user, string $action, ?string $type = null, ?int $id = null, array $details = []): void
    {
        try {
            Db::insert('audit_log', [
                'user_id' => $user ? (int) $user['id'] : null, 'action' => mb_substr($action, 0, 60),
                'target_type' => $type, 'target_id' => $id,
                'details' => $details ? mb_substr(json_encode($details, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES), 0, 4000) : null,
                'ip' => isset($_SERVER['REMOTE_ADDR']) ? mb_substr((string) $_SERVER['REMOTE_ADDR'], 0, 45) : null,
            ]);
        } catch (\Throwable) {
            // table not migrated yet, or a transient error: the action itself already succeeded
        }
    }
}
