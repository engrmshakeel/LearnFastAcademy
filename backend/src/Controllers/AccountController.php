<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Audit, Auth, Db, HttpError, Notify, Perms, RateLimiter, Request, Storage, V};

/**
 * v2.5 Account deletion (required by Google Play for apps with sign-up).
 *  - Students and teachers delete their own account from the app or the website (password + typed DELETE).
 *  - Students: everything personal is removed (profile, photo, homework, test results, attendance, messages, files,
 *    classes, enrolments, notifications). Fee invoices and payment records are KEPT for the academy's accounts, without
 *    the name, phone, payment screenshots or notes (owner's decision) — the row shows "Deleted student LFA-00042".
 *  - Teachers: the same as the admin's teacher delete — their classes, lessons and tests stay and move to the admin.
 *  - People who cannot sign in send a request from the public /delete-account page; an admin completes it.
 */
final class AccountController
{
    /** POST /me/delete {password, confirm: "DELETE"} */
    public static function deleteSelf(Request $r): array
    {
        $u = Db::one('SELECT * FROM users WHERE id = ?', [(int) $r->user['id']]) ?? throw HttpError::notFound('Account');
        if ($u['role'] === 'admin') throw HttpError::validation(['confirm' => 'The main admin account cannot be deleted.']);
        $d = V::check($r->body(), ['password' => 'required|max:200', 'confirm' => 'required|max:20']);
        RateLimiter::hit('selfdel:' . $u['id'], 5, 3600);
        if (!password_verify((string) $d['password'], (string) $u['password_hash'])) throw HttpError::validation(['password' => 'This password is not correct.']);
        if (trim((string) $d['confirm']) !== 'DELETE') throw new HttpError(409, 'confirm_delete', 'Type DELETE in capital letters to confirm.');
        $code = Auth::studentCode((int) $u['id']);
        if ($u['role'] === 'teacher') {
            $adminId = (int) (Db::value("SELECT id FROM users WHERE role = 'admin' ORDER BY id LIMIT 1") ?? 0);
            $moved = TeacherController::erase((int) $u['id'], $adminId);
            Audit::log(null, 'account.self_delete', 'user', (int) $u['id'], ['role' => 'teacher', 'items_moved_to_admin' => $moved]);
        } else {
            $removed = self::anonymiseStudent((int) $u['id']);
            Audit::log(null, 'account.self_delete', 'user', (int) $u['id'], ['role' => 'student', 'student_code' => $code, 'removed' => $removed]);
        }
        Db::exec("UPDATE account_deletion_requests SET status = 'done', handled_at = NOW() WHERE user_id = ? AND status = 'open'", [$u['id']]);
        Notify::admins('account_deleted', '🗑 An account was deleted', ($u['role'] === 'teacher' ? 'A teacher' : "Student $code") . ' deleted their own account.', '/app/admin?tab=users');
        return ['deleted' => true];
    }

    /**
     * Removes a student's personal data but keeps fee invoices and payments (anonymised) for the academy's accounts.
     * @return array<string,int> what was removed
     */
    public static function anonymiseStudent(int $id): array
    {
        $paths = [];
        $n = static fn (string $sql) => Db::exec($sql, [$id]);
        $removed = Db::tx(static function () use ($id, $n, &$paths) {
            $c = [];
            // payments stay; their screenshots and free-text notes go
            $proofs = array_map('intval', array_column(Db::all('SELECT proof_file_id FROM payments WHERE student_id = ? AND proof_file_id IS NOT NULL
                UNION SELECT proof_file_id FROM course_enrollments WHERE student_id = ? AND proof_file_id IS NOT NULL', [$id, $id]), 'proof_file_id'));
            $n('UPDATE payments SET proof_file_id = NULL, ocr_json = NULL, note = NULL WHERE student_id = ?');
            $n('UPDATE users SET avatar_file_id = NULL WHERE id = ?');
            $c['homework'] = $n('DELETE FROM submissions WHERE student_id = ?');
            $c['test_results'] = $n('DELETE FROM attempts WHERE student_id = ?');
            $c['attendance'] = $n('DELETE FROM attendance WHERE student_id = ?');
            $c['classes'] = $n('DELETE FROM batch_students WHERE student_id = ?');
            $n('DELETE FROM student_subject_teachers WHERE student_id = ?');
            $c['enrolments'] = $n('DELETE FROM course_enrollments WHERE student_id = ?');
            $n('DELETE FROM teacher_requests WHERE student_id = ?');
            $c['messages'] = $n('DELETE FROM discussion_messages WHERE user_id = ?');
            foreach (['doubt_replies' => 'author_id', 'doubts' => 'author_id'] as $t => $col) {
                try { Db::exec("DELETE FROM $t WHERE $col = ?", [$id]); } catch (\PDOException) { /* answered doubts stay, anonymised below */ }
            }
            foreach (['user_profiles' => 'user_id', 'refresh_tokens' => 'user_id', 'notifications' => 'user_id', 'user_permissions' => 'user_id',
                      'video_progress' => 'user_id', 'live_class_joins' => 'user_id', 'upload_sessions' => 'user_id', 'discussion_blocks' => 'user_id'] as $t => $col) {
                Db::exec("DELETE FROM $t WHERE $col = ?", [$id]);
            }
            Db::exec('UPDATE whatsapp_log SET student_id = NULL WHERE student_id = ?', [$id]);
            $files = Db::all('SELECT id, storage_path FROM files WHERE owner_id = ?' . ($proofs ? ' OR id IN (' . implode(',', $proofs) . ')' : ''), [$id]);
            $c['files'] = 0;
            foreach ($files as $f) {
                try {
                    Db::exec('DELETE FROM files WHERE id = ?', [$f['id']]);
                    $paths[] = $f['storage_path'];
                    $c['files']++;
                } catch (\PDOException) {
                    // still used by a lesson (e.g. shared with the class): keep it, owned by the admin
                    Db::exec("UPDATE files SET owner_id = (SELECT id FROM users WHERE role = 'admin' ORDER BY id LIMIT 1) WHERE id = ?", [$f['id']]);
                }
            }
            // the account row stays so fee records keep their link, but nothing identifies the person any more
            Db::exec("UPDATE users SET name = ?, email = NULL, phone = NULL, username = NULL, roll_no = NULL, handle = NULL, guardian_phone = NULL,
                whatsapp = NULL, password_hash = '', must_change_password = 0, is_active = 0, approval_status = 'rejected', deleted_at = NOW() WHERE id = ?",
                ['Deleted student ' . Auth::studentCode($id), $id]);
            return $c;
        });
        foreach ($paths as $p) @unlink(Storage::dir() . '/' . $p);
        return $removed;
    }

    /** POST /account-deletion-requests {name, phone, note?} — public form on /delete-account for people who cannot sign in. */
    public static function request(Request $r): array
    {
        RateLimiter::hit('delreq:' . ($_SERVER['REMOTE_ADDR'] ?? 'x'), 5, 3600);
        $d = V::check($r->body(), ['name' => 'required|min:2|max:120', 'phone' => 'required|phone', 'note' => 'max:500']);
        $phone = V::normalizePhone($d['phone']);
        $uid = Db::value('SELECT id FROM users WHERE phone = ? AND deleted_at IS NULL', [$phone]);
        $id = Db::insert('account_deletion_requests', ['name' => $d['name'], 'phone' => $phone, 'note' => $d['note'] ?? null, 'user_id' => $uid ?: null]);
        Notify::admins('deletion_request', '🗑 Account deletion request', $d['name'] . ' asked for their account to be deleted.', '/app/admin?tab=deletion');
        return ['received' => true, 'id' => $id,
            'message' => 'Your request was received. The academy checks it and deletes the account within 7 days. You will be contacted on this number if anything is unclear.'];
    }

    /** GET /admin/deletion-requests?status=open|done|rejected */
    public static function requests(Request $r): array
    {
        Perms::require($r->user, 'users.manage');
        $status = in_array($r->query['status'] ?? '', ['open', 'done', 'rejected'], true) ? $r->query['status'] : 'open';
        $rows = Db::all("SELECT d.*, u.name AS account_name, u.role AS account_role, u.deleted_at AS account_deleted_at
            FROM account_deletion_requests d LEFT JOIN users u ON u.id = d.user_id WHERE d.status = ? ORDER BY d.id DESC LIMIT 200", [$status]);
        return ['open' => (int) Db::value("SELECT COUNT(*) FROM account_deletion_requests WHERE status = 'open'"),
            'items' => array_map(static fn ($x) => [
                'id' => (int) $x['id'], 'name' => $x['name'], 'phone' => $x['phone'], 'note' => $x['note'], 'status' => $x['status'],
                'user_id' => $x['user_id'] ? (int) $x['user_id'] : null, 'account_name' => $x['account_name'], 'account_role' => $x['account_role'],
                'account_deleted' => $x['account_deleted_at'] !== null, 'created_at' => $x['created_at'], 'handled_at' => $x['handled_at'],
            ], $rows)];
    }

    /**
     * PATCH /admin/deletion-requests/{id} {action: delete|reject|done, confirm_name?}
     * delete = remove the matched account the same way as a self-delete (type the account's name); done/reject = close it.
     */
    public static function handle(Request $r): array
    {
        Perms::require($r->user, 'users.manage');
        $req = Db::one('SELECT * FROM account_deletion_requests WHERE id = ?', [$r->int('id')]) ?? throw HttpError::notFound('Request');
        $d = V::check($r->body(), ['action' => 'required|in:delete,reject,done', 'confirm_name' => 'max:120']);
        if ($d['action'] === 'delete') {
            $u = $req['user_id'] ? Db::one('SELECT * FROM users WHERE id = ? AND deleted_at IS NULL', [$req['user_id']]) : null;
            if (!$u) throw HttpError::validation(['action' => 'No account matches this phone number. Check it, then mark the request as done or rejected.']);
            if ($u['role'] === 'admin') throw HttpError::validation(['action' => 'The main admin account cannot be deleted.']);
            if (mb_strtolower(trim((string) ($d['confirm_name'] ?? ''))) !== mb_strtolower(trim((string) $u['name']))) {
                throw new HttpError(409, 'confirm_delete', "Type the account's name exactly to confirm.");
            }
            if ($u['role'] === 'teacher') {
                $adminId = (int) (Db::value("SELECT id FROM users WHERE role = 'admin' ORDER BY id LIMIT 1") ?? $r->user['id']);
                TeacherController::erase((int) $u['id'], $adminId);
            } else {
                self::anonymiseStudent((int) $u['id']);
            }
        }
        Db::exec('UPDATE account_deletion_requests SET status = ?, handled_by = ?, handled_at = NOW() WHERE id = ?',
            [$d['action'] === 'reject' ? 'rejected' : 'done', $r->user['id'], $req['id']]);
        Audit::log($r->user, 'account.deletion_request', 'account_deletion_request', (int) $req['id'], ['action' => $d['action'], 'user_id' => $req['user_id']]);
        return ['ok' => true, 'status' => $d['action'] === 'reject' ? 'rejected' : 'done'];
    }
}
