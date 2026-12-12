<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Auth, Db, HttpError, Request, Scope, V};

final class UserController
{
    public static function index(Request $r): array
    {
        [$limit, $offset] = Scope::page($r);
        $q = '%' . ($r->query['q'] ?? '') . '%';
        // v1.4: a teacher lists only the students they teach; admins and co-admins list everyone
        $scope = Auth::isScopedTeacher($r->user)
            ? ' AND EXISTS (SELECT 1 FROM batch_students sb WHERE sb.student_id = u.id AND ' . Auth::studentScopeSql($r->user, 'sb.student_id', 'sb.batch_id') . ')'
            : '';
        $rows = Db::all(
            "SELECT u.*, (SELECT GROUP_CONCAT(bs.batch_id) FROM batch_students bs WHERE bs.student_id = u.id
                          AND (bs.access_until IS NULL OR bs.access_until > NOW())) AS batch_ids
             FROM users u
             WHERE u.role = 'student' AND (u.name LIKE ? OR u.roll_no LIKE ? OR u.phone LIKE ?) $scope
             ORDER BY u.is_active DESC, u.name LIMIT $limit OFFSET $offset",
            [$q, $q, $q],
        );
        return array_map(static function ($u) {
            $p = Auth::publicUser($u);
            $p['is_active'] = (bool) $u['is_active'];
            $p['guardian_phone'] = $u['guardian_phone'];
            $p['batch_ids'] = $u['batch_ids'] ? array_map('intval', explode(',', $u['batch_ids'])) : [];
            return $p;
        }, $rows);
    }

    /** Teacher creates a student account (typical for home tuition) with a temporary password. */
    public static function create(Request $r): array
    {
        $d = V::check($r->body(), [
            'name' => 'required|min:2|max:120',
            'email' => 'email|max:190',
            'phone' => 'phone',
            'roll_no' => 'max:30',
            'guardian_phone' => 'phone',
            'password' => 'min:8|max:72',
            'batch_ids' => 'array',
        ]);
        // v1.5: a teacher's new student joins classes only after the admin approves (teacher_requests).
        $scoped = Auth::isScopedTeacher($r->user);
        foreach ($d['batch_ids'] ?? [] as $b) {
            if ($scoped && !Auth::teaches($r->user, (int) $b)) throw HttpError::forbidden('You can only add students to a class you teach.');
            if (!$scoped) Auth::assertCanManageBatch($r->user, (int) $b);
        }
        $teacher = $r->user;
        $temp = $d['password'] ?? substr(str_replace(['+', '/', '='], '', base64_encode(random_bytes(9))), 0, 10);
        return Db::tx(static function () use ($d, $temp, $scoped, $teacher) {
            $id = Db::insert('users', [
                'role' => 'student',
                'name' => $d['name'],
                'email' => isset($d['email']) ? strtolower($d['email']) : null,
                'phone' => isset($d['phone']) ? V::normalizePhone($d['phone']) : null,
                'roll_no' => $d['roll_no'] ?? null,
                'guardian_phone' => $d['guardian_phone'] ?? null,
                'password_hash' => password_hash($temp, PASSWORD_DEFAULT),
            ]);
            foreach ($d['batch_ids'] ?? [] as $b) {
                if ($scoped) TeacherRequestController::open($teacher, ['kind' => 'add_student', 'batch_id' => (int) $b, 'student_id' => $id]);
                else Db::exec('INSERT IGNORE INTO batch_students (batch_id, student_id, joined_at) VALUES (?, ?, CURDATE())', [(int) $b, $id]);
            }
            $u = Auth::publicUser(Db::one('SELECT * FROM users WHERE id = ?', [$id]));
            $u['temporary_password'] = $temp; // shown once to the teacher
            return $u;
        });
    }

    public static function update(Request $r): array
    {
        $id = $r->int('id');
        self::student($id);
        Auth::assertStudentVisible($r->user, $id);
        $d = V::check($r->body(), [
            'name' => 'min:2|max:120', 'email' => 'email|max:190', 'phone' => 'phone',
            'roll_no' => 'max:30', 'guardian_phone' => 'phone', 'is_active' => 'bool', 'handle' => 'max:40',
        ]);
        if (isset($d['phone'])) $d['phone'] = V::normalizePhone($d['phone']);
        Db::update('users', $id, $d);
        return Auth::publicUser(self::student($id));
    }

    public static function deactivate(Request $r): ?array
    {
        $id = $r->int('id');
        self::student($id);
        Auth::assertStudentVisible($r->user, $id);
        Db::update('users', $id, ['is_active' => 0]);
        Db::exec('UPDATE refresh_tokens SET revoked = 1 WHERE user_id = ?', [$id]);
        return null;
    }

    public static function resetPassword(Request $r): array
    {
        $id = $r->int('id');
        self::student($id);
        Auth::assertStudentVisible($r->user, $id);
        $temp = substr(str_replace(['+', '/', '='], '', base64_encode(random_bytes(9))), 0, 10);
        Db::update('users', $id, ['password_hash' => password_hash($temp, PASSWORD_DEFAULT)]);
        Db::exec('UPDATE refresh_tokens SET revoked = 1 WHERE user_id = ?', [$id]);
        return ['temporary_password' => $temp];
    }

    private static function student(int $id): array
    {
        return Db::one("SELECT * FROM users WHERE id = ? AND role = 'student'", [$id]) ?? throw HttpError::notFound('Student');
    }
}
