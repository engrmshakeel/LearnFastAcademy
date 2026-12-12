<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Audit, Auth, Db, HttpError, Notify, RateLimiter, Request, V};

/**
 * v1.5 teacher requests, approved by the admin or a co-admin:
 *  - add_student     a teacher picks a student from the academy list to join a class they teach
 *  - remove_student  a teacher asks to take one of their students out of a class
 *  - teach_subject   a teacher asks to teach a subject (one teacher can teach many subjects once approved)
 * Admins and co-admins make these changes directly.
 */
final class TeacherRequestController
{
    private const KINDS = ['add_student', 'remove_student', 'teach_subject'];

    /** GET /teacher-requests?status=&kind= — a teacher sees their own; admins see everyone's. */
    public static function index(Request $r): array
    {
        $where = ['1 = 1'];
        $args = [];
        if (empty($r->user['is_admin'])) { $where[] = 'q.teacher_id = ?'; $args[] = $r->user['id']; }
        $status = (string) ($r->query['status'] ?? '');
        if ($status !== '') {
            if (!in_array($status, ['pending', 'approved', 'rejected', 'cancelled'], true)) throw HttpError::validation(['status' => 'Invalid value.']);
            $where[] = 'q.status = ?'; $args[] = $status;
        }
        $kind = (string) ($r->query['kind'] ?? '');
        if ($kind !== '') {
            if (!in_array($kind, self::KINDS, true)) throw HttpError::validation(['kind' => 'Invalid value.']);
            $where[] = 'q.kind = ?'; $args[] = $kind;
        }
        return array_map([self::class, 'map'], Db::all(self::SELECT . ' WHERE ' . implode(' AND ', $where)
            . " ORDER BY (q.status = 'pending') DESC, q.id DESC LIMIT 300", $args));
    }

    /** POST /teacher-requests {kind, batch_id?, subject_id?, student_id?, note?} */
    public static function create(Request $r): array
    {
        $u = $r->user;
        if (!empty($u['is_admin'])) throw new HttpError(409, 'not_needed', 'Admins can make this change directly.');
        $d = V::check($r->body(), [
            'kind' => 'required|in:' . implode(',', self::KINDS), 'batch_id' => 'int', 'subject_id' => 'int', 'student_id' => 'int', 'note' => 'max:500',
        ]);
        RateLimiter::hit('treq:' . $u['id'], 60, 3600);
        $id = self::open($u, $d);
        Notify::admins('teacher_request', 'New teacher request from ' . $u['name'], str_replace('_', ' ', $d['kind']), '/app/requests');
        return self::map(self::one($id));
    }

    /**
     * Validates and stores one pending request (or returns the one already waiting). Also used when a teacher adds or
     * removes students with the older class screens.
     */
    public static function open(array $u, array $d): int
    {
        $kind = $d['kind'];
        $student = isset($d['student_id']) ? (int) $d['student_id'] : null;
        $subject = isset($d['subject_id']) ? (int) $d['subject_id'] : null;
        if ($kind === 'teach_subject') {
            $s = Db::one('SELECT id, batch_id, teacher_id FROM subjects WHERE id = ?', [$subject ?? 0]) ?? throw HttpError::notFound('Subject');
            if ((int) $s['teacher_id'] === (int) $u['id']) throw new HttpError(409, 'already_teacher', 'You already teach this subject.');
            $batch = (int) $s['batch_id'];
            $student = null;
        } else {
            $batch = (int) ($d['batch_id'] ?? 0);
            if (!$batch || !Db::value('SELECT 1 FROM batches WHERE id = ?', [$batch])) throw HttpError::notFound('Class');
            if (!Auth::teaches($u, $batch)) throw HttpError::forbidden('You can only add or remove students in a class you teach.');
            if (!$student || !Db::value("SELECT 1 FROM users WHERE id = ? AND role = 'student' AND is_active = 1", [$student])) {
                throw HttpError::notFound('Student');
            }
            $member = (bool) Db::value('SELECT 1 FROM batch_students WHERE batch_id = ? AND student_id = ?
                                        AND (access_until IS NULL OR access_until > NOW())', [$batch, $student]);
            if ($kind === 'add_student' && $member) throw new HttpError(409, 'already_member', 'This student is already in the class.');
            if ($kind === 'remove_student') {
                if (!$member) throw new HttpError(409, 'not_member', 'This student is not in the class.');
                Auth::assertStudentVisible($u, $student);
            }
            $subject = null;
        }
        $existing = Db::value("SELECT id FROM teacher_requests WHERE kind = ? AND teacher_id = ? AND batch_id = ? AND status = 'pending'
                               AND subject_id <=> ? AND student_id <=> ?", [$kind, $u['id'], $batch, $subject, $student]);
        if ($existing) return (int) $existing;
        return Db::insert('teacher_requests', ['kind' => $kind, 'teacher_id' => $u['id'], 'batch_id' => $batch,
            'subject_id' => $subject, 'student_id' => $student, 'note' => $d['note'] ?? null]);
    }

    /** DELETE /teacher-requests/{id} — the teacher withdraws a request that is still waiting. */
    public static function cancel(Request $r): array
    {
        $q = self::one($r->int('id'));
        if ((int) $q['teacher_id'] !== (int) $r->user['id']) throw HttpError::forbidden();
        if ($q['status'] !== 'pending') throw new HttpError(409, 'not_pending', 'This request was already decided.');
        Db::update('teacher_requests', (int) $q['id'], ['status' => 'cancelled', 'decided_at' => date('Y-m-d H:i:s')]);
        return self::map(self::one((int) $q['id']));
    }

    /** POST /admin/teacher-requests/{id}/approve {admin_note?} */
    public static function approve(Request $r): array
    {
        $q = self::one($r->int('id'));
        if ($q['status'] !== 'pending') throw new HttpError(409, 'not_pending', 'This request was already decided.');
        $d = V::check($r->body(), ['admin_note' => 'max:500']);
        $by = (int) $r->user['id'];
        Db::tx(static function () use ($q, $d, $by) {
            $batch = (int) $q['batch_id'];
            $teacher = (int) $q['teacher_id'];
            if ($q['kind'] === 'teach_subject') {
                $old = Db::value('SELECT teacher_id FROM subjects WHERE id = ?', [$q['subject_id']]);
                Db::exec('UPDATE subjects SET teacher_id = ? WHERE id = ?', [$teacher, $q['subject_id']]);
                // Students who followed the subject's usual teacher move to the new one; personal choices stay.
                Db::exec('UPDATE student_subject_teachers SET teacher_id = ?, assigned_by = ?, assigned_at = NOW()
                          WHERE subject_id = ? AND teacher_id <=> ?', [$teacher, $by, $q['subject_id'], $old]);
            } elseif ($q['kind'] === 'add_student') {
                $sid = (int) $q['student_id'];
                Db::exec("UPDATE course_enrollments SET status = 'cancelled', decided_at = NOW() WHERE batch_id = ? AND student_id = ? AND status = 'pending'",
                    [$batch, $sid]);
                $eid = Db::insert('course_enrollments', ['batch_id' => $batch, 'student_id' => $sid, 'method' => 'teacher',
                    'note' => 'Added by ' . Db::value('SELECT name FROM users WHERE id = ?', [$teacher])]);
                CourseController::activate($eid, null, $by);
                // The requesting teacher teaches this student every subject they teach in the class.
                $mine = [];
                foreach (Db::all('SELECT DISTINCT s.id FROM subjects s LEFT JOIN student_subject_teachers t ON t.subject_id = s.id
                                  WHERE s.batch_id = ? AND (s.teacher_id = ? OR t.teacher_id = ?)', [$batch, $teacher, $teacher]) as $s) {
                    $mine[(int) $s['id']] = $teacher;
                }
                ClassController::assignTeachers($batch, $sid, $mine, $by);
            } else { // remove_student
                $sid = (int) $q['student_id'];
                Db::exec("UPDATE course_enrollments SET status = 'cancelled', decided_at = NOW(), decided_by = ?
                          WHERE batch_id = ? AND student_id = ? AND status IN ('active', 'pending')", [$by, $batch, $sid]);
                Db::exec('DELETE FROM batch_students WHERE batch_id = ? AND student_id = ?', [$batch, $sid]);
                Db::exec('DELETE FROM student_subject_teachers WHERE batch_id = ? AND student_id = ?', [$batch, $sid]);
            }
            Db::update('teacher_requests', (int) $q['id'], ['status' => 'approved', 'decided_at' => date('Y-m-d H:i:s'),
                'decided_by' => $by, 'admin_note' => $d['admin_note'] ?? null]);
            // Another teacher waiting to teach the same subject is turned down automatically.
            if ($q['kind'] === 'teach_subject') {
                Db::exec("UPDATE teacher_requests SET status = 'rejected', decided_at = NOW(), decided_by = ?, admin_note = 'Another teacher was chosen.'
                          WHERE kind = 'teach_subject' AND subject_id = ? AND status = 'pending' AND id <> ?", [$by, $q['subject_id'], $q['id']]);
            }
        });
        Audit::log($r->user, 'teacher_request.approve', 'teacher_request', (int) $q['id'], ['kind' => $q['kind'], 'teacher_id' => (int) $q['teacher_id']]);
        Notify::users((int) $q['teacher_id'], 'teacher_request_approved', 'Your request was approved', str_replace('_', ' ', $q['kind'])
            . (!empty($d['admin_note']) ? ' — ' . $d['admin_note'] : ''), '/app/requests');
        return self::map(self::one((int) $q['id']));
    }

    /** POST /admin/teacher-requests/{id}/reject {admin_note?} */
    public static function reject(Request $r): array
    {
        $q = self::one($r->int('id'));
        if ($q['status'] !== 'pending') throw new HttpError(409, 'not_pending', 'This request was already decided.');
        $d = V::check($r->body(), ['admin_note' => 'max:500']);
        Db::update('teacher_requests', (int) $q['id'], ['status' => 'rejected', 'decided_at' => date('Y-m-d H:i:s'),
            'decided_by' => $r->user['id'], 'admin_note' => $d['admin_note'] ?? null]);
        Audit::log($r->user, 'teacher_request.reject', 'teacher_request', (int) $q['id'], ['reason' => $d['admin_note'] ?? null]);
        Notify::users((int) $q['teacher_id'], 'teacher_request_rejected', 'Your request was not approved', str_replace('_', ' ', $q['kind'])
            . (!empty($d['admin_note']) ? ' — ' . $d['admin_note'] : ''), '/app/requests');
        return self::map(self::one((int) $q['id']));
    }

    /**
     * GET /teacher/student-directory?batch_id=&q= — active students a teacher can ask to add to a class they teach
     * (not already in it), with any request already waiting.
     */
    public static function directory(Request $r): array
    {
        $batch = (int) ($r->queryInt('batch_id') ?? 0);
        if (!$batch || !Db::value('SELECT 1 FROM batches WHERE id = ?', [$batch])) throw HttpError::notFound('Class');
        if (!Auth::teaches($r->user, $batch)) throw HttpError::forbidden('You can only add students to a class you teach.');
        $where = ["u.role = 'student'", 'u.is_active = 1', "u.approval_status = 'approved'",
            'u.id NOT IN (SELECT student_id FROM batch_students WHERE batch_id = ? AND (access_until IS NULL OR access_until > NOW()))'];
        $args = [$batch];
        $q = trim((string) ($r->query['q'] ?? ''));
        if ($q !== '') {
            $where[] = '(u.name LIKE ? OR u.roll_no LIKE ? OR p.class_level LIKE ? OR p.area LIKE ?)';
            array_push($args, "%$q%", "%$q%", "%$q%", "%$q%");
        }
        $rows = Db::all(
            "SELECT u.id, u.name, u.roll_no, p.class_level, p.area,
                    (SELECT status FROM teacher_requests t WHERE t.kind = 'add_student' AND t.batch_id = ? AND t.student_id = u.id
                     AND t.status = 'pending' LIMIT 1) AS pending
             FROM users u LEFT JOIN user_profiles p ON p.user_id = u.id
             WHERE " . implode(' AND ', $where) . ' ORDER BY u.name LIMIT 100', [$batch, ...$args]);
        return array_map(static fn ($s) => [
            'id' => (int) $s['id'], 'name' => $s['name'], 'roll_no' => $s['roll_no'],
            'class_level' => $s['class_level'], 'area' => $s['area'], 'request_pending' => $s['pending'] !== null,
        ], $rows);
    }

    // ------------------------------------------------------------------ helpers
    private const SELECT = "SELECT q.*, t.name AS teacher_name, b.name AS batch_name, b.is_course, s.name AS subject_name,
          ct.name AS current_teacher_name, st.name AS student_name, st.roll_no
        FROM teacher_requests q
        JOIN users t ON t.id = q.teacher_id
        JOIN batches b ON b.id = q.batch_id
        LEFT JOIN subjects s ON s.id = q.subject_id
        LEFT JOIN users ct ON ct.id = s.teacher_id
        LEFT JOIN users st ON st.id = q.student_id";

    private static function one(int $id): array
    {
        return Db::one(self::SELECT . ' WHERE q.id = ?', [$id]) ?? throw HttpError::notFound('Request');
    }

    private static function map(array $q): array
    {
        return [
            'id' => (int) $q['id'], 'kind' => $q['kind'], 'status' => $q['status'],
            'teacher_id' => (int) $q['teacher_id'], 'teacher_name' => $q['teacher_name'],
            'batch_id' => (int) $q['batch_id'], 'batch_name' => $q['batch_name'], 'is_course' => (bool) $q['is_course'],
            'subject_id' => $q['subject_id'] !== null ? (int) $q['subject_id'] : null, 'subject_name' => $q['subject_name'],
            'current_teacher_name' => $q['kind'] === 'teach_subject' ? $q['current_teacher_name'] : null,
            'student_id' => $q['student_id'] !== null ? (int) $q['student_id'] : null, 'student_name' => $q['student_name'], 'roll_no' => $q['roll_no'],
            'note' => $q['note'], 'admin_note' => $q['admin_note'], 'requested_at' => $q['requested_at'], 'decided_at' => $q['decided_at'],
        ];
    }
}
