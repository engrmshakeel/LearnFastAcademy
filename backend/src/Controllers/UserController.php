<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Audit, Auth, Db, HttpError, Perms, Request, Scope, V};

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
             WHERE u.role = 'student' AND (u.name LIKE ? OR u.roll_no LIKE ? OR u.phone LIKE ? OR u.username LIKE ?) $scope
             ORDER BY u.is_active DESC, u.name LIMIT $limit OFFSET $offset",
            [$q, $q, $q, $q],
        );
        return array_map(static function ($u) {
            $p = Auth::publicUser($u);
            $p['is_active'] = (bool) $u['is_active'];
            $p['guardian_phone'] = $u['guardian_phone'];
            $p['batch_ids'] = $u['batch_ids'] ? array_map('intval', explode(',', $u['batch_ids'])) : [];
            $p['profile'] = Auth::profile((int) $u['id']); // v2.1: everything the full edit form needs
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
            // v2.1: username (made from the name when empty) and profile details
            'username' => 'max:30', 'class_level' => 'max:60', 'subjects' => 'max:500', 'parent_name' => 'max:120',
            'guardian_whatsapp' => 'phone', 'skill_interests' => 'max:500',
        ]);
        $username = self::checkUsername($d['username'] ?? null, 0) ?? Auth::uniqueUsername($d['name']);
        if (!empty($d['phone']) && Db::value('SELECT 1 FROM users WHERE phone = ?', [V::normalizePhone($d['phone'])])) {
            throw HttpError::validation(['phone' => 'This mobile number already has an account.']);
        }
        if (!empty($d['email']) && Db::value('SELECT 1 FROM users WHERE email = ?', [strtolower($d['email'])])) {
            throw HttpError::validation(['email' => 'This email already has an account.']);
        }
        // v1.5: a teacher's new student joins classes only after the admin approves (teacher_requests).
        $scoped = Auth::isScopedTeacher($r->user);
        // v1.6: co-admins need "users.manage", other teachers "teacher.create_students"
        Perms::require($r->user, Auth::isCoAdmin($r->user) ? 'users.manage' : 'teacher.create_students');
        foreach ($d['batch_ids'] ?? [] as $b) {
            if ($scoped && !Auth::teaches($r->user, (int) $b)) throw HttpError::forbidden('You can only add students to a class you teach.');
            if (!$scoped) Auth::assertCanManageBatch($r->user, (int) $b);
        }
        $teacher = $r->user;
        $temp = $d['password'] ?? substr(str_replace(['+', '/', '='], '', base64_encode(random_bytes(9))), 0, 10);
        $u = Db::tx(static function () use ($d, $temp, $scoped, $teacher, $username) {
            $id = Db::insert('users', [
                'role' => 'student',
                'name' => $d['name'],
                'email' => isset($d['email']) ? strtolower($d['email']) : null,
                'phone' => isset($d['phone']) ? V::normalizePhone($d['phone']) : null,
                'roll_no' => $d['roll_no'] ?? null,
                'guardian_phone' => isset($d['guardian_phone']) ? V::normalizePhone($d['guardian_phone']) : null,
                'password_hash' => password_hash($temp, PASSWORD_DEFAULT),
                'username' => $username,
                'must_change_password' => 1, // v2.1: the student sets their own password at first sign-in
            ]);
            if (isset($d['guardian_whatsapp'])) $d['guardian_whatsapp'] = V::normalizePhone($d['guardian_whatsapp']);
            Auth::saveProfile($id, $d);
            foreach ($d['batch_ids'] ?? [] as $b) {
                if ($scoped) TeacherRequestController::open($teacher, ['kind' => 'add_student', 'batch_id' => (int) $b, 'student_id' => $id]);
                else Db::exec('INSERT IGNORE INTO batch_students (batch_id, student_id, joined_at) VALUES (?, ?, CURDATE())', [(int) $b, $id]);
            }
            $u = Auth::publicUser(Db::one('SELECT * FROM users WHERE id = ?', [$id]));
            $u['temporary_password'] = $temp; // shown once to the teacher
            return $u;
        });
        Audit::log($r->user, 'student.create', 'user', (int) $u['id'], ['name' => $u['name'], 'username' => $username]); // never the password
        $u['login_message'] = self::loginMessage($u, $temp);
        return $u;
    }

    /** v2.1: a username typed by the admin (checked), or null when none was typed. */
    private static function checkUsername(?string $raw, int $exceptId): ?string
    {
        if ($raw === null || trim($raw) === '') return null;
        $u = Auth::cleanUsername($raw) ?? throw HttpError::validation(['username' => 'Use 3–30 letters, numbers, dot or underscore, starting with a letter.']);
        if (Db::value('SELECT 1 FROM users WHERE username = ? AND id <> ?', [$u, $exceptId])) throw HttpError::validation(['username' => 'This username is taken.']);
        return $u;
    }

    /** v2.1: text the admin can copy or send on WhatsApp with the sign-in details. */
    public static function loginMessage(array $u, string $temp): string
    {
        return "Assalam-o-Alaikum {$u['name']},\n\nYour Learn Fast Academy account is ready.\n"
            . "Username: {$u['username']}\nTemporary password: $temp\n\n"
            . "Sign in at https://learnfastacademy.site or in the Learn Fast Academy app. You will be asked to choose your own password.";
    }

    public static function update(Request $r): array
    {
        $id = $r->int('id');
        self::guard($r, $id);
        $d = V::check($r->body(), [
            'name' => 'min:2|max:120', 'email' => 'email|max:190', 'phone' => 'phone',
            'roll_no' => 'max:30', 'guardian_phone' => 'phone', 'is_active' => 'bool', 'handle' => 'max:40',
            // v2.1 full edit: username and profile details
            'username' => 'max:30', 'class_level' => 'max:60', 'subjects' => 'max:500', 'parent_name' => 'max:120',
            'guardian_whatsapp' => 'phone', 'skill_interests' => 'max:500', 'father_name' => 'max:120', 'school' => 'max:160',
        ]);
        if (isset($d['phone'])) {
            $d['phone'] = V::normalizePhone($d['phone']);
            if (Db::value('SELECT 1 FROM users WHERE phone = ? AND id <> ?', [$d['phone'], $id])) throw HttpError::validation(['phone' => 'This mobile number already has an account.']);
        }
        if (isset($d['email']) && Db::value('SELECT 1 FROM users WHERE email = ? AND id <> ?', [strtolower($d['email']), $id])) {
            throw HttpError::validation(['email' => 'This email already has an account.']);
        }
        if (isset($d['guardian_phone'])) $d['guardian_phone'] = V::normalizePhone($d['guardian_phone']);
        if (isset($d['guardian_whatsapp'])) $d['guardian_whatsapp'] = V::normalizePhone($d['guardian_whatsapp']);
        if (array_key_exists('username', $d)) {
            $d['username'] = self::checkUsername($d['username'], $id);
            if ($d['username'] === null) unset($d['username']); // an empty box keeps the username
        }
        $profile = array_intersect_key($d, array_flip(Auth::PROFILE_FIELDS));
        $d = array_diff_key($d, $profile);
        if ($d) Db::update('users', $id, $d);
        if ($profile) Auth::saveProfile($id, $profile);
        if (isset($d['is_active']) && !$d['is_active']) Db::exec('UPDATE refresh_tokens SET revoked = 1 WHERE user_id = ?', [$id]);
        Audit::log($r->user, 'student.update', 'user', $id, array_keys($d + $profile));
        return Auth::publicUser(self::student($id));
    }

    public static function deactivate(Request $r): ?array
    {
        $id = $r->int('id');
        self::guard($r, $id);
        Db::update('users', $id, ['is_active' => 0]);
        Db::exec('UPDATE refresh_tokens SET revoked = 1 WHERE user_id = ?', [$id]);
        Audit::log($r->user, 'student.deactivate', 'user', $id);
        return null;
    }

    public static function resetPassword(Request $r): array
    {
        $id = $r->int('id');
        self::guard($r, $id);
        $temp = substr(str_replace(['+', '/', '='], '', base64_encode(random_bytes(9))), 0, 10);
        $s = self::student($id);
        $username = $s['username'] ?: Auth::uniqueUsername((string) $s['name']); // v2.1: every student gets a username
        Db::update('users', $id, ['password_hash' => password_hash($temp, PASSWORD_DEFAULT), 'must_change_password' => 1, 'username' => $username]);
        Db::exec('UPDATE refresh_tokens SET revoked = 1 WHERE user_id = ?', [$id]);
        Audit::log($r->user, 'student.reset_password', 'user', $id);
        return ['temporary_password' => $temp, 'username' => $username, 'login_message' => self::loginMessage(['name' => $s['name'], 'username' => $username], $temp)];
    }

    /** The student exists and is the caller's; v1.6: a co-admin also needs "users.manage". */
    // ------------------------------------------------------------------ v2.1 delete a student (owner's choice: delete everything)
    /** What deleting this student removes, so the admin sees it before confirming. */
    private static function deleteCounts(int $id): array
    {
        $n = static fn (string $sql) => (int) Db::value($sql, [$id]);
        return [
            'invoices' => $n('SELECT COUNT(*) FROM fee_records WHERE student_id = ?'),
            'payments' => $n('SELECT COUNT(*) FROM payments WHERE student_id = ?'),
            'test_attempts' => $n('SELECT COUNT(*) FROM attempts WHERE student_id = ?'),
            'attendance' => $n('SELECT COUNT(*) FROM attendance WHERE student_id = ?'),
            'homework' => $n('SELECT COUNT(*) FROM submissions WHERE student_id = ?'),
            'classes' => $n('SELECT COUNT(*) FROM batch_students WHERE student_id = ?'),
            'files' => $n('SELECT COUNT(*) FROM files WHERE owner_id = ?'),
        ];
    }

    /** GET /admin/students/{id}/delete-preview */
    public static function deletePreview(Request $r): array
    {
        $s = self::student($r->int('id'));
        return ['id' => (int) $s['id'], 'name' => $s['name'], 'student_code' => Auth::studentCode((int) $s['id']), 'will_delete' => self::deleteCounts((int) $s['id'])];
    }

    /**
     * DELETE /admin/students/{id}?confirm_name=… — removes the account and EVERYTHING linked to it: fee invoices,
     * payments and receipts, test results, attendance, homework, class places, notifications and uploaded files.
     * Cannot be undone, so the admin types the student's name. The audit log keeps a summary.
     */
    public static function deleteStudent(Request $r): array
    {
        Perms::require($r->user, 'users.manage');
        $id = $r->int('id');
        $s = self::student($id);
        $confirm = trim((string) ($r->query['confirm_name'] ?? $r->input('confirm_name', '')));
        if (mb_strtolower($confirm) !== mb_strtolower(trim((string) $s['name']))) {
            throw new HttpError(409, 'confirm_delete', "Type the student's name exactly to confirm. This deletes the account with all fees, payments, results and attendance, for good.");
        }
        $counts = self::deleteCounts($id);
        $paths = [];
        Db::tx(static function () use ($id, &$paths) {
            Db::exec('UPDATE users SET avatar_file_id = NULL WHERE id = ?', [$id]);
            Db::exec('DELETE FROM payments WHERE student_id = ?', [$id]);      // frees payment screenshots
            Db::exec('DELETE FROM submissions WHERE student_id = ?', [$id]);   // frees homework photos
            Db::exec('UPDATE course_enrollments SET proof_file_id = NULL WHERE student_id = ?', [$id]);
            foreach (Db::all('SELECT id, storage_path FROM files WHERE owner_id = ?', [$id]) as $f) {
                try {
                    Db::exec('DELETE FROM files WHERE id = ?', [$f['id']]);
                    $paths[] = $f['storage_path'];
                } catch (\PDOException) {
                    // still used somewhere else (e.g. shared in a lesson): keep it, owned by the admin
                    Db::exec("UPDATE files SET owner_id = (SELECT id FROM users WHERE role = 'admin' ORDER BY id LIMIT 1) WHERE id = ?", [$f['id']]);
                }
            }
            Db::exec('DELETE FROM users WHERE id = ?', [$id]); // the rest goes with it (ON DELETE CASCADE)
        });
        foreach ($paths as $p) @unlink(\LFA\Storage::dir() . '/' . $p);
        Audit::log($r->user, 'student.delete', 'user', $id, ['name' => $s['name'], 'student_code' => Auth::studentCode($id), 'deleted' => $counts]);
        return ['deleted' => true, 'removed' => $counts];
    }

    private static function guard(Request $r, int $id): void
    {
        self::student($id);
        Auth::assertStudentVisible($r->user, $id);
        if (Auth::isCoAdmin($r->user)) Perms::require($r->user, 'users.manage');
    }

    private static function student(int $id): array
    {
        return Db::one("SELECT * FROM users WHERE id = ? AND role = 'student'", [$id]) ?? throw HttpError::notFound('Student');
    }
}
