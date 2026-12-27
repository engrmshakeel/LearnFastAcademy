<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Audit, Auth, Db, HttpError, Notify, Perms, Request, Scope, Settings, V};

/**
 * Admin panel (v1.3): approvals, every user account, and the access rules.
 * Teachers may also approve or reject *student* sign-ups (see approvals / decide).
 */
final class AdminController
{
    /** Counts on v1.4 tables: 0 until the migration has run. */
    private static function safeCount(string $sql): int
    {
        try { return (int) Db::value($sql); } catch (\PDOException) { return 0; }
    }

    public static function summary(Request $r): array
    {
        $count = static fn (string $sql) => (int) Db::value($sql);
        return [
            'students' => $count("SELECT COUNT(*) FROM users WHERE role = 'student' AND approval_status = 'approved' AND is_active = 1"),
            'teachers' => $count("SELECT COUNT(*) FROM users WHERE role = 'teacher' AND approval_status = 'approved' AND is_active = 1"),
            'pending' => $count("SELECT COUNT(*) FROM users WHERE approval_status = 'pending'"),
            'inactive' => $count('SELECT COUNT(*) FROM users WHERE is_active = 0'),
            'batches' => $count('SELECT COUNT(*) FROM batches'),
            'messages_today' => $count('SELECT COUNT(*) FROM discussion_messages WHERE created_at >= CURDATE() AND is_deleted = 0'),
            'co_admins' => self::safeCount("SELECT COUNT(*) FROM users WHERE role = 'teacher' AND extended_access = 1 AND is_active = 1"),
            'leads_new' => self::safeCount("SELECT COUNT(*) FROM leads WHERE status = 'new'"),
            'live_now' => self::safeCount("SELECT COUNT(*) FROM live_classes WHERE status = 'live'"),
            'enrollments_pending' => self::safeCount("SELECT COUNT(*) FROM course_enrollments WHERE status = 'pending'"),
            'courses' => self::safeCount('SELECT COUNT(*) FROM batches WHERE is_course = 1 AND is_archived = 0'),
            'teacher_requests_pending' => self::safeCount("SELECT COUNT(*) FROM teacher_requests WHERE status = 'pending'"), // v1.5
            'payments_pending' => self::safeCount("SELECT COUNT(*) FROM payments WHERE status = 'pending'"),
            'edu_pending' => self::safeCount("SELECT COUNT(*) FROM edu_items WHERE status = 'pending'"), // v2.0 Education updates to review                  // v1.6 stage 3
            'settings' => Settings::all(),
        ];
    }

    /** GET /admin/users?role=&status=&q= */
    public static function users(Request $r): array
    {
        [$limit, $offset] = Scope::page($r);
        $where = ['1 = 1'];
        $args = [];
        $role = $r->query['role'] ?? '';
        if (in_array($role, ['admin', 'teacher', 'student'], true)) { $where[] = 'u.role = ?'; $args[] = $role; }
        $status = $r->query['status'] ?? '';
        if (in_array($status, ['approved', 'pending', 'rejected'], true)) { $where[] = 'u.approval_status = ?'; $args[] = $status; }
        if ($status === 'inactive') $where[] = 'u.is_active = 0';
        if (($q = trim((string) ($r->query['q'] ?? ''))) !== '') {
            $where[] = '(u.name LIKE ? OR u.phone LIKE ? OR u.email LIKE ? OR u.roll_no LIKE ? OR u.username LIKE ?)';
            array_push($args, "%$q%", "%$q%", "%$q%", "%$q%", "%$q%");
        }
        $rows = Db::all(
            'SELECT u.* FROM users u WHERE ' . implode(' AND ', $where) .
            " ORDER BY (u.approval_status = 'pending') DESC, u.created_at DESC LIMIT $limit OFFSET $offset",
            $args,
        );
        return array_map([self::class, 'row'], $rows);
    }

    public static function user(Request $r): array
    {
        return self::row(self::find($r->int('id')));
    }

    /** POST /admin/users/{id}/approve | reject — admin: any account; teacher: students only. */
    public static function approve(Request $r): array { return self::decide($r, 'approved'); }
    public static function reject(Request $r): array { return self::decide($r, 'rejected'); }

    /** GET /approvals — pending sign-ups the caller may decide (admin: all, teacher: students). */
    public static function approvals(Request $r): array
    {
        $sql = "SELECT * FROM users WHERE approval_status = 'pending'" . (empty($r->user['is_admin']) ? " AND role = 'student'" : '') . ' ORDER BY created_at';
        return array_map([self::class, 'row'], Db::all($sql));
    }

    /** PATCH /admin/users/{id}: is_active, role (teacher|student), name, roll_no, extended_access (main admin only). */
    public static function update(Request $r): array
    {
        $u = self::find($r->int('id'));
        $d = V::check($r->body(), ['is_active' => 'bool', 'role' => 'in:teacher,student', 'name' => 'min:2|max:120', 'roll_no' => 'max:30',
            'extended_access' => 'bool', 'username' => 'max:30', 'show_credits' => 'bool']);
        if (array_key_exists('show_credits', $d)) { // v2.1: only the main admin decides who sees About & Credits
            if (empty($r->user['is_main_admin'])) throw HttpError::forbidden('Only the main admin can show or hide About & Credits.');
            if ($u['role'] === 'admin') throw HttpError::validation(['show_credits' => 'The main admin always sees About & Credits.']);
            $d['show_credits'] = $d['show_credits'] ? 1 : 0;
        }
        if (isset($d['username'])) { // v1.6
            $d['username'] = Auth::cleanUsername($d['username']) ?? throw HttpError::validation(['username' => 'Use 3–30 letters, numbers, dot or underscore, starting with a letter.']);
            if (Db::value('SELECT 1 FROM users WHERE username = ? AND id <> ?', [$d['username'], $u['id']])) {
                throw HttpError::validation(['username' => 'This username is taken.']);
            }
        }
        if ($u['role'] === 'admin' && (isset($d['role']) || (isset($d['is_active']) && !$d['is_active']) || isset($d['extended_access']))) {
            throw HttpError::forbidden('The admin account cannot be demoted or deactivated.');
        }
        self::assertCanManage($r, $u);
        if (array_key_exists('extended_access', $d)) {
            if (empty($r->user['is_main_admin'])) throw HttpError::forbidden('Only the main admin can give or remove admin access.');
            if ($d['extended_access'] && ($d['role'] ?? $u['role']) !== 'teacher') {
                throw HttpError::validation(['extended_access' => 'Only teachers can get admin access.']);
            }
            $d['extended_access'] = $d['extended_access'] ? 1 : 0;
        }
        if (($d['role'] ?? null) === 'student') $d['extended_access'] = 0; // a student is never a co-admin
        Db::update('users', (int) $u['id'], $d);
        if (isset($d['is_active']) && !$d['is_active']) Db::exec('UPDATE refresh_tokens SET revoked = 1 WHERE user_id = ?', [$u['id']]);
        Audit::log($r->user, 'user.update', 'user', (int) $u['id'], $d);
        return self::row(self::find((int) $u['id']));
    }

    public static function resetPassword(Request $r): array
    {
        $u = self::find($r->int('id'));
        if ($u['role'] === 'admin') throw HttpError::forbidden('Change the admin password from Settings → Change password.');
        self::assertCanManage($r, $u);
        $temp = substr(str_replace(['+', '/', '='], '', base64_encode(random_bytes(9))), 0, 10);
        $username = $u['username'] ?: Auth::uniqueUsername((string) $u['name'], $u['role'] === 'teacher' ? 'teacher' : 'student'); // v2.1
        Db::update('users', (int) $u['id'], ['password_hash' => password_hash($temp, PASSWORD_DEFAULT), 'must_change_password' => 1, 'username' => $username]);
        Db::exec('UPDATE refresh_tokens SET revoked = 1 WHERE user_id = ?', [$u['id']]);
        Audit::log($r->user, 'user.reset_password', 'user', (int) $u['id']);
        return ['temporary_password' => $temp, 'username' => $username,
            'login_message' => UserController::loginMessage(['name' => $u['name'], 'username' => $username], $temp)];
    }

    public static function settings(Request $r): array { return Settings::all(); }

    /** PUT /admin/settings {key: bool, …} */
    public static function saveSettings(Request $r): array
    {
        $values = [];
        foreach ($r->body() as $k => $v) $values[(string) $k] = filter_var($v, FILTER_VALIDATE_BOOLEAN);
        $out = Settings::set($values);
        Audit::log($r->user, 'settings.update', 'settings', null, $values);
        return $out;
    }

    private static function decide(Request $r, string $status): array
    {
        $u = self::find($r->int('id'));
        if (empty($r->user['is_admin']) && $u['role'] !== 'student') {
            throw HttpError::forbidden('Only the academy admin can approve teachers.');
        }
        if ($u['role'] === 'admin') throw HttpError::forbidden('The admin account is always approved.');
        if (Auth::isCoAdmin($r->user)) Perms::require($r->user, 'users.manage'); // v1.6
        self::assertCanManage($r, $u);
        Db::update('users', (int) $u['id'], ['approval_status' => $status]);
        if ($status === 'rejected') Db::exec('UPDATE refresh_tokens SET revoked = 1 WHERE user_id = ?', [$u['id']]);
        Audit::log($r->user, 'user.' . ($status === 'approved' ? 'approve' : 'reject'), 'user', (int) $u['id']);
        if ($status === 'approved') Notify::users((int) $u['id'], 'account_approved', 'Welcome to Learn Fast Academy',
            $u['role'] === 'teacher' ? 'Your teacher account was approved. Classes, students and teacher tools are now open.' : 'Your account was approved.');
        return self::row(self::find((int) $u['id']));
    }

    /** Co-admins (v1.4) may manage everyone except the main admin and other co-admins. */
    private static function assertCanManage(Request $r, array $u): void
    {
        if ($u['role'] === 'admin' && empty($r->user['is_main_admin'])) {
            throw HttpError::forbidden('Only the main admin can change the admin account.');
        }
        if (empty($r->user['is_main_admin']) && !empty($u['extended_access']) && (int) $u['id'] !== (int) $r->user['id']) {
            throw HttpError::forbidden('Only the main admin can change another co-admin.');
        }
        if (empty($r->user['is_main_admin']) && (int) $u['id'] === (int) $r->user['id']) {
            throw HttpError::forbidden('Ask the main admin to change your own account.');
        }
    }

    // ---- site / marketing settings (v1.4) ------------------------------------
    /** GET /admin/site-settings → {tiktok_pixel_id} */
    public static function siteSettings(Request $r): array { return Settings::texts(); }

    /** PUT /admin/site-settings {tiktok_pixel_id} */
    public static function saveSiteSettings(Request $r): array
    {
        $body = array_map(static fn ($v) => is_scalar($v) || $v === null ? (string) $v : '', $r->body());
        $out = Settings::setText($body);
        Audit::log($r->user, 'site_settings.update', 'settings', null, array_keys($body));
        return $out;
    }

    /** GET /site/config — public, for the website's ad landing pages. */
    public static function siteConfig(Request $r): array
    {
        return [
            'tiktok_pixel_id' => Settings::text('tiktok_pixel_id') ?: null,
            'lead_forms_enabled' => Settings::on('lead_forms_enabled'),
            'student_signup_enabled' => Settings::on('student_signup_enabled'),
            'teacher_signup_enabled' => Settings::on('teacher_signup_enabled'),
            'academy_phone' => Settings::text('academy_phone'), // v1.6 official contact number
            'academy_whatsapp' => Settings::text('academy_whatsapp') ?: Settings::text('academy_phone'), // v1.8 editable by the admin
            'academy_whatsapp_intl' => WhatsAppController::waNumber(Settings::text('academy_whatsapp') ?: Settings::text('academy_phone')),
            'payment_accounts' => Settings::paymentAccounts(),   // v1.6 JazzCash / Bank Al Habib (public, shown with copy buttons)
            'payment_instructions' => Settings::text('course_payment_instructions') ?: null,
        ];
    }

    // ---- v1.6 permissions ---------------------------------------------------
    /** GET /admin/users/{id}/permissions → {user_id, editable, permissions:[{key, group, label, hint, default, allowed, customised}]} */
    public static function permissions(Request $r): array
    {
        $u = self::find($r->int('id'));
        if ($u['role'] === 'student') throw HttpError::validation(['user' => 'Students have no permissions to set.']);
        if (empty($r->user['is_main_admin']) && (int) $u['id'] !== (int) $r->user['id']) {
            throw HttpError::forbidden('Only the main admin can see or change permissions.');
        }
        return ['user_id' => (int) $u['id'], 'editable' => !empty($r->user['is_main_admin']) && $u['role'] !== 'admin',
            'is_co_admin' => $u['role'] === 'teacher' && !empty($u['extended_access']), 'permissions' => Perms::describe(Auth::effective($u))];
    }

    /** PUT /admin/users/{id}/permissions {perm_key: bool, …} — main admin only. */
    public static function savePermissions(Request $r): array
    {
        if (empty($r->user['is_main_admin'])) throw HttpError::forbidden('Only the main admin can change permissions.');
        $u = self::find($r->int('id'));
        if ($u['role'] !== 'teacher') throw HttpError::validation(['user' => 'Permissions are set for teachers and co-admins.']);
        $values = [];
        foreach ($r->body() as $k => $v) $values[(string) $k] = filter_var($v, FILTER_VALIDATE_BOOLEAN);
        Perms::set((int) $u['id'], $values);
        Audit::log($r->user, 'user.permissions', 'user', (int) $u['id'], $values);
        Notify::users((int) $u['id'], 'permissions_changed', 'Your permissions were updated', 'The academy admin changed what you can do in the app.');
        return self::permissions($r);
    }

    private static function find(int $id): array
    {
        return Db::one('SELECT * FROM users WHERE id = ?', [$id]) ?? throw HttpError::notFound('User');
    }

    private static function row(array $u): array
    {
        $p = Auth::publicUser($u);
        $p['is_active'] = (bool) $u['is_active'];
        $p['guardian_phone'] = $u['guardian_phone'];
        $p['created_at'] = $u['created_at'];
        $p['profile'] = Auth::profile((int) $u['id']);
        return $p;
    }
}
