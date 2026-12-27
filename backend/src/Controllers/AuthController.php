<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Auth, Config, Db, HttpError, Notify, Perms, RateLimiter, Request, Settings, V};

final class AuthController
{
    /**
     * Self-registration (v1.3). Students give class, subjects, timing and parent contact; teachers give
     * qualification, subjects, experience and availability. Students are signed in at once (v1.4) and ask to join
     * classes from their panel; teachers may wait for the admin's approval ({pending: true}).
     */
    public static function register(Request $r): array
    {
        RateLimiter::hit('register:' . $r->ip(), 10, 3600);
        $role = ($r->body()['role'] ?? 'student') === 'teacher' ? 'teacher' : 'student';
        if (!Settings::on($role . '_signup_enabled')) {
            throw HttpError::forbidden($role === 'teacher'
                ? 'Teacher sign-up is closed right now. Please contact the academy.'
                : 'Student sign-up is closed right now. Your teacher can create your account.');
        }
        $b = $r->body();
        // v2.6 short sign-up (web and app 2.6 send short_form = true): students give name, class, subjects, interests,
        // an optional mobile number and a password; the other details are filled in later under Profile.
        // Teachers give their details in two steps. Older apps keep the old (longer) rules.
        $short = !empty($b['short_form']);
        $common = [
            'name' => 'required|min:2|max:120',
            'email' => 'email|max:190',
            'phone' => ($short && $role === 'student' ? '' : 'required|') . 'phone',
            'whatsapp' => 'phone',
            'password' => 'required|min:8|max:72',
            'subjects' => 'required|max:500',
            'preferred_timing' => ($short ? '' : 'required|') . 'max:200',
            'area' => 'max:160',
            'teacher_code' => 'max:100',
            // v1.6 optional extras (older app versions simply do not send them)
            'username' => 'max:30', 'father_name' => 'max:120', 'dob' => 'max:10', 'gender' => 'in:male,female,other',
            'school' => 'max:160',
            'quran_interests' => 'max:300', // v2.6
        ];
        // v2.1: a student who picks at least one freelancing course may skip the school class and subjects
        // v2.6: so may one who picks an Arabic / Quran course
        $skillsOnly = $role === 'student' && (trim((string) ($b['skill_interests'] ?? '')) !== '' || trim((string) ($b['quran_interests'] ?? '')) !== '');
        if ($skillsOnly) $common['subjects'] = 'max:500';
        if ($role === 'teacher' && $short && trim((string) ($b['skills'] ?? '')) . trim((string) ($b['quran_interests'] ?? '')) !== '') {
            $common['subjects'] = 'max:500'; // a teacher of freelancing or Quran courses only
        }
        $extra = $role === 'student'
            ? ['class_level' => ($skillsOnly ? '' : 'required|') . 'max:60', 'guardian_phone' => ($short ? '' : 'required|') . 'phone',
               'parent_name' => 'max:120', 'guardian_whatsapp' => 'phone', 'skill_interests' => 'max:500', 'freelance_interest' => 'bool']
            : ['qualification' => 'required|max:160', 'experience_years' => 'int', 'bio' => 'max:600', 'skills' => 'max:500', 'other_skills' => 'max:300'];
        $d = V::check($r->body(), $common + $extra);
        self::checkExtras($d);
        if (isset($d['experience_years']) && ($d['experience_years'] < 0 || $d['experience_years'] > 60)) {
            throw HttpError::validation(['experience_years' => 'Enter years between 0 and 60.']);
        }
        $phone = isset($d['phone']) ? V::normalizePhone($d['phone']) : null;
        $email = isset($d['email']) ? strtolower($d['email']) : null;
        if ($phone !== null && Db::value('SELECT 1 FROM users WHERE phone = ?', [$phone])) {
            throw HttpError::validation(['phone' => 'An account with this mobile number already exists. Sign in instead.']);
        }
        if ($email && Db::value('SELECT 1 FROM users WHERE email = ?', [$email])) {
            throw HttpError::validation(['email' => 'An account with this email already exists. Sign in instead.']);
        }
        $username = $d['username'] ?? null;
        if ($username !== null && Db::value('SELECT 1 FROM users WHERE username = ?', [$username])) {
            throw HttpError::validation(['username' => 'This username is taken. Please choose another.']);
        }
        // v2.6: everyone who signs up gets a username (shown in the welcome popup and under Profile); a student without
        // a mobile number signs in with it
        if ($short && $username === null) $username = Auth::uniqueUsername($d['name'], $role);
        if ($role === 'student' && $short && !array_key_exists('freelance_interest', $d)) {
            $d['freelance_interest'] = trim((string) ($d['skill_interests'] ?? '')) !== '' ? 1 : 0;
        }

        // v1.4: students always go straight to their panel; each class or course they want needs approval instead.
        $needsApproval = $role === 'teacher' && Settings::on('teacher_approval_required');
        if ($role === 'teacher' && !$needsApproval
            && !hash_equals((string) Config::get('teacher_signup_code'), (string) ($d['teacher_code'] ?? ''))) {
            // Without admin approval, the academy code is what stops anyone from becoming a teacher.
            throw HttpError::validation(['teacher_code' => 'Enter the academy teacher code.']);
        }

        $id = Db::tx(static function () use ($d, $role, $phone, $email, $needsApproval, $username) {
            $id = Db::insert('users', [
                'role' => $role,
                'name' => $d['name'],
                'email' => $email,
                'phone' => $phone,
                'whatsapp' => isset($d['whatsapp']) ? V::normalizePhone($d['whatsapp']) : null,
                'guardian_phone' => isset($d['guardian_phone']) ? V::normalizePhone($d['guardian_phone']) : null,
                'username' => $username,
                'password_hash' => password_hash($d['password'], PASSWORD_DEFAULT),
                'approval_status' => $needsApproval ? 'pending' : 'approved',
            ]);
            Auth::saveProfile($id, $d);
            return $id;
        });
        Notify::admins($role === 'teacher' ? 'new_teacher' : 'new_student',
            ($role === 'teacher' ? 'New teacher sign-up: ' : 'New student sign-up: ') . $d['name'],
            $needsApproval ? 'Waiting for your approval.' : null, '/app/people');
        if ($needsApproval && $short) {
            // v2.6: the teacher is signed in at once and looks around; teacher tools open after approval
            $user = Db::one('SELECT * FROM users WHERE id = ?', [$id]);
            return Auth::issueTokens($user, $r->header('user-agent')) + [
                'pending' => true,
                'message' => 'Your teacher account is waiting for approval by the academy. You can look around and take free courses meanwhile.',
            ];
        }
        if ($needsApproval) {
            return [
                'pending' => true,
                'message' => 'Thank you! Your teacher account request was sent to the academy admin. You can sign in once it is approved.',
            ];
        }
        $user = Db::one('SELECT * FROM users WHERE id = ?', [$id]);
        return Auth::issueTokens($user, $r->header('user-agent'));
    }

    /** v2.6 GET /auth/username?name=Ali Khan → {username: "ali.khan"} — a free username shown while signing up (it can be changed). */
    public static function suggestUsername(Request $r): array
    {
        RateLimiter::hit('uname:' . $r->ip(), 120, 3600);
        $name = trim((string) ($r->query['name'] ?? ''));
        $want = Auth::cleanUsername(isset($r->query['want']) ? (string) $r->query['want'] : null);
        if ($want !== null) {
            return ['username' => $want, 'available' => !Db::value('SELECT 1 FROM users WHERE username = ?', [$want])];
        }
        return ['username' => Auth::uniqueUsername(mb_substr($name, 0, 120), ($r->query['role'] ?? '') === 'teacher' ? 'teacher' : 'student'), 'available' => true];
    }

    public static function login(Request $r): array
    {
        RateLimiter::hit('login:' . $r->ip(), 20, 300);
        $d = V::check($r->body(), ['identifier' => 'required|max:190', 'password' => 'required|max:72']);
        $id = $d['identifier'];
        $user = str_contains($id, '@')
            ? Db::one('SELECT * FROM users WHERE email = ?', [strtolower($id)])
            : self::findLogin($id);
        if (!$user || !$user['password_hash'] || !password_verify($d['password'], $user['password_hash'])) {
            throw new HttpError(401, 'invalid_credentials', 'Incorrect email/phone or password.');
        }
        Auth::assertCanSignIn($user);
        return Auth::issueTokens($user, $r->header('user-agent'));
    }

    /** Rotating refresh tokens: the old token is revoked on every refresh. */
    public static function refresh(Request $r): array
    {
        $d = V::check($r->body(), ['refresh_token' => 'required|max:128']);
        $row = Db::one(
            'SELECT * FROM refresh_tokens WHERE token_hash = ? AND revoked = 0 AND expires_at > NOW()',
            [hash('sha256', $d['refresh_token'])],
        ) ?? throw new HttpError(401, 'session_expired', 'Your session has expired. Please sign in again.');
        Db::exec('UPDATE refresh_tokens SET revoked = 1 WHERE id = ?', [$row['id']]);
        $user = Db::one('SELECT * FROM users WHERE id = ?', [$row['user_id']]);
        if (!$user || !Auth::mayUseApp($user)) { // v2.6: a teacher waiting for approval stays signed in
            throw new HttpError(401, 'session_expired', 'Your session has expired. Please sign in again.');
        }
        Auth::assertCanSignIn($user); // e.g. student access paused → 403 with the reason
        return Auth::issueTokens($user, $row['device']);
    }

    public static function logout(Request $r): ?array
    {
        $token = (string) $r->input('refresh_token', '');
        if ($token !== '') {
            Db::exec('UPDATE refresh_tokens SET revoked = 1 WHERE token_hash = ?', [hash('sha256', $token)]);
        }
        return null;
    }

    public static function me(Request $r): array
    {
        $u = Auth::publicUser($r->user);
        $u['batch_ids'] = Auth::batchIds($r->user);
        $u['profile'] = Auth::profile((int) $r->user['id']);
        $u['settings'] = Settings::all(); // so the app can hide closed features (e.g. discussion room)
        $u['permissions'] = Perms::of($r->user); // v1.6 so the apps can hide actions the user may not take
        $u['profile_completion'] = Auth::completion($r->user, $u['profile']); // v2.6 "Complete your profile" card (students)
        return $u;
    }

    public static function updateMe(Request $r): array
    {
        $d = V::check($r->body(), [
            'name' => 'min:2|max:120',
            'handle' => 'max:40',
            'show_full_name' => 'bool',
            'avatar_file_id' => 'int',
            'whatsapp' => 'phone',
            'class_level' => 'max:60', 'subjects' => 'max:500', 'preferred_timing' => 'max:200', 'parent_name' => 'max:120',
            'area' => 'max:160', 'qualification' => 'max:160', 'experience_years' => 'int', 'bio' => 'max:600',
            // v1.6
            'username' => 'max:30', 'father_name' => 'max:120', 'dob' => 'max:10', 'gender' => 'in:male,female,other', 'school' => 'max:160',
            'guardian_whatsapp' => 'phone', 'skills' => 'max:500', 'other_skills' => 'max:300',
            'skill_interests' => 'max:500', // v2.1
            // v2.6: details moved from the sign-up form to Profile
            'freelance_interest' => 'bool', 'quran_interests' => 'max:300', 'email' => 'email|max:190', 'phone' => 'phone',
            'guardian_phone' => 'phone',
        ]);
        self::checkExtras($d);
        if (isset($d['username']) && Db::value('SELECT 1 FROM users WHERE username = ? AND id <> ?', [$d['username'], $r->user['id']])) {
            throw HttpError::validation(['username' => 'This username is taken. Please choose another.']);
        }
        if (isset($d['whatsapp'])) $d['whatsapp'] = V::normalizePhone($d['whatsapp']);
        if (isset($d['guardian_phone'])) $d['guardian_phone'] = V::normalizePhone($d['guardian_phone']);
        if (isset($d['email'])) {
            $d['email'] = strtolower($d['email']);
            if (Db::value('SELECT 1 FROM users WHERE email = ? AND id <> ?', [$d['email'], $r->user['id']])) {
                throw HttpError::validation(['email' => 'Another account already uses this email.']);
            }
        }
        if (isset($d['phone'])) {
            // v2.6: a student who signed up without a mobile number adds one here; changing an existing number stays with the admin
            if (!empty($r->user['phone'])) unset($d['phone']);
            else {
                $d['phone'] = V::normalizePhone($d['phone']);
                if (Db::value('SELECT 1 FROM users WHERE phone = ? AND id <> ?', [$d['phone'], $r->user['id']])) {
                    throw HttpError::validation(['phone' => 'Another account already uses this mobile number.']);
                }
            }
        }
        Auth::saveProfile((int) $r->user['id'], $d);
        $d = array_diff_key($d, array_flip(Auth::PROFILE_FIELDS));
        if ($d) Db::update('users', (int) $r->user['id'], $d);
        return Auth::publicUser(Db::one('SELECT * FROM users WHERE id = ?', [$r->user['id']]));
    }

    /**
     * GET /me/teachers (v1.4) — a student's teachers. Phone, WhatsApp and email are included only while the
     * admin's "Show teachers' contact details to students" rule is on.
     */
    public static function myTeachers(Request $r): array
    {
        $visible = Settings::on('teacher_contact_visible');
        $ids = Auth::batchIds($r->user) ?: [0];
        $in = implode(',', array_map('intval', $ids));
        $sid = (int) $r->user['id'];
        // v1.4: the teacher of each subject for this student (the admin's choice, else the subject's default teacher);
        // classes without subject teachers fall back to the teacher who runs the class.
        $rows = Db::all(
            "SELECT u.id, u.name, u.role, u.phone, u.whatsapp, u.email, p.qualification, p.subjects, p.experience_years,
                    GROUP_CONCAT(DISTINCT x.label ORDER BY x.label SEPARATOR ', ') AS batch_names
             FROM (
                SELECT COALESCE(st.teacher_id, s.teacher_id) AS teacher_id, CONCAT(s.name, ' · ', b.name) AS label
                FROM subjects s JOIN batches b ON b.id = s.batch_id
                LEFT JOIN student_subject_teachers st ON st.subject_id = s.id AND st.student_id = $sid
                WHERE b.id IN ($in) AND COALESCE(st.teacher_id, s.teacher_id) IS NOT NULL
                UNION ALL
                SELECT b.created_by, b.name FROM batches b
                WHERE b.id IN ($in) AND NOT EXISTS (SELECT 1 FROM subjects s2 WHERE s2.batch_id = b.id AND s2.teacher_id IS NOT NULL)
             ) x JOIN users u ON u.id = x.teacher_id LEFT JOIN user_profiles p ON p.user_id = u.id
             WHERE u.is_active = 1 GROUP BY u.id ORDER BY u.name",
        );
        return [
            'contact_visible' => $visible,
            'teachers' => array_map(static fn ($t) => [
                'id' => (int) $t['id'],
                'name' => $t['name'],
                'is_admin' => $t['role'] === 'admin',
                'batches' => $t['batch_names'],
                'qualification' => $t['qualification'],
                'subjects' => $t['subjects'],
                'experience_years' => $t['experience_years'] !== null ? (int) $t['experience_years'] : null,
                'phone' => $visible ? $t['phone'] : null,
                'whatsapp' => $visible ? ($t['whatsapp'] ?: $t['phone']) : null,
                'email' => $visible ? $t['email'] : null,
            ], $rows),
        ];
    }

    /**
     * v1.6 sign-in by mobile number, username or roll number (email is handled by the caller). Phone first, then
     * username, then roll number, so an existing roll-number login never changes meaning.
     */
    private static function findLogin(string $id): ?array
    {
        $digits = preg_replace('/\D/', '', $id);
        if (strlen($digits) >= 10 && ($u = Db::one('SELECT * FROM users WHERE phone = ?', [V::normalizePhone($id)]))) return $u;
        try {
            if (($u = Db::one('SELECT * FROM users WHERE username = ?', [strtolower(trim($id))]))) return $u;
        } catch (\PDOException) {
            // not migrated yet
        }
        return Db::one('SELECT * FROM users WHERE phone = ? OR roll_no = ?', [V::normalizePhone($id), $id]);
    }

    /** v1.6 validates and normalises the optional sign-up / profile extras in place. */
    private static function checkExtras(array &$d): void
    {
        $errors = [];
        if (isset($d['username'])) {
            $u = Auth::cleanUsername($d['username']);
            if ($u === null) $errors['username'] = 'Use 3–30 letters, numbers, dot or underscore, starting with a letter.';
            else $d['username'] = $u;
        }
        if (isset($d['dob'])) {
            $t = strtotime((string) $d['dob']);
            if (!$t || !preg_match('/^\d{4}-\d{2}-\d{2}$/', (string) $d['dob']) || $t > time() || $t < strtotime('-100 years')) {
                $errors['dob'] = 'Enter the date of birth as YYYY-MM-DD.';
            }
        }
        if (isset($d['guardian_whatsapp'])) $d['guardian_whatsapp'] = V::normalizePhone($d['guardian_whatsapp']);
        if ($errors) throw HttpError::validation($errors);
    }

    public static function changePassword(Request $r): ?array
    {
        // v2.1: right after signing in with a temporary password from the admin, the current password is not asked again
        $forced = !empty($r->user['must_change_password']);
        $d = V::check($r->body(), ['current_password' => $forced ? 'max:72' : 'required', 'new_password' => 'required|min:8|max:72']);
        if (!$forced && !password_verify($d['current_password'], (string) $r->user['password_hash'])) {
            throw HttpError::validation(['current_password' => 'Current password is incorrect.']);
        }
        if (password_verify($d['new_password'], (string) $r->user['password_hash'])) {
            throw HttpError::validation(['new_password' => 'Choose a new password, not the temporary one.']);
        }
        Db::update('users', (int) $r->user['id'], ['password_hash' => password_hash($d['new_password'], PASSWORD_DEFAULT), 'must_change_password' => 0]);
        if ($forced) {
            // keep this device signed in; sign out any other device that used the temporary password
            $cur = (string) ($r->input('refresh_token') ?? '');
            Db::exec('UPDATE refresh_tokens SET revoked = 1 WHERE user_id = ? AND token_hash <> ?', [$r->user['id'], $cur !== '' ? hash('sha256', $cur) : '']);
            return ['changed' => true];
        }
        Db::exec('UPDATE refresh_tokens SET revoked = 1 WHERE user_id = ?', [$r->user['id']]);
        return null;
    }
}
