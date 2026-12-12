<?php
declare(strict_types=1);

namespace LFA;

/**
 * v1.6 stage 2: per-user permissions (table user_permissions). The main admin always has every permission and is the
 * only one who changes them. A missing row means the default below, so existing co-admins and teachers keep exactly
 * what they could do before until the main admin switches something off.
 *
 *  - "admin" permissions apply to co-admins (teachers with extended_access): which parts of the admin panel they use.
 *  - "teacher" permissions apply to every teacher, co-admins included.
 */
final class Perms
{
    /** key => [group, label, hint, default] */
    public const CATALOG = [
        // co-admin (admin panel)
        'academics.manage'         => ['admin', 'Create and edit batches, classes and subjects', 'Includes archiving; deleting still needs the class name.', true],
        'assign.teachers'          => ['admin', 'Assign teachers to classes and subjects', "Choose each subject's teacher and each student's subject teachers.", true],
        'assign.students'          => ['admin', 'Assign students to classes', 'Add or remove students and approve class join requests.', true],
        'enrollments.approve'      => ['admin', 'Approve paid-course enrolments and payments', 'Approve, reject or remove access; enrol students who paid in person.', true],
        'courses.manage'           => ['admin', 'Create and edit paid courses', 'Prices, access, publishing, course types and categories.', true],
        'users.manage'             => ['admin', 'Manage student and teacher accounts', 'Approve sign-ups, edit, deactivate, reset passwords, create students.', true],
        'teacher_requests.approve' => ['admin', "Approve teachers' requests", 'Teach a subject, add or remove a student.', true],
        'fees.manage'              => ['admin', 'Change fee records', 'Mark fees paid, due or waived.', true],
        'settings.manage'          => ['admin', 'Access rules, payment accounts and lists', 'Sign-up, discussion, live class and course switches; managed lists.', true],
        'leads.manage'             => ['admin', 'Website ad leads', 'Find a tutor / Become a tutor requests.', true],
        'news.manage'              => ['admin', 'Post News', 'Write, publish, pin and delete News posts with pictures and videos.', true],
        'audit.view'               => ['admin', 'See the activity log', 'Who approved, changed or deleted what.', true],
        // every teacher
        'teacher.create_classes'   => ['teacher', 'Create their own classes', 'A teacher who creates a class teaches it.', true],
        'teacher.create_students'  => ['teacher', 'Create student accounts', 'New students join a class after the admin approves.', true],
        'teacher.live_classes'     => ['teacher', 'Create live classes', 'Schedule or start online classes for classes they teach.', true],
    ];

    /** @var array<int, array<string, bool>> per-request cache */
    private static array $memo = [];

    /** Effective permissions of a user (all true for the main admin, all false for students). */
    public static function of(array $user): array
    {
        $out = [];
        $main = !empty($user['is_main_admin']);
        $co = !$main && !empty($user['is_admin']);
        $teacher = ($user['real_role'] ?? $user['role']) !== 'student';
        $rows = self::rows((int) $user['id']);
        foreach (self::CATALOG as $k => [$group, , , $def]) {
            $applies = $main || ($group === 'teacher' ? $teacher : $co);
            $out[$k] = $main || ($applies && ($rows[$k] ?? $def));
        }
        return $out;
    }

    public static function has(array $user, string $perm): bool
    {
        if (!isset(self::CATALOG[$perm])) throw new \InvalidArgumentException("Unknown permission $perm");
        return self::of($user)[$perm];
    }

    /** Throws 403 with a plain message unless the user has the permission. */
    public static function require(array $user, string $perm): void
    {
        if (!self::has($user, $perm)) {
            throw HttpError::forbidden('The academy admin has not given you permission to ' . lcfirst(self::CATALOG[$perm][1]) . '.');
        }
    }

    /** Admin panel action: main admin, or a co-admin with this permission. */
    public static function requireAdmin(array $user, string $perm): void
    {
        if (empty($user['is_admin'])) throw HttpError::forbidden('Only the academy admin can do this.');
        self::require($user, $perm);
    }

    /** Stored overrides (missing table = none). */
    private static function rows(int $userId): array
    {
        if (isset(self::$memo[$userId])) return self::$memo[$userId];
        $rows = [];
        try {
            foreach (Db::all('SELECT perm, allowed FROM user_permissions WHERE user_id = ?', [$userId]) as $r) $rows[$r['perm']] = (bool) $r['allowed'];
        } catch (\PDOException) {
            // not migrated yet: defaults
        }
        return self::$memo[$userId] = $rows;
    }

    /** @param array<string, bool> $values */
    public static function set(int $userId, array $values): void
    {
        foreach ($values as $k => $v) {
            if (!isset(self::CATALOG[$k])) throw HttpError::validation([$k => 'Unknown permission.']);
        }
        foreach ($values as $k => $v) {
            Db::exec('INSERT INTO user_permissions (user_id, perm, allowed) VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE allowed = VALUES(allowed)',
                [$userId, $k, $v ? 1 : 0]);
        }
        unset(self::$memo[$userId]);
    }

    /** Catalog with this user's values, for the admin's permission screen. */
    public static function describe(array $user): array
    {
        $eff = self::of($user);
        $rows = self::rows((int) $user['id']);
        $co = !empty($user['is_admin']) && empty($user['is_main_admin']);
        $list = [];
        foreach (self::CATALOG as $k => [$group, $label, $hint, $def]) {
            if ($group === 'admin' && !$co) continue; // admin-panel permissions only matter for co-admins
            $list[] = ['key' => $k, 'group' => $group, 'label' => $label, 'hint' => $hint, 'default' => $def,
                'allowed' => $eff[$k], 'customised' => array_key_exists($k, $rows)];
        }
        return $list;
    }
}
