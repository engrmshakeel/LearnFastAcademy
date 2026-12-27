<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Audit, Auth, Db, HttpError, Lookups, Notify, Payments, Perms, PlayBilling, RateLimiter, Request, Settings, V};

/**
 * v1.4 paid courses.
 *
 * A course is a batch with is_course = 1, so teachers upload videos, books, notes and tests to it with the normal
 * tools. Students see published courses in a catalog, ask to enrol with their payment details (JazzCash / Easypaisa /
 * bank transfer reference) and the admin or a co-admin approves. Approval adds the student to the batch with
 * batch_students.access_until; Auth::batchIds() ignores memberships past that time, so every existing access check
 * (videos, PDFs, tests, notices, live classes) locks the content again when access ends.
 */
final class CourseController
{
    private const COURSE_RULES = [
        'name' => 'required|min:2|max:120', 'grade' => 'max:40', 'description' => 'max:5000', 'price' => 'num',
        'access_days' => 'int', 'is_published' => 'bool', 'is_archived' => 'bool',
        'course_type_id' => 'int', 'category_id' => 'int', 'duration_text' => 'max:60', // v1.6
        'play_product_id' => 'max:100', // v2.5 Google Play product (Play edition)
    ];

    // ------------------------------------------------------------------ catalog
    /** GET /courses — students: published courses; teachers and admins: every course. */
    public static function index(Request $r): array
    {
        self::assertEnabled($r);
        self::expireDue();
        $staff = !empty($r->user['is_admin']);
        $where = $staff ? 'b.is_course = 1' : 'b.is_course = 1 AND b.is_published = 1 AND b.is_archived = 0';
        $rows = Db::all(self::SELECT . " WHERE $where ORDER BY b.is_archived, b.is_published DESC, b.name", [$r->user['id']]);
        $out = array_map(static fn ($c) => self::map($c, $r->user), $rows);
        if (!$staff) {
            // v1.5: a teacher sees every published course (and the ones they teach); a student or teacher keeps seeing
            // a course they paid for even if it was unpublished later.
            $seen = array_column($out, 'id');
            if (Auth::isScopedTeacher($r->user) && ($teach = Auth::teachIds($r->user))) {
                foreach (Db::all(self::SELECT . ' WHERE b.is_course = 1 AND b.id IN (' . implode(',', $teach) . ')', [$r->user['id']]) as $c) {
                    if (!in_array((int) $c['id'], $seen, true)) { $out[] = self::map($c, $r->user); $seen[] = (int) $c['id']; }
                }
            }
            $mine = array_filter(array_map(static fn ($c) => self::map($c, $r->user), Db::all(
                self::SELECT . " WHERE b.is_course = 1 AND (b.is_published = 0 OR b.is_archived = 1)
                  AND EXISTS (SELECT 1 FROM course_enrollments e WHERE e.batch_id = b.id AND e.student_id = ? AND e.status = 'active')",
                [$r->user['id'], $r->user['id']],
            )), static fn ($c) => !in_array($c['id'], $seen, true));
            $out = array_merge($out, array_values($mine));
            // v2.6: Freelancing Courses only for students who want them (Profile switch / sign-up tick). Accounts that were
            // never asked keep seeing them; academic courses and courses the student already has stay visible.
            if ($r->user['role'] === 'student' && !self::wantsFreelancing((int) $r->user['id'])) {
                $out = array_values(array_filter($out, static fn ($c) => !$c['is_professional'] || $c['has_access']
                    || in_array($c['my_status'], ['active', 'pending', 'expired'], true)));
            }
        }
        return $out;
    }

    /** v2.6 false only when the student said "no" to Freelancing Courses (profile freelance_interest = 0). */
    public static function wantsFreelancing(int $userId): bool
    {
        try {
            $v = Db::value('SELECT freelance_interest FROM user_profiles WHERE user_id = ?', [$userId]);
        } catch (\PDOException) {
            return true; // not migrated yet
        }
        return $v === null || $v === false || (int) $v === 1;
    }

    /** GET /courses/{id} — course page: details, lesson outline (titles only), payment details, my enrolment. */
    public static function show(Request $r): array
    {
        self::assertEnabled($r);
        self::expireDue();
        $c = self::course($r->int('id'), $r->user);
        $out = self::map($c, $r->user);
        $id = (int) $c['id'];
        $subjects = Db::all('SELECT id, name FROM subjects WHERE batch_id = ? ORDER BY seq, name', [$id]);
        $out['outline'] = array_map(static function ($s) {
            $chapters = Db::all('SELECT id, title FROM chapters WHERE subject_id = ? ORDER BY seq, id', [$s['id']]);
            return ['id' => (int) $s['id'], 'name' => $s['name'], 'chapters' => array_map(static fn ($ch) => [
                'id' => (int) $ch['id'], 'title' => $ch['title'],
                'videos' => array_column(Db::all('SELECT title FROM videos WHERE chapter_id = ? AND is_archived = 0 ORDER BY seq, id', [$ch['id']]), 'title'),
                'materials' => array_column(Db::all('SELECT title FROM materials WHERE chapter_id = ? AND is_archived = 0 ORDER BY seq, id', [$ch['id']]), 'title'),
            ], $chapters)];
        }, $subjects);
        $out['payment_instructions'] = Settings::text('course_payment_instructions') ?: null;
        $out['payment_accounts'] = Settings::paymentAccounts(); // v1.6 JazzCash + Bank Al Habib with copy buttons
        $out['my_request'] = empty($r->user['is_admin']) ? self::mapEnrollment(Db::one(
            "SELECT e.*, NULL AS student_name, NULL AS course_name FROM course_enrollments e
             WHERE e.batch_id = ? AND e.student_id = ? ORDER BY e.id DESC LIMIT 1", [$id, $r->user['id']])) : null;
        return $out;
    }

    // ------------------------------------------------------------------ admin: manage courses
    /** POST /courses (admin) */
    public static function create(Request $r): array
    {
        $d = self::validCourse(V::check($r->body(), self::COURSE_RULES));
        $id = Db::insert('batches', $d + ['is_course' => 1, 'created_by' => $r->user['id']]);
        Audit::log($r->user, 'course.create', 'course', $id, ['name' => $d['name']]);
        if (!empty($d['is_published']) && empty($d['is_archived'])) self::announce($id, $d['name']);
        $r->params['id'] = (string) $id;
        return self::show($r);
    }

    /** PATCH /courses/{id} (admin) */
    public static function update(Request $r): array
    {
        $id = $r->int('id');
        $before = self::course($id, $r->user);
        $rules = self::COURSE_RULES;
        $rules['name'] = 'min:2|max:120';
        $d = self::validCourse(V::check($r->body(), $rules));
        if ($d) Db::update('batches', $id, $d);
        if (!empty($d['is_published']) && empty($before['is_published'])) self::announce($id, $d['name'] ?? $before['name']); // v1.9
        if ($d) Audit::log($r->user, 'course.update', 'course', $id, $d);
        return self::show($r);
    }

    /** v1.9: a newly published course is announced to every student. */
    private static function announce(int $id, string $name): void
    {
        Notify::everyone('course_new', '🎓 New course: ' . $name, 'Open Freelancing Courses to see the details and enrol.', '/app/courses/' . $id, ['student']);
    }

    /** DELETE /courses/{id} (admin) — only while nobody has enrolled; otherwise archive it. */
    public static function delete(Request $r): ?array
    {
        $id = $r->int('id');
        self::course($id, $r->user);
        if (Db::value('SELECT COUNT(*) FROM course_enrollments WHERE batch_id = ?', [$id])) {
            throw new HttpError(409, 'has_enrollments', 'Students have enrolled in this course. Archive it instead, so their records stay.');
        }
        Db::exec('DELETE FROM batches WHERE id = ? AND is_course = 1', [$id]);
        Audit::log($r->user, 'course.delete', 'course', $id);
        return null;
    }

    // ------------------------------------------------------------------ student: enrol
    /**
     * POST /courses/{id}/enroll {method, proof_file_id, ocr_text?, txn_ref?, amount?, note?} — students and (v1.5) teachers.
     * A payment screenshot is required for a paid course; a teacher may send {free_request: true} to ask for free access.
     */
    public static function enroll(Request $r): array
    {
        self::assertEnabled($r);
        if (!empty($r->user['is_admin'])) throw new HttpError(409, 'already_enrolled', 'Admins already have access to every course.');
        $teacher = $r->user['role'] === 'teacher';
        $c = self::course($r->int('id'), $r->user);
        if (!(int) $c['is_published'] || (int) $c['is_archived']) throw HttpError::forbidden('This course is not open for enrolment.');
        $id = (int) $c['id'];
        if ($teacher && in_array($id, Auth::teachIds($r->user), true)) throw new HttpError(409, 'already_enrolled', 'You teach this course.');
        RateLimiter::hit('enrol:' . $r->user['id'], 10, 3600);
        $sid = (int) $r->user['id'];
        $until = Db::one($teacher
            ? 'SELECT access_until FROM teacher_access WHERE batch_id = ? AND teacher_id = ? AND (access_until IS NULL OR access_until > NOW())'
            : 'SELECT access_until FROM batch_students WHERE batch_id = ? AND student_id = ? AND (access_until IS NULL OR access_until > NOW())', [$id, $sid]);
        if ($until && ($until['access_until'] === null || strtotime($until['access_until']) > time() + 7 * 86400)) {
            throw new HttpError(409, 'already_enrolled', 'You are already enrolled in this course.');
        }
        $price = (float) ($c['price'] ?? 0);
        if ($price > 0 && Auth::isPendingTeacher($r->user)) { // v2.6: free courses only until the academy approves the teacher
            throw new HttpError(403, 'approval_pending', 'Paid courses open once the academy approves your account.');
        }
        if ($price <= 0) { // free course: unlock straight away
            $eid = Db::insert('course_enrollments', ['batch_id' => $id, 'student_id' => $sid, 'amount' => 0, 'method' => 'free']);
            self::activate($eid, null, null);
            return self::show($r);
        }
        $d = Payments::fromRequest($r->body(), $r->user, $price, $teacher);
        $pending = Db::value("SELECT id FROM course_enrollments WHERE batch_id = ? AND student_id = ? AND status = 'pending'", [$id, $sid]);
        if ($pending) {
            Db::update('course_enrollments', (int) $pending, $d + ['requested_at' => date('Y-m-d H:i:s')]);
        } else {
            Db::insert('course_enrollments', $d + ['batch_id' => $id, 'student_id' => $sid]);
        }
        Notify::admins('enrollment_request', 'New enrolment request: ' . $c['name'],
            $r->user['name'] . ($teacher ? ' (teacher)' : '') . ' sent a payment for review.', '/app/admin');
        return self::show($r);
    }

    /**
     * v2.5 POST /play/purchases {product_id, purchase_token} — the Play edition of the app reports a Google Play purchase.
     * The server asks Google whether it is real and paid, unlocks the course (same as an approved enrolment), then consumes it
     * so the course can be bought again after time-limited access ends. Each purchase token is accepted once, and a purchase
     * tagged with another account is refused. The app's own word is never trusted.
     */
    public static function playPurchase(Request $r): array
    {
        $d = V::check($r->body(), ['product_id' => 'required|max:100', 'purchase_token' => 'required|max:2000']);
        RateLimiter::hit('play:' . $r->user['id'], 30, 3600);
        $pid = strtolower(trim((string) $d['product_id']));
        $token = (string) $d['purchase_token'];
        $hash = hash('sha256', $token);
        $seen = Db::one('SELECT * FROM play_purchases WHERE token_hash = ?', [$hash]);
        if ($seen && $seen['status'] === 'granted') {
            if ((int) $seen['user_id'] !== (int) $r->user['id']) throw new HttpError(409, 'play_used', 'This purchase belongs to another account.');
            try { PlayBilling::consume($pid, $token); } catch (\Throwable) { /* already consumed */ }
            $r->params['id'] = (string) $seen['batch_id'];
            return ['granted' => true, 'course' => self::show($r)];
        }
        if (!empty($r->user['is_admin'])) throw new HttpError(409, 'already_enrolled', 'Admins already have access to every course.');
        $c = Db::one('SELECT id, name, price FROM batches WHERE is_course = 1 AND play_product_id = ?', [$pid]) ?? throw HttpError::notFound('Course');
        $g = PlayBilling::product($pid, $token);
        $tag = $g['obfuscatedExternalAccountId'] ?? null;
        if ($tag !== null && $tag !== PlayBilling::accountTag((int) $r->user['id'])) throw new HttpError(409, 'play_used', 'This purchase belongs to another account.');
        $state = (int) ($g['purchaseState'] ?? -1);
        if ($state === 2) { // e.g. paid with cash at a shop — the app reports it again when Google completes it
            Db::exec('INSERT INTO play_purchases (token_hash, user_id, batch_id, product_id, order_id, status) VALUES (?, ?, ?, ?, ?, ?)
                      ON DUPLICATE KEY UPDATE status = VALUES(status)', [$hash, $r->user['id'], $c['id'], $pid, $g['orderId'] ?? null, 'pending']);
            return ['granted' => false, 'pending' => true, 'message' => 'Your payment is waiting to be completed. The course opens as soon as Google Play confirms it.'];
        }
        if ($state !== 0) throw new HttpError(422, 'play_not_paid', 'Google Play says this purchase was cancelled or refunded.');
        if ((int) ($g['consumptionState'] ?? 0) === 1) throw new HttpError(409, 'play_used', 'This purchase was already used.');
        $eid = Db::tx(static function () use ($c, $r, $g, $hash, $pid) {
            $eid = Db::insert('course_enrollments', ['batch_id' => $c['id'], 'student_id' => $r->user['id'], 'amount' => $c['price'],
                'method' => 'google_play', 'txn_ref' => mb_substr((string) ($g['orderId'] ?? 'play'), 0, 80), 'note' => 'Paid with Google Play']);
            self::activate($eid, null, null, 'Paid with Google Play');
            Db::exec('INSERT INTO play_purchases (token_hash, user_id, batch_id, product_id, order_id, enrollment_id, status) VALUES (?, ?, ?, ?, ?, ?, ?)
                      ON DUPLICATE KEY UPDATE status = VALUES(status), enrollment_id = VALUES(enrollment_id)',
                [$hash, $r->user['id'], $c['id'], $pid, $g['orderId'] ?? null, $eid, 'granted']);
            return $eid;
        });
        try { PlayBilling::consume($pid, $token); } catch (\Throwable) { /* access is granted; the app reports it again later and we consume then */ }
        Audit::log($r->user, 'course.play_purchase', 'course', (int) $c['id'], ['order_id' => $g['orderId'] ?? null, 'enrollment_id' => $eid]);
        Notify::admins('course_play_purchase', '🛒 Course bought on Google Play', $r->user['name'] . ' bought ' . $c['name'] . '.', '/app/courses/' . $c['id']);
        $r->params['id'] = (string) $c['id'];
        return ['granted' => true, 'course' => self::show($r)];
    }

    /** DELETE /courses/{id}/enroll — student withdraws a request that is still waiting. */
    public static function cancelRequest(Request $r): array
    {
        Db::exec("UPDATE course_enrollments SET status = 'cancelled', decided_at = NOW() WHERE batch_id = ? AND student_id = ? AND status = 'pending'",
            [$r->int('id'), $r->user['id']]);
        return self::show($r);
    }

    // ------------------------------------------------------------------ admin: enrolments
    /** GET /admin/enrollments?status=&course_id=&q= */
    public static function enrollments(Request $r): array
    {
        self::expireDue();
        $where = ['1 = 1'];
        $args = [];
        $status = (string) ($r->query['status'] ?? '');
        if ($status !== '') {
            if (!in_array($status, ['pending', 'active', 'rejected', 'expired', 'cancelled'], true)) throw HttpError::validation(['status' => 'Invalid value.']);
            $where[] = 'e.status = ?'; $args[] = $status;
        }
        if (($cid = $r->queryInt('course_id')) !== null) { $where[] = 'e.batch_id = ?'; $args[] = $cid; }
        $who = (string) ($r->query['requester'] ?? '');
        if ($who === 'teacher') $where[] = "u.role <> 'student'";
        if ($who === 'student') $where[] = "u.role = 'student'";
        $kind = (string) ($r->query['kind'] ?? '');
        if ($kind === 'class') $where[] = 'b.is_course = 0';
        if ($kind === 'course') $where[] = 'b.is_course = 1';
        $q = trim((string) ($r->query['q'] ?? ''));
        if ($q !== '') {
            $where[] = '(u.name LIKE ? OR u.phone LIKE ? OR u.roll_no LIKE ? OR e.txn_ref LIKE ?)';
            array_push($args, "%$q%", "%$q%", "%$q%", "%$q%");
        }
        $rows = Db::all(
            'SELECT e.*, u.name AS student_name, u.roll_no, u.phone AS student_phone, u.whatsapp AS student_whatsapp, u.role AS requester_role,
                    b.name AS course_name, b.is_course
             FROM course_enrollments e JOIN users u ON u.id = e.student_id JOIN batches b ON b.id = e.batch_id
             WHERE ' . implode(' AND ', $where) . " ORDER BY (e.status = 'pending') DESC, e.id DESC LIMIT 300", $args);
        return array_map([self::class, 'mapEnrollment'], $rows);
    }

    /**
     * POST /admin/enrollments/{id}/approve {days?, admin_note?, teachers?} — days overrides the course's access length.
     * For a class, teachers = [{subject_id, teacher_id}] sets who teaches each subject to this student
     * (subjects left out keep the subject's default teacher).
     */
    public static function approve(Request $r): array
    {
        $e = self::enrollment($r->int('id'));
        self::assertDecide($r, $e);
        if (!in_array($e['status'], ['pending', 'rejected', 'expired', 'cancelled'], true)) {
            throw new HttpError(409, 'already_active', 'This enrolment is already active.');
        }
        $d = V::check($r->body(), ['days' => 'int', 'admin_note' => 'max:500', 'teachers' => 'array']);
        if (isset($d['days']) && ($d['days'] < 1 || $d['days'] > 3650)) throw HttpError::validation(['days' => 'Enter 1 to 3650 days.']);
        $teachers = ClassController::validTeachers((int) $e['batch_id'], $d['teachers'] ?? []);
        Db::tx(static function () use ($e, $d, $r, $teachers) {
            self::activate((int) $e['id'], $d['days'] ?? null, (int) $r->user['id'], $d['admin_note'] ?? null);
            ClassController::assignTeachers((int) $e['batch_id'], (int) $e['student_id'], $teachers, (int) $r->user['id']);
        });
        Audit::log($r->user, 'enrollment.approve', 'enrollment', (int) $e['id'], ['batch_id' => (int) $e['batch_id'], 'student_id' => (int) $e['student_id']]);
        Notify::users((int) $e['student_id'], 'enrollment_approved', ($e['is_course'] ? 'Enrolment approved: ' : 'Class request approved: ') . $e['course_name'],
            'You can open it now.' . (!empty($d['admin_note']) ? ' Note: ' . $d['admin_note'] : ''), ($e['is_course'] ? '/app/courses/' : '/app/classes/') . $e['batch_id']);
        return self::mapEnrollment(self::enrollment((int) $e['id']));
    }

    /** POST /admin/enrollments/{id}/reject {admin_note?} */
    public static function reject(Request $r): array
    {
        $e = self::enrollment($r->int('id'));
        self::assertDecide($r, $e);
        if ($e['status'] !== 'pending') throw new HttpError(409, 'not_pending', 'Only waiting requests can be rejected. Use Remove access for active students.');
        $d = V::check($r->body(), ['admin_note' => 'max:500']);
        Db::update('course_enrollments', (int) $e['id'], ['status' => 'rejected', 'decided_at' => date('Y-m-d H:i:s'),
            'decided_by' => $r->user['id'], 'admin_note' => $d['admin_note'] ?? null]);
        Audit::log($r->user, 'enrollment.reject', 'enrollment', (int) $e['id'], ['reason' => $d['admin_note'] ?? null]);
        Notify::users((int) $e['student_id'], 'enrollment_rejected', ($e['is_course'] ? 'Enrolment not approved: ' : 'Class request not approved: ') . $e['course_name'],
            ($d['admin_note'] ?? null) ? 'Reason: ' . $d['admin_note'] . ' You can send a corrected request.' : 'Please contact the academy, or send a corrected request.',
            ($e['is_course'] ? '/app/courses/' : '/app/classes/') . $e['batch_id']);
        return self::mapEnrollment(self::enrollment((int) $e['id']));
    }

    /** POST /admin/enrollments/{id}/revoke — removes the student's access now. */
    public static function revoke(Request $r): array
    {
        $e = self::enrollment($r->int('id'));
        self::assertDecide($r, $e);
        Db::tx(static function () use ($e, $r) {
            Db::exec("UPDATE course_enrollments SET status = 'cancelled', decided_at = NOW(), decided_by = ?
                      WHERE batch_id = ? AND student_id = ? AND status IN ('active', 'pending')", [$r->user['id'], $e['batch_id'], $e['student_id']]);
            Db::exec('DELETE FROM batch_students WHERE batch_id = ? AND student_id = ?', [$e['batch_id'], $e['student_id']]);
            Db::exec('DELETE FROM teacher_access WHERE batch_id = ? AND teacher_id = ?', [$e['batch_id'], $e['student_id']]);
        });
        Audit::log($r->user, 'enrollment.revoke', 'enrollment', (int) $e['id'], ['batch_id' => (int) $e['batch_id'], 'student_id' => (int) $e['student_id']]);
        return self::mapEnrollment(self::enrollment((int) $e['id']));
    }

    /** POST /courses/{id}/students {student_id, days?} — admin enrols a student who paid in person. */
    public static function addStudent(Request $r): array
    {
        $c = self::course($r->int('id'), $r->user);
        $d = V::check($r->body(), ['student_id' => 'required|int', 'days' => 'int', 'amount' => 'num', 'note' => 'max:500']);
        if (!Db::value("SELECT 1 FROM users WHERE id = ? AND role = 'student'", [$d['student_id']])) throw HttpError::notFound('Student');
        if (isset($d['days']) && ($d['days'] < 1 || $d['days'] > 3650)) throw HttpError::validation(['days' => 'Enter 1 to 3650 days.']);
        Db::exec("UPDATE course_enrollments SET status = 'cancelled', decided_at = NOW() WHERE batch_id = ? AND student_id = ? AND status = 'pending'",
            [$c['id'], $d['student_id']]);
        $eid = Db::insert('course_enrollments', ['batch_id' => $c['id'], 'student_id' => $d['student_id'],
            'amount' => $d['amount'] ?? $c['price'], 'method' => 'admin', 'note' => $d['note'] ?? null]);
        self::activate($eid, $d['days'] ?? null, (int) $r->user['id']);
        Audit::log($r->user, 'course.add_student', 'course', (int) $c['id'], ['student_id' => $d['student_id']]);
        Notify::users($d['student_id'], 'course_enrolled', 'You are enrolled: ' . $c['name'], 'The academy added you to this course.', '/app/courses/' . $c['id']);
        return self::mapEnrollment(self::enrollment($eid));
    }

    // ------------------------------------------------------------------ helpers
    /** Marks finished enrolments as expired and drops memberships whose access has ended (also run by cron). */
    public static function expireDue(): void
    {
        try {
            Db::exec("UPDATE course_enrollments SET status = 'expired' WHERE status = 'active' AND expires_at IS NOT NULL AND expires_at <= NOW()");
            Db::exec('DELETE FROM batch_students WHERE access_until IS NOT NULL AND access_until <= NOW()');
            Db::exec('DELETE FROM teacher_access WHERE access_until IS NOT NULL AND access_until <= NOW()');
        } catch (\PDOException) {
            // Not migrated yet.
        }
    }

    /** Unlocks the course: renewals add the time on top of access that has not ended yet. */
    public static function activate(int $enrollmentId, ?int $days, ?int $by, ?string $note = null): void
    {
        Db::tx(static function () use ($enrollmentId, $days, $by, $note) {
            $e = self::enrollment($enrollmentId);
            $days ??= ($d = Db::value('SELECT access_days FROM batches WHERE id = ?', [$e['batch_id']])) ? (int) $d : null;
            // v1.5: a teacher gets view-only access (teacher_access), a student becomes a member of the course.
            $teacher = ($e['requester_role'] ?? 'student') !== 'student';
            $current = Db::one($teacher
                ? 'SELECT access_until FROM teacher_access WHERE batch_id = ? AND teacher_id = ?'
                : 'SELECT access_until FROM batch_students WHERE batch_id = ? AND student_id = ?', [$e['batch_id'], $e['student_id']]);
            $start = time();
            if ($current && $current['access_until'] !== null && strtotime($current['access_until']) > $start) $start = strtotime($current['access_until']);
            $until = $days ? date('Y-m-d H:i:s', $start + $days * 86400) : null;
            if ($current && $current['access_until'] === null) $until = null; // already a permanent member: keep it so
            Db::exec("UPDATE course_enrollments SET status = 'expired' WHERE batch_id = ? AND student_id = ? AND status = 'active' AND id <> ?",
                [$e['batch_id'], $e['student_id'], $enrollmentId]);
            Db::update('course_enrollments', $enrollmentId, ['status' => 'active', 'decided_at' => date('Y-m-d H:i:s'), 'decided_by' => $by,
                'starts_at' => date('Y-m-d H:i:s'), 'expires_at' => $until] + ($note !== null ? ['admin_note' => $note] : []));
            if ($teacher) {
                Db::exec('INSERT INTO teacher_access (batch_id, teacher_id, access_until) VALUES (?, ?, ?)
                          ON DUPLICATE KEY UPDATE access_until = VALUES(access_until)', [$e['batch_id'], $e['student_id'], $until]);
            } else {
                Db::exec('INSERT INTO batch_students (batch_id, student_id, joined_at, access_until) VALUES (?, ?, CURDATE(), ?)
                          ON DUPLICATE KEY UPDATE access_until = VALUES(access_until)', [$e['batch_id'], $e['student_id'], $until]);
            }
        });
    }

    /** v1.6: class requests need "assign.students", paid-course requests "enrollments.approve". */
    private static function assertDecide(Request $r, array $e): void
    {
        Perms::require($r->user, (int) $e['is_course'] ? 'enrollments.approve' : 'assign.students');
    }

    private static function assertEnabled(Request $r): void
    {
        if ($r->user['role'] === 'student' && !Settings::on('courses_enabled')) {
            throw new HttpError(403, 'feature_off', 'Courses are not available right now.');
        }
    }

    private static function validCourse(array $d): array
    {
        if (isset($d['price']) && ($d['price'] < 0 || $d['price'] > 10000000)) throw HttpError::validation(['price' => 'Enter a price of 0 or more (0 = free).']);
        if (array_key_exists('access_days', $d) && $d['access_days'] !== null && ($d['access_days'] < 1 || $d['access_days'] > 3650)) {
            throw HttpError::validation(['access_days' => 'Enter 1 to 3650 days, or leave empty for lifetime access.']);
        }
        if (($d['is_archived'] ?? 0) === 1) $d['is_published'] = 0;
        if (array_key_exists('play_product_id', $d)) { // v2.5: same rules as Play Console product IDs; empty = not sold in the Play app
            $p = strtolower(trim((string) $d['play_product_id']));
            if ($p !== '' && !preg_match('/^[a-z0-9][a-z0-9._]{0,98}$/', $p)) {
                throw HttpError::validation(['play_product_id' => 'Use the product ID from Play Console: lowercase letters, numbers, dots and underscores (e.g. course_web_design).']);
            }
            $d['play_product_id'] = $p !== '' ? $p : null;
        }
        // v1.6: course type and freelancing / professional category come from the admin's lists
        Lookups::assertKind($d['course_type_id'] ?? null, 'course_type', 'course_type_id');
        Lookups::assertKind($d['category_id'] ?? null, 'freelance_category', 'category_id');
        return $d;
    }

    private const SELECT = "SELECT b.*, u.name AS teacher_name, lt.name AS course_type_name, lc.name AS category_name,
          (SELECT COUNT(*) FROM videos v WHERE v.batch_id = b.id AND v.is_archived = 0) AS video_count,
          (SELECT COUNT(*) FROM materials m WHERE m.batch_id = b.id AND m.is_archived = 0) AS material_count,
          (SELECT COUNT(*) FROM tests t WHERE t.batch_id = b.id AND t.is_published = 1) AS test_count,
          (SELECT COUNT(*) FROM chapters c JOIN subjects s ON s.id = c.subject_id WHERE s.batch_id = b.id) AS chapter_count,
          (SELECT COUNT(*) FROM batch_students bs WHERE bs.batch_id = b.id AND (bs.access_until IS NULL OR bs.access_until > NOW())) AS student_count,
          (SELECT COUNT(*) FROM course_enrollments pe WHERE pe.batch_id = b.id AND pe.status = 'pending') AS pending_count,
          (SELECT CONCAT(e.id, '|', e.status, '|', COALESCE(e.expires_at, '')) FROM course_enrollments e
            WHERE e.batch_id = b.id AND e.student_id = ? ORDER BY e.id DESC LIMIT 1) AS my_latest
        FROM batches b JOIN users u ON u.id = b.created_by
        LEFT JOIN lookups lt ON lt.id = b.course_type_id LEFT JOIN lookups lc ON lc.id = b.category_id";

    private static function course(int $id, array $user): array
    {
        $c = Db::one(self::SELECT . ' WHERE b.id = ? AND b.is_course = 1', [$user['id'], $id]) ?? throw HttpError::notFound('Course');
        if (empty($user['is_admin']) && (!(int) $c['is_published'] || (int) $c['is_archived'])
            && !in_array($id, Auth::batchIds($user), true)
            && !Db::value("SELECT 1 FROM course_enrollments WHERE batch_id = ? AND student_id = ? AND status = 'active'", [$id, $user['id']])) {
            throw HttpError::notFound('Course');
        }
        return $c;
    }

    public static function enrollment(int $id): array
    {
        return Db::one('SELECT e.*, u.name AS student_name, u.roll_no, u.phone AS student_phone, u.whatsapp AS student_whatsapp, u.role AS requester_role,
                        b.name AS course_name, b.is_course
                        FROM course_enrollments e JOIN users u ON u.id = e.student_id JOIN batches b ON b.id = e.batch_id WHERE e.id = ?', [$id])
            ?? throw HttpError::notFound('Enrolment');
    }

    private static function map(array $c, array $user): array
    {
        $admin = !empty($user['is_admin']);
        $teaches = Auth::teaches($user, (int) $c['id']);
        [$eid, $status, $expires] = $c['my_latest'] ? array_pad(explode('|', $c['my_latest'], 3), 3, '') : [null, 'none', ''];
        $hasAccess = $admin || in_array((int) $c['id'], Auth::batchIds($user), true);
        if (!$admin && $status === 'active' && !$hasAccess) $status = 'expired';
        if ($teaches && !$admin) $status = 'active';
        return [
            'id' => (int) $c['id'], 'name' => $c['name'], 'grade' => $c['grade'], 'description' => $c['description'],
            'price' => $c['price'] !== null ? (float) $c['price'] : 0.0,
            'access_days' => $c['access_days'] !== null ? (int) $c['access_days'] : null,
            'is_published' => (bool) $c['is_published'], 'is_archived' => (bool) $c['is_archived'],
            'teacher_name' => $c['teacher_name'],
            'video_count' => (int) $c['video_count'], 'material_count' => (int) $c['material_count'],
            'test_count' => (int) $c['test_count'], 'chapter_count' => (int) $c['chapter_count'],
            'student_count' => $teaches ? (int) $c['student_count'] : null,
            'pending_count' => $admin ? (int) $c['pending_count'] : null,
            'my_status' => $admin ? null : $status,
            'my_expires_at' => !$admin && !$teaches && $status === 'active' && $expires !== '' ? $expires : null,
            'has_access' => $hasAccess,
            'can_edit' => $teaches, // v1.5: viewing a course does not let a teacher change it
            // v1.6
            'course_type_id' => isset($c['course_type_id']) ? (int) $c['course_type_id'] : null, 'course_type_name' => $c['course_type_name'] ?? null,
            'category_id' => isset($c['category_id']) ? (int) $c['category_id'] : null, 'category_name' => $c['category_name'] ?? null,
            'duration_text' => $c['duration_text'] ?? null,
            'is_professional' => isset($c['category_id']),
            'play_product_id' => $c['play_product_id'] ?? null, // v2.5
            'play_account_tag' => !empty($c['play_product_id']) && !$admin ? PlayBilling::accountTag((int) $user['id']) : null,
        ];
    }

    public static function mapEnrollment(?array $e): ?array
    {
        if (!$e) return null;
        return [
            'id' => (int) $e['id'], 'course_id' => (int) $e['batch_id'], 'course_name' => $e['course_name'] ?? null,
            'kind' => isset($e['is_course']) && !(int) $e['is_course'] ? 'class' : 'course',
            'student_id' => (int) $e['student_id'], 'student_name' => $e['student_name'] ?? null, 'roll_no' => $e['roll_no'] ?? null,
            'student_phone' => $e['student_phone'] ?? null, 'student_whatsapp' => $e['student_whatsapp'] ?? null,
            'status' => $e['status'], 'amount' => $e['amount'] !== null ? (float) $e['amount'] : null, 'method' => $e['method'],
            'txn_ref' => $e['txn_ref'], 'note' => $e['note'], 'admin_note' => $e['admin_note'],
            'requested_at' => $e['requested_at'], 'decided_at' => $e['decided_at'], 'expires_at' => $e['expires_at'],
            // v1.5
            'requester_role' => isset($e['requester_role']) ? ($e['requester_role'] === 'student' ? 'student' : 'teacher') : null,
            'free_request' => !empty($e['free_request']),
            'proof_file_id' => isset($e['proof_file_id']) && $e['proof_file_id'] !== null ? (int) $e['proof_file_id'] : null,
            'expected_amount' => isset($e['expected_amount']) && $e['expected_amount'] !== null ? (float) $e['expected_amount'] : null,
            'checks' => Payments::checks($e),
        ];
    }
}
