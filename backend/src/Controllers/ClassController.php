<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Auth, Db, HttpError, Notify, Payments, RateLimiter, Request, Settings, V};

/**
 * v1.4 open sign-up: a new student lands in their panel at once and sees every class (tuition batch), but opens one
 * only after the admin approves their join request. The request may carry fee payment details (JazzCash / Easypaisa /
 * bank reference). Requests use course_enrollments, so the admin approves classes and paid courses on one screen.
 * On approval the admin confirms the teacher of each subject for that student (student_subject_teachers);
 * subjects without a per-student choice fall back to the subject's default teacher (subjects.teacher_id).
 */
final class ClassController
{
    private const SELECT = "SELECT b.*,
          (SELECT COUNT(*) FROM batch_students bs WHERE bs.batch_id = b.id AND (bs.access_until IS NULL OR bs.access_until > NOW())) AS student_count,
          (SELECT COUNT(*) FROM course_enrollments pe WHERE pe.batch_id = b.id AND pe.status = 'pending') AS pending_count,
          (SELECT CONCAT(e.id, '|', e.status) FROM course_enrollments e
            WHERE e.batch_id = b.id AND e.student_id = ? ORDER BY e.id DESC LIMIT 1) AS my_latest
        FROM batches b";

    /**
     * GET /classes — students: every open class with their status; teachers (v1.5): every open class too, marked with
     * the ones they teach and their requests to teach a subject; admins: all.
     */
    public static function index(Request $r): array
    {
        $u = $r->user;
        if ($u['role'] === 'student') {
            $rows = Db::all(self::SELECT . ' WHERE b.is_course = 0 AND b.is_archived = 0 ORDER BY b.grade, b.name', [$u['id']]);
        } elseif (Auth::isScopedTeacher($u)) {
            $ids = Auth::teachIds($u) ?: [0];
            $rows = Db::all(self::SELECT . ' WHERE b.is_course = 0 AND (b.is_archived = 0 OR b.id IN (' . implode(',', $ids) . '))
                ORDER BY b.is_archived, b.grade, b.name', [$u['id']]);
        } else {
            $ids = Auth::batchIds($u) ?: [0];
            $rows = Db::all(self::SELECT . ' WHERE b.is_course = 0 AND b.id IN (' . implode(',', $ids) . ') ORDER BY b.is_archived, b.grade, b.name', [$u['id']]);
        }
        $subjects = self::subjectsFor(array_map(static fn ($b) => (int) $b['id'], $rows));
        return array_map(static fn ($b) => self::map($b, $u, $subjects[(int) $b['id']] ?? []), $rows);
    }

    /** GET /classes/{id} — class page with subjects, teachers, my request; admins also get the teacher list. */
    public static function show(Request $r): array
    {
        $b = self::find($r->int('id'), $r->user);
        $id = (int) $b['id'];
        $out = self::map($b, $r->user, self::subjectsFor([$id])[$id] ?? []);
        $out['payment_instructions'] = Settings::text('course_payment_instructions') ?: null;
        $out['payment_accounts'] = Settings::paymentAccounts(); // v1.6 JazzCash + Bank Al Habib with copy buttons
        $out['my_request'] = $r->user['role'] === 'student' ? CourseController::mapEnrollment(Db::one(
            'SELECT e.*, NULL AS student_name, NULL AS course_name, 0 AS is_course FROM course_enrollments e
             WHERE e.batch_id = ? AND e.student_id = ? ORDER BY e.id DESC LIMIT 1', [$id, $r->user['id']])) : null;
        if (!empty($r->user['is_admin'])) $out['teacher_options'] = self::teacherOptions();
        return $out;
    }

    /**
     * POST /classes/{id}/join {method, proof_file_id, ocr_text?, txn_ref?, amount?, note?}.
     * v1.5: when the class has a fee, a payment screenshot is required ("pay later" and cash are gone);
     * a class without a fee needs only the request.
     */
    public static function join(Request $r): array
    {
        $b = self::find($r->int('id'), $r->user);
        if ((int) $b['is_archived']) throw HttpError::forbidden('This class is closed for new students.');
        $id = (int) $b['id'];
        $sid = (int) $r->user['id'];
        if (in_array($id, Auth::batchIds($r->user), true)) throw new HttpError(409, 'already_member', 'You are already in this class.');
        RateLimiter::hit('join:' . $sid, 10, 3600);
        $fee = $b['monthly_fee'] !== null ? (float) $b['monthly_fee'] : 0.0;
        if ($fee > 0) {
            $d = Payments::fromRequest($r->body(), $r->user, $fee);
        } else {
            $d = V::check($r->body(), ['note' => 'max:500']) + ['method' => null, 'txn_ref' => null, 'amount' => null, 'proof_file_id' => null, 'ocr_json' => null];
        }
        $pending = Db::value("SELECT id FROM course_enrollments WHERE batch_id = ? AND student_id = ? AND status = 'pending'", [$id, $sid]);
        if ($pending) Db::update('course_enrollments', (int) $pending, $d + ['requested_at' => date('Y-m-d H:i:s')]);
        else Db::insert('course_enrollments', $d + ['batch_id' => $id, 'student_id' => $sid]);
        Notify::admins('class_join_request', 'New class join request: ' . $b['name'], $r->user['name'] . ' asked to join.', '/app/admin');
        return self::show($r);
    }

    /** DELETE /classes/{id}/join — student withdraws a request that is still waiting. */
    public static function cancel(Request $r): array
    {
        Db::exec("UPDATE course_enrollments SET status = 'cancelled', decided_at = NOW() WHERE batch_id = ? AND student_id = ? AND status = 'pending'",
            [$r->int('id'), $r->user['id']]);
        return self::show($r);
    }

    /** POST /payments/read {text} — v1.5: fields found in the text read from a payment screenshot, to fill the form. */
    public static function readReceipt(Request $r): array
    {
        $d = V::check($r->body(), ['text' => 'required|max:6000']);
        RateLimiter::hit('ocr:' . $r->user['id'], 60, 3600);
        return Payments::parse($d['text']);
    }

    // ------------------------------------------------------------------ teachers per student
    /** GET /admin/users/{id}/teachers — a student's classes with the teacher of every subject. */
    public static function studentTeachers(Request $r): array
    {
        $sid = $r->int('id');
        if (!Db::value("SELECT 1 FROM users WHERE id = ? AND role = 'student'", [$sid])) throw HttpError::notFound('Student');
        $classes = Db::all(
            'SELECT b.id, b.name, b.is_course, bs.access_until FROM batch_students bs JOIN batches b ON b.id = bs.batch_id
             WHERE bs.student_id = ? AND (bs.access_until IS NULL OR bs.access_until > NOW()) ORDER BY b.is_course, b.name', [$sid]);
        $subjects = self::subjectsFor(array_map(static fn ($c) => (int) $c['id'], $classes), $sid);
        return [
            'classes' => array_map(static fn ($c) => [
                'id' => (int) $c['id'], 'name' => $c['name'], 'is_course' => (bool) $c['is_course'], 'access_until' => $c['access_until'],
                'subjects' => $subjects[(int) $c['id']] ?? [],
            ], $classes),
            'teacher_options' => self::teacherOptions(),
        ];
    }

    /** PUT /admin/users/{id}/teachers {batch_id, teachers: [{subject_id, teacher_id}]} */
    public static function saveStudentTeachers(Request $r): array
    {
        $sid = $r->int('id');
        $d = V::check($r->body(), ['batch_id' => 'required|int', 'teachers' => 'required|array']);
        if (!Db::value('SELECT 1 FROM batch_students WHERE batch_id = ? AND student_id = ?', [$d['batch_id'], $sid])) {
            throw HttpError::validation(['batch_id' => 'This student is not in that class.']);
        }
        self::assignTeachers($d['batch_id'], $sid, self::validTeachers($d['batch_id'], $d['teachers']), (int) $r->user['id']);
        return self::studentTeachers($r);
    }

    /** @return array<int, ?int> subject_id → teacher_id (null = no teacher) */
    public static function validTeachers(int $batchId, array $list): array
    {
        $out = [];
        $subjects = array_map('intval', array_column(Db::all('SELECT id FROM subjects WHERE batch_id = ?', [$batchId]), 'id'));
        foreach ($list as $k => $row) {
            // accept [{subject_id, teacher_id}] and {subject_id: teacher_id}
            [$subject, $teacher] = is_array($row) ? [$row['subject_id'] ?? null, $row['teacher_id'] ?? null] : [$k, $row];
            $subject = (int) $subject;
            $teacher = $teacher === null || $teacher === '' || (int) $teacher === 0 ? null : (int) $teacher;
            if (!in_array($subject, $subjects, true)) throw HttpError::validation(['teachers' => 'A subject does not belong to this class.']);
            if ($teacher !== null && !Db::value(
                "SELECT 1 FROM users WHERE id = ? AND role IN ('teacher', 'admin') AND is_active = 1 AND approval_status = 'approved'", [$teacher])) {
                throw HttpError::validation(['teachers' => 'Choose an active teacher for every subject.']);
            }
            $out[$subject] = $teacher;
        }
        return $out;
    }

    /** Saves the per-student choice; subjects not given get the subject's default teacher written down. */
    public static function assignTeachers(int $batchId, int $studentId, array $teachers, int $by): void
    {
        if (Db::value('SELECT is_course FROM batches WHERE id = ?', [$batchId])) return;
        foreach (Db::all('SELECT id, teacher_id FROM subjects WHERE batch_id = ?', [$batchId]) as $s) {
            $sid = (int) $s['id'];
            $existing = Db::one('SELECT teacher_id FROM student_subject_teachers WHERE subject_id = ? AND student_id = ?', [$sid, $studentId]);
            if (!array_key_exists($sid, $teachers) && $existing) continue; // keep an earlier choice
            $teacher = array_key_exists($sid, $teachers) ? $teachers[$sid] : ($s['teacher_id'] !== null ? (int) $s['teacher_id'] : null);
            Db::exec('INSERT INTO student_subject_teachers (batch_id, subject_id, student_id, teacher_id, assigned_by) VALUES (?, ?, ?, ?, ?)
                      ON DUPLICATE KEY UPDATE teacher_id = VALUES(teacher_id), assigned_by = VALUES(assigned_by), assigned_at = NOW()',
                [$batchId, $sid, $studentId, $teacher, $by]);
        }
    }

    /** GET /admin/teachers — active teachers (and the admin) to choose as subject teachers. */
    public static function teachers(Request $r): array { return self::teacherOptions(); }

    // ------------------------------------------------------------------ helpers
    /** @return list<array{id:int,name:string,is_admin:bool}> */
    public static function teacherOptions(): array
    {
        return array_map(static fn ($t) => ['id' => (int) $t['id'], 'name' => $t['name'], 'is_admin' => $t['role'] === 'admin' || (int) $t['extended_access'] === 1],
            Db::all("SELECT id, name, role, extended_access FROM users WHERE role IN ('teacher', 'admin') AND is_active = 1
                     AND approval_status = 'approved' ORDER BY role = 'admin' DESC, name"));
    }

    /**
     * Subjects of the given classes with their default teacher, and — with $studentId — that student's teacher.
     * @return array<int, list<array>>
     */
    public static function subjectsFor(array $batchIds, ?int $studentId = null): array
    {
        if (!$batchIds) return [];
        $in = implode(',', array_map('intval', $batchIds));
        $sel = $studentId !== null
            ? ', st.teacher_id AS my_teacher_id, mt.name AS my_teacher_name, (st.subject_id IS NOT NULL) AS has_choice' : '';
        $join = $studentId !== null
            ? ' LEFT JOIN student_subject_teachers st ON st.subject_id = s.id AND st.student_id = ' . (int) $studentId . ' LEFT JOIN users mt ON mt.id = st.teacher_id' : '';
        $out = [];
        foreach (Db::all("SELECT s.id, s.batch_id, s.name, s.color_hex, s.teacher_id, t.name AS teacher_name $sel
                          FROM subjects s LEFT JOIN users t ON t.id = s.teacher_id $join
                          WHERE s.batch_id IN ($in) ORDER BY s.seq, s.name") as $s) {
            $row = ['id' => (int) $s['id'], 'name' => $s['name'], 'color_hex' => $s['color_hex'],
                'teacher_id' => $s['teacher_id'] !== null ? (int) $s['teacher_id'] : null, 'teacher_name' => $s['teacher_name']];
            if ($studentId !== null) {
                $own = (bool) $s['has_choice'];
                $row['my_teacher_id'] = $own ? ($s['my_teacher_id'] !== null ? (int) $s['my_teacher_id'] : null) : $row['teacher_id'];
                $row['my_teacher_name'] = $own ? $s['my_teacher_name'] : $row['teacher_name'];
            }
            $out[(int) $s['batch_id']][] = $row;
        }
        return $out;
    }

    private static function find(int $id, array $user): array
    {
        $b = Db::one(self::SELECT . ' WHERE b.id = ? AND b.is_course = 0', [$user['id'], $id]) ?? throw HttpError::notFound('Class');
        $mine = $user['role'] === 'teacher' ? Auth::teaches($user, $id) : in_array($id, Auth::batchIds($user), true);
        if ((int) $b['is_archived'] && !$mine) throw HttpError::notFound('Class');
        return $b;
    }

    private static function map(array $b, array $user, array $subjects): array
    {
        $student = $user['role'] === 'student';
        $teaches = Auth::teaches($user, (int) $b['id']);
        [$eid, $status] = $b['my_latest'] ? array_pad(explode('|', $b['my_latest'], 2), 2, '') : [null, 'none'];
        $member = $student && in_array((int) $b['id'], Auth::batchIds($user), true);
        if ($student) {
            if ($member) $status = 'active';                       // e.g. added directly by the admin
            elseif ($status === 'active') $status = 'cancelled';   // removed from the class later
        }
        // A student sees their own subject teachers once they are in the class.
        if ($member) {
            $mine = self::subjectsFor([(int) $b['id']], (int) $user['id'])[(int) $b['id']] ?? [];
            $subjects = array_map(static fn ($s) => ['teacher_id' => $s['my_teacher_id'], 'teacher_name' => $s['my_teacher_name']] + $s, $mine);
            foreach ($subjects as &$s) unset($s['my_teacher_id'], $s['my_teacher_name']);
            unset($s);
        }
        // v1.5: a teacher sees which subjects they teach and their requests to teach one.
        if (!$student && Auth::isScopedTeacher($user) && $subjects) {
            $req = [];
            foreach (Db::all("SELECT subject_id, status FROM teacher_requests WHERE kind = 'teach_subject' AND teacher_id = ? AND batch_id = ?
                              ORDER BY id", [$user['id'], $b['id']]) as $q) $req[(int) $q['subject_id']] = $q['status'];
            foreach ($subjects as &$s) {
                $s['i_teach'] = $s['teacher_id'] === (int) $user['id'];
                $s['my_teach_request'] = $req[$s['id']] ?? null;
            }
            unset($s);
        }
        return [
            'id' => (int) $b['id'], 'name' => $b['name'], 'grade' => $b['grade'], 'time_slot' => $b['time_slot'], 'days' => $b['days'],
            'location_note' => $teaches || $member ? $b['location_note'] : null,
            'monthly_fee' => $b['monthly_fee'] !== null ? (float) $b['monthly_fee'] : null,
            'is_archived' => (bool) $b['is_archived'],
            'subjects' => $subjects,
            'student_count' => $teaches ? (int) $b['student_count'] : null,
            'pending_count' => !empty($user['is_admin']) ? (int) $b['pending_count'] : null,
            'my_status' => $student ? $status : null,
            'has_access' => $student ? $member : $teaches,
            'i_teach' => $teaches && !$student,
        ];
    }
}
