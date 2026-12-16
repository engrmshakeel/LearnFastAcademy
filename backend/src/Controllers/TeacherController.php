<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Audit, Auth, Db, HttpError, Perms, Request, V};

/**
 * v1.9 Teacher management (admin): list teachers with what they teach, add a teacher directly (approved, with a
 * temporary password), and delete a teacher.
 *
 * Deleting never deletes the academy's work: classes, lessons, tests, homework, notices, files and live classes the
 * teacher created move to the main admin first, and subjects they taught become "no teacher". Only the account, its
 * sign-in sessions and its personal messages go. The admin types the teacher's name to confirm.
 */
final class TeacherController
{
    /** GET /admin/teacher-accounts?q=&status=active|inactive|pending */
    public static function index(Request $r): array
    {
        $where = ["u.role = 'teacher'"];
        $args = [];
        if (($q = trim((string) ($r->query['q'] ?? ''))) !== '') {
            $where[] = '(u.name LIKE ? OR u.phone LIKE ? OR u.email LIKE ? OR u.username LIKE ?)';
            array_push($args, "%$q%", "%$q%", "%$q%", "%$q%");
        }
        $st = $r->query['status'] ?? '';
        if ($st === 'active') $where[] = "u.is_active = 1 AND u.approval_status = 'approved'";
        if ($st === 'inactive') $where[] = 'u.is_active = 0';
        if ($st === 'pending') $where[] = "u.approval_status = 'pending'";
        $rows = Db::all('SELECT u.*, p.qualification, p.skills, p.subjects AS profile_subjects,
                (SELECT COUNT(DISTINCT s.batch_id) FROM subjects s JOIN batches b ON b.id = s.batch_id WHERE s.teacher_id = u.id AND b.is_archived = 0) AS class_count,
                (SELECT COUNT(*) FROM subjects s WHERE s.teacher_id = u.id) AS subject_count,
                (SELECT GROUP_CONCAT(DISTINCT b.name ORDER BY b.name SEPARATOR ", ") FROM subjects s JOIN batches b ON b.id = s.batch_id
                   WHERE s.teacher_id = u.id AND b.is_archived = 0) AS class_names
            FROM users u LEFT JOIN user_profiles p ON p.user_id = u.id WHERE ' . implode(' AND ', $where) . ' ORDER BY u.is_active DESC, u.name', $args);
        return array_map(static fn ($u) => [
            'id' => (int) $u['id'], 'name' => $u['name'], 'phone' => $u['phone'], 'email' => $u['email'], 'username' => $u['username'],
            'is_active' => (bool) $u['is_active'], 'approval_status' => $u['approval_status'], 'is_co_admin' => (bool) $u['extended_access'],
            'qualification' => $u['qualification'], 'skills' => $u['skills'], 'subjects' => $u['profile_subjects'],
            'class_count' => (int) $u['class_count'], 'subject_count' => (int) $u['subject_count'], 'class_names' => $u['class_names'],
            'created_at' => $u['created_at'],
        ], $rows);
    }

    /** POST /admin/teacher-accounts {name, phone?, email?, username?, qualification?, subjects?, password?} → teacher + temporary_password */
    public static function create(Request $r): array
    {
        Perms::require($r->user, 'users.manage');
        $d = V::check($r->body(), [
            'name' => 'required|min:2|max:120', 'phone' => 'phone', 'email' => 'email|max:190', 'username' => 'max:40',
            'qualification' => 'max:160', 'subjects' => 'max:500', 'password' => 'min:8|max:72',
        ]);
        $errors = [];
        if (empty($d['phone']) && empty($d['email'])) $errors['phone'] = 'Enter a mobile number or an email so the teacher can sign in.';
        $phone = !empty($d['phone']) ? V::normalizePhone($d['phone']) : null;
        $email = !empty($d['email']) ? strtolower($d['email']) : null;
        $username = !empty($d['username']) ? Auth::cleanUsername($d['username']) : null;
        if (!empty($d['username']) && !$username) $errors['username'] = 'Use 3–30 letters, numbers, dots or underscores.';
        if ($phone && Db::value('SELECT 1 FROM users WHERE phone = ?', [$phone])) $errors['phone'] = 'This mobile number already has an account.';
        if ($email && Db::value('SELECT 1 FROM users WHERE email = ?', [$email])) $errors['email'] = 'This email already has an account.';
        if ($username && Db::value('SELECT 1 FROM users WHERE username = ?', [$username])) $errors['username'] = 'This username is taken.';
        if ($errors) throw HttpError::validation($errors);
        $temp = $d['password'] ?? substr(str_replace(['+', '/', '='], '', base64_encode(random_bytes(9))), 0, 10);
        $id = Db::tx(static function () use ($d, $phone, $email, $username, $temp) {
            $id = Db::insert('users', [
                'role' => 'teacher', 'name' => trim($d['name']), 'phone' => $phone, 'email' => $email, 'username' => $username,
                'password_hash' => password_hash($temp, PASSWORD_DEFAULT), 'approval_status' => 'approved',
            ]);
            if (!empty($d['qualification']) || !empty($d['subjects'])) {
                Db::exec('INSERT INTO user_profiles (user_id, qualification, subjects) VALUES (?, ?, ?)',
                    [$id, $d['qualification'] ?? null, $d['subjects'] ?? null]);
            }
            return $id;
        });
        Audit::log($r->user, 'teacher.create', 'user', $id, ['name' => $d['name']]);
        $u = Auth::publicUser(Db::one('SELECT * FROM users WHERE id = ?', [$id]));
        $u['temporary_password'] = $temp; // shown once to the admin
        return $u;
    }

    /** DELETE /admin/teacher-accounts/{id}?confirm_name=… — the teacher's work moves to the main admin first. */
    public static function delete(Request $r): array
    {
        Perms::require($r->user, 'users.manage');
        $id = $r->int('id');
        $t = Db::one('SELECT * FROM users WHERE id = ?', [$id]) ?? throw HttpError::notFound('Teacher');
        if ($t['role'] !== 'teacher') throw HttpError::validation(['id' => $t['role'] === 'admin' ? 'The admin account cannot be deleted.' : 'Only teachers can be deleted here. Deactivate students instead, so their fee and test records stay.']);
        if ((int) $t['id'] === (int) $r->user['id']) throw HttpError::forbidden('You cannot delete your own account.');
        if (!empty($t['extended_access']) && empty($r->user['is_main_admin'])) throw HttpError::forbidden('Only the main admin can delete a co-admin.');
        $confirm = trim((string) ($r->query['confirm_name'] ?? $r->input('confirm_name', '')));
        if (mb_strtolower($confirm) !== mb_strtolower(trim((string) $t['name']))) {
            throw new HttpError(409, 'confirm_delete', 'Type the teacher\'s name exactly to confirm. Their classes, lessons and tests are kept and move to the admin.');
        }
        $adminId = (int) (Db::value("SELECT id FROM users WHERE role = 'admin' ORDER BY id LIMIT 1") ?? $r->user['id']);
        $moved = self::erase($id, $adminId);
        Audit::log($r->user, 'teacher.delete', 'user', $id, ['name' => $t['name'], 'items_moved_to_admin' => $moved]);
        return ['deleted' => true, 'items_moved' => $moved];
    }

    /**
     * Deletes a teacher account but keeps the academy's work: everything they created (classes, lessons, files, tests,
     * notices, live classes, …) moves to the admin; subjects they taught show "no teacher". Used by the admin's delete
     * and (v2.5) by a teacher deleting their own account. Returns how many records moved.
     */
    public static function erase(int $id, int $adminId): int
    {
        return Db::tx(static function () use ($id, $adminId) {
            $moved = 0;
            // Every "who made this" column. v2.5 fix: citations.owner_id is a book/video id, not a person — never touch it.
            foreach (Db::all("SELECT TABLE_NAME AS t, COLUMN_NAME AS c FROM information_schema.COLUMNS
                    WHERE TABLE_SCHEMA = DATABASE() AND COLUMN_NAME IN ('created_by', 'owner_id', 'uploaded_by', 'decided_by', 'updated_by', 'handled_by')
                    AND TABLE_NAME NOT IN ('users', 'citations')") as $col) {
                $moved += Db::exec("UPDATE `{$col['t']}` SET `{$col['c']}` = ? WHERE `{$col['c']}` = ?", [$adminId, $id]);
            }
            Db::exec('UPDATE subjects SET teacher_id = NULL WHERE teacher_id = ?', [$id]);
            Db::exec('DELETE FROM users WHERE id = ?', [$id]);
            return $moved;
        });
    }
}
