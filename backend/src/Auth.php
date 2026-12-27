<?php
declare(strict_types=1);

namespace LFA;

final class Auth
{
    public static function issueTokens(array $user, ?string $device = null): array
    {
        $ttl = (int) Config::get('access_ttl_sec', 3600);
        $access = Jwt::encode([
            'sub' => (int) $user['id'],
            'role' => $user['role'],
            'typ' => 'access',
            'iat' => time(),
            'exp' => time() + $ttl,
        ]);
        $refresh = bin2hex(random_bytes(32));
        Db::insert('refresh_tokens', [
            'user_id' => $user['id'],
            'token_hash' => hash('sha256', $refresh),
            'device' => $device ? mb_substr($device, 0, 120) : null,
            'expires_at' => date('Y-m-d H:i:s', time() + 86400 * (int) Config::get('refresh_ttl_days', 60)),
        ]);
        return [
            'access_token' => $access,
            'refresh_token' => $refresh,
            'expires_in' => $ttl,
            'user' => self::publicUser($user),
        ];
    }

    /** Resolve the bearer token, or a signed ?st= stream token for media URLs. */
    public static function authenticate(Request $req): ?array
    {
        $hdr = $req->header('authorization') ?? '';
        $claims = null;
        if (preg_match('/^Bearer\s+(\S+)$/i', $hdr, $m)) {
            $claims = Jwt::decode($m[1]);
            if ($claims && ($claims['typ'] ?? '') !== 'access') $claims = null;
        }
        if (!$claims) return null;
        $user = Db::one('SELECT * FROM users WHERE id = ? AND is_active = 1', [$claims['sub']]);
        return $user && self::mayUseApp($user) ? self::effective($user) : null;
    }

    /**
     * v2.6: approved accounts, plus teachers still waiting for approval. A waiting teacher can look around and take free
     * courses, but every teacher and admin tool stays locked until the admin approves (Router::dispatch, isPendingTeacher).
     */
    public static function mayUseApp(array $user): bool
    {
        return !empty($user['is_active']) && ($user['approval_status'] === 'approved' || self::isPendingTeacher($user));
    }

    /** v2.6: a teacher who signed up and is waiting for the admin's approval. */
    public static function isPendingTeacher(array $user): bool
    {
        return ($user['real_role'] ?? $user['role']) === 'teacher' && ($user['approval_status'] ?? '') === 'pending';
    }

    /**
     * The admin has every teacher permission ("all access") plus the admin panel:
     * for permission checks the admin acts as a teacher, while 'real_role' keeps 'admin'.
     */
    public static function effective(array $user): array
    {
        $user['is_main_admin'] = $user['role'] === 'admin';
        // v1.4: a teacher with extended access is a co-admin (admin panel), the main admin keeps full control.
        $user['is_admin'] = $user['is_main_admin'] || ($user['role'] === 'teacher' && !empty($user['extended_access']));
        $user['real_role'] = $user['role'];
        if ($user['is_main_admin']) $user['role'] = 'teacher';
        return $user;
    }

    /** Sign-in gate shared by login, refresh and every request. */
    public static function assertCanSignIn(array $user): void
    {
        if (!$user['is_active']) throw HttpError::forbidden('This account has been deactivated. Contact your academy.');
        if ($user['approval_status'] === 'pending' && !self::isPendingTeacher($user)) {
            throw new HttpError(403, 'approval_pending', 'Your account is waiting for approval by the academy. Please try again later.');
        }
        if ($user['approval_status'] === 'rejected') {
            throw new HttpError(403, 'approval_rejected', 'Your sign-up request was not approved. Please contact the academy.');
        }
        if ($user['role'] === 'student' && !Settings::on('students_access_enabled')) {
            throw new HttpError(403, 'access_paused', 'Student access is paused by the academy right now. Please try again later.');
        }
    }

    public static function require(Request $req, ?string $role = null): array
    {
        $user = $req->user ?? throw new HttpError(401, 'unauthenticated', 'Please sign in again.');
        // v1.6: "admin:perm" / "teacher:perm" — the role, then the user's permission
        if ($role !== null && str_contains($role, ':')) {
            [$role, $perm] = explode(':', $role, 2);
            self::require($req, $role);
            Perms::require($user, $perm);
            return $user;
        }
        if ($user['role'] === 'student' && !Settings::on('students_access_enabled')) {
            throw new HttpError(403, 'access_paused', 'Student access is paused by the academy right now. Please try again later.');
        }
        if ($role === 'admin') {
            if (empty($user['is_admin'])) throw HttpError::forbidden('Only the academy admin can do this.');
            return $user;
        }
        if ($role !== null && $user['role'] !== $role) {
            throw HttpError::forbidden($role === 'teacher'
                ? 'Only the teacher can do this.' : 'Only students can do this.');
        }
        return $user;
    }

    public static function publicUser(array $u): array
    {
        return [
            'id' => (int) $u['id'],
            'role' => $u['real_role'] ?? $u['role'],
            'name' => $u['name'],
            'email' => $u['email'],
            'phone' => $u['phone'],
            'roll_no' => $u['roll_no'],
            'handle' => $u['handle'],
            'show_full_name' => (bool) $u['show_full_name'],
            'avatar_file_id' => $u['avatar_file_id'] !== null ? (int) $u['avatar_file_id'] : null,
            'whatsapp' => $u['whatsapp'] ?? null,
            'guardian_phone' => $u['guardian_phone'] ?? null,                       // v2.6 filled in under Profile
            'username' => $u['username'] ?? null,                                   // v1.6
            'student_code' => self::studentCode((int) $u['id']),                   // v1.6 Student ID shown on dashboards / reports
            'approval_status' => $u['approval_status'] ?? 'approved',
            'is_admin' => ($u['real_role'] ?? $u['role']) === 'admin' || ($u['role'] === 'teacher' && !empty($u['extended_access'])),
            'is_main_admin' => ($u['real_role'] ?? $u['role']) === 'admin',
            'extended_access' => !empty($u['extended_access']),
            'must_change_password' => !empty($u['must_change_password']),            // v2.1 temporary password from the admin
            'show_credits' => !array_key_exists('show_credits', $u) || (bool) $u['show_credits'], // v2.1 per-person switch
        ];
    }

    /**
     * v2.1: a free username made from the person's name ("Ali Khan" → "ali.khan", "ali.khan2" …).
     * Names without Latin letters (e.g. Urdu) become "student" + number.
     */
    public static function uniqueUsername(string $name, string $fallback = 'student'): string
    {
        $base = strtolower(trim((string) preg_replace('/[^a-z0-9]+/i', '.', iconv('UTF-8', 'ASCII//TRANSLIT//IGNORE', $name) ?: ''), '.'));
        $base = substr(preg_replace('/\.{2,}/', '.', $base) ?? '', 0, 24);
        if (strlen($base) < 3 || !preg_match('/^[a-z][a-z0-9.]*$/', $base)) $base = $fallback . (preg_match('/^[a-z0-9.]+$/', $base) && $base !== '' ? '.' . $base : '');
        $base = rtrim(substr($base, 0, 24), '.');
        $try = $base;
        for ($n = 2; Db::value('SELECT 1 FROM users WHERE username = ?', [$try]); $n++) $try = $base . $n;
        return $try;
    }

    public const PROFILE_FIELDS = ['class_level', 'subjects', 'preferred_timing', 'parent_name', 'area', 'qualification', 'experience_years', 'bio',
        // v1.6
        'father_name', 'dob', 'gender', 'school', 'guardian_whatsapp', 'skills', 'other_skills',
        // v2.1 freelancing & professional courses a student wants to learn (comma-separated)
        'skill_interests',
        // v2.6 freelance_interest: 1 = show Freelancing Courses, 0 = hide them, NULL = never asked (older accounts: shown);
        // quran_interests: Arabic / Quran courses a student wants to learn, or a teacher can teach (comma-separated)
        'freelance_interest', 'quran_interests'];

    /** v1.6 Student ID, e.g. LFA-00042 (from the account number, so it never changes and needs no extra column). */
    public static function studentCode(int $id): string
    {
        return 'LFA-' . str_pad((string) $id, 5, '0', STR_PAD_LEFT);
    }

    /** v1.6 usernames: 3–30 lowercase letters, digits, dot or underscore, starting with a letter. Returns null when invalid. */
    public static function cleanUsername(?string $u): ?string
    {
        if ($u === null) return null;
        $u = strtolower(trim($u));
        return preg_match('/^[a-z][a-z0-9._]{2,29}$/', $u) ? $u : null;
    }

    /** Sign-up details for a user (empty object when none). */
    public static function profile(int $userId): array
    {
        try {
            $p = Db::one('SELECT * FROM user_profiles WHERE user_id = ?', [$userId]) ?? [];
        } catch (\PDOException) {
            $p = [];
        }
        $out = [];
        foreach (self::PROFILE_FIELDS as $f) $out[$f] = $p[$f] ?? null;
        if ($out['experience_years'] !== null) $out['experience_years'] = (int) $out['experience_years'];
        if ($out['freelance_interest'] !== null) $out['freelance_interest'] = (bool) $out['freelance_interest'];
        return $out;
    }

    /** v2.6 Details a student is reminded to fill in ("Complete your profile"); the sign-up form no longer asks for them. */
    public const COMPLETION_FIELDS = ['phone' => 'Mobile number', 'father_name' => "Father's name", 'dob' => 'Date of birth',
        'gender' => 'Gender', 'school' => 'School', 'area' => 'Area / city', 'guardian_phone' => "Parent's phone", 'email' => 'Email',
        'preferred_timing' => 'Preferred timing'];

    /** v2.6 {percent, missing: [{field, label}]} for a student; null for staff. A reminder only — nothing is locked. */
    public static function completion(array $user, array $profile): ?array
    {
        if (($user['real_role'] ?? $user['role']) !== 'student') return null;
        $missing = [];
        foreach (self::COMPLETION_FIELDS as $f => $label) {
            $v = array_key_exists($f, $profile) ? $profile[$f] : ($user[$f] ?? null);
            if ($v === null || trim((string) $v) === '') $missing[] = ['field' => $f, 'label' => $label];
        }
        // name, class and password are always there after sign-up, so they count as done
        $total = count(self::COMPLETION_FIELDS) + 3;
        return ['percent' => (int) round(100 * ($total - count($missing)) / $total), 'missing' => $missing];
    }

    public static function saveProfile(int $userId, array $data): void
    {
        $fields = array_intersect_key($data, array_flip(self::PROFILE_FIELDS));
        if (!$fields) return;
        $cols = implode(', ', array_keys($fields));
        $marks = implode(', ', array_fill(0, count($fields), '?'));
        $upd = implode(', ', array_map(static fn ($c) => "$c = VALUES($c)", array_keys($fields)));
        Db::exec("INSERT INTO user_profiles (user_id, $cols) VALUES (?, $marks) ON DUPLICATE KEY UPDATE $upd", [$userId, ...array_values($fields)]);
    }

    /** v1.4 rule: a teacher without admin access sees only the classes and students assigned to them. */
    public static function isScopedTeacher(array $user): bool
    {
        return $user['role'] === 'teacher' && empty($user['is_admin']);
    }

    /**
     * v1.5: set by the router for teacher-only writes (POST / PUT / PATCH / DELETE on 'teacher' routes). While it is
     * on, a teacher's paid-course access (teacher_access) does not count: they may view such a course, not change it.
     */
    public static bool $teachWrite = false;

    /** Classes a scoped teacher teaches: created them, is a subject's default teacher or a student's subject teacher. */
    public static function teachIds(array $user): array
    {
        if ($user['role'] !== 'teacher') return [];
        if (!self::isScopedTeacher($user)) return array_map('intval', array_column(Db::all('SELECT id FROM batches'), 'id'));
        $t = (int) $user['id'];
        return self::$teachMemo[$t] ??= array_map('intval', array_column(Db::all(
            "SELECT id FROM batches WHERE created_by = $t
             UNION SELECT batch_id FROM subjects WHERE teacher_id = $t
             UNION SELECT batch_id FROM student_subject_teachers WHERE teacher_id = $t",
        ), 'id'));
    }

    /** @var array<int, list<int>> per-request cache of teachIds() */
    private static array $teachMemo = [];

    public static function forgetTeachIds(): void { self::$teachMemo = []; }

    /**
     * Batches a user can see: admin / co-admin → all; teacher → classes they teach (teachIds) plus paid courses the
     * admin opened for them (v1.5, read only); student → approved memberships.
     */
    public static function batchIds(array $user): array
    {
        if ($user['role'] === 'teacher') {
            $ids = self::teachIds($user);
            if (self::isScopedTeacher($user) && !self::$teachWrite) {
                $ids = array_values(array_unique(array_merge($ids, self::learnIds((int) $user['id']))));
            }
            return $ids;
        }
        return array_map('intval', array_column(
            Db::all('SELECT batch_id FROM batch_students WHERE student_id = ? AND (access_until IS NULL OR access_until > NOW())', [$user['id']]),
            'batch_id',
        ));
    }

    /** True when the user is staff for this class: an admin, or a teacher who teaches it (not one who only views it). */
    public static function teaches(array $user, int $batchId): bool
    {
        if ($user['role'] !== 'teacher') return false;
        return !self::isScopedTeacher($user) || in_array($batchId, self::teachIds($user), true);
    }

    /** Paid courses a teacher may view (v1.5). */
    public static function learnIds(int $teacherId): array
    {
        try {
            return array_map('intval', array_column(Db::all(
                'SELECT batch_id FROM teacher_access WHERE teacher_id = ? AND (access_until IS NULL OR access_until > NOW())', [$teacherId]), 'batch_id'));
        } catch (\PDOException) {
            return []; // not migrated yet
        }
    }

    public static function assertBatchAccess(array $user, int $batchId): void
    {
        if ($user['role'] === 'teacher') {
            if (!Db::value('SELECT 1 FROM batches WHERE id = ?', [$batchId])) throw HttpError::notFound('Batch');
            if (self::isScopedTeacher($user) && !in_array($batchId, self::batchIds($user), true)) {
                throw HttpError::forbidden(self::$teachWrite && in_array($batchId, self::learnIds((int) $user['id']), true)
                    ? 'You can view this course, but only its teachers can change it.'
                    : 'This class is not assigned to you. Ask the academy admin.');
            }
            return;
        }
        if (!in_array($batchId, self::batchIds($user), true)) {
            throw HttpError::forbidden(Db::value('SELECT is_course FROM batches WHERE id = ?', [$batchId])
                ? 'Enrol in this course to open its lessons.' : 'Your request to join this class has not been approved yet.');
        }
    }

    /**
     * Admins, co-admins and the class creator manage a class (details, subjects, members).
     * v1.6: a co-admin also needs $perm (academics.manage for details and subjects, assign.students for members),
     * unless they created the class themselves.
     */
    public static function assertCanManageBatch(array $user, int $batchId, string $perm = 'academics.manage'): void
    {
        self::assertBatchAccess($user, $batchId);
        $creator = (int) Db::value('SELECT created_by FROM batches WHERE id = ?', [$batchId]) === (int) $user['id'];
        if (self::isScopedTeacher($user) && !$creator) {
            throw HttpError::forbidden('Only the academy admin can change this class.');
        }
        if (!empty($user['is_admin']) && empty($user['is_main_admin']) && !$creator) Perms::require($user, $perm);
    }

    /** v1.6: a co-admin (not the main admin, not a plain teacher). */
    public static function isCoAdmin(array $user): bool
    {
        return !empty($user['is_admin']) && empty($user['is_main_admin']);
    }

    /**
     * SQL condition limiting a student column to the students a scoped teacher teaches. A student is the teacher's
     * when the teacher created the class or teaches at least one subject to that student: the per-student
     * assignment if one exists, otherwise the subject's default teacher. Admins: no limit.
     */
    public static function studentScopeSql(array $user, string $studentCol, string $batchCol): string
    {
        if (!self::isScopedTeacher($user)) return '1 = 1';
        $t = (int) $user['id'];
        return "($batchCol IN (SELECT id FROM batches WHERE created_by = $t) OR EXISTS (
                  SELECT 1 FROM subjects sx LEFT JOIN student_subject_teachers stx ON stx.subject_id = sx.id AND stx.student_id = $studentCol
                  WHERE sx.batch_id = $batchCol AND COALESCE(stx.teacher_id, sx.teacher_id) = $t))";
    }

    /** For teacher-only edits of a row that belongs to a class (assignment, test, video, …). */
    public static function guardRow(array $user, string $table, int $id): void
    {
        if (!self::isScopedTeacher($user)) return;
        $batchId = Db::value("SELECT batch_id FROM $table WHERE id = ?", [$id]);
        if ($batchId !== null) self::assertBatchAccess($user, (int) $batchId);
    }

    /** A scoped teacher may only open students they teach in some class. */
    public static function assertStudentVisible(array $user, int $studentId): void
    {
        if (!self::isScopedTeacher($user)) return;
        $ok = Db::value('SELECT 1 FROM batch_students bs WHERE bs.student_id = ? AND ' . self::studentScopeSql($user, 'bs.student_id', 'bs.batch_id') . ' LIMIT 1', [$studentId]);
        if (!$ok) throw HttpError::forbidden('This student is not assigned to you.');
    }

    /** Short-lived HMAC token so ExoPlayer / DownloadManager can use plain URLs. */
    public static function streamToken(int $fileId, int $userId): string
    {
        $exp = time() + (int) Config::get('stream_ttl_sec', 21600);
        $sig = hash_hmac('sha256', "$fileId|$userId|$exp", Config::get('jwt_secret'));
        return "$userId.$exp." . substr($sig, 0, 40);
    }

    public static function verifyStreamToken(int $fileId, string $token): ?int
    {
        $p = explode('.', $token);
        if (count($p) !== 3 || (int) $p[1] < time()) return null;
        $sig = substr(hash_hmac('sha256', "$fileId|{$p[0]}|{$p[1]}", Config::get('jwt_secret')), 0, 40);
        return hash_equals($sig, $p[2]) ? (int) $p[0] : null;
    }
}
