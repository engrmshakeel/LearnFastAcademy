<?php
declare(strict_types=1);

namespace LFA;

/**
 * Admin "access rules" (v1.3): on/off switches stored in app_settings.
 * Unknown keys are rejected; missing rows fall back to the defaults below.
 */
final class Settings
{
    public const DEFAULTS = [
        'student_signup_enabled'       => true,  // new students may create an account in the app
        'teacher_signup_enabled'       => true,  // new teachers may request an account in the app
        'student_approval_required'    => false, // retired in v1.4: students always sign in; classes need approval instead
        'teacher_approval_required'    => true,  // new teachers wait for the admin to approve them
        'students_access_enabled'      => true,  // off = students cannot sign in or use the app (e.g. holidays)
        'discussion_enabled'           => true,  // students' discussion rooms are open
        'discussion_students_can_post' => true,  // off = read-only rooms for students (announcements only)
        // v1.4
        'teacher_contact_visible'      => true,  // students see their teachers' phone / WhatsApp / email
        'live_classes_enabled'         => true,  // live online classes (video room) for students
        'lead_forms_enabled'           => true,  // public "Find a tutor" / "Become a tutor" ad forms accept requests
        'courses_enabled'              => true,  // paid courses catalog and enrolment requests for students
        // v1.9
        'notifications_required'       => false, // on = the Android app cannot be used until phone notifications are allowed
    ];

    /** Text settings (v1.4). Value rules are checked in setText(). */
    public const TEXT_DEFAULTS = [
        'tiktok_pixel_id' => '', // TikTok Ads pixel for the ad landing pages; empty = nothing is sent to TikTok
        'course_payment_instructions' => '', // shown to students before they pay for a course (JazzCash / Easypaisa / bank)
        // v1.6 official academy contact and the two payment accounts shown on Fees & Payments (with copy buttons)
        'academy_phone'   => '0300-4097608',
        'academy_whatsapp' => '0300-4097608',
        'edu_keep_approved_days' => '120', // v2.3: approved Education updates are deleted after this many days (0 = keep; pinned always stay)
        'edu_blocked_words' => '', // v2.0: words / phrases never collected into Education updates (comma or new line) // v1.8: the academy's WhatsApp number (website button, app contact, messages)
        'jazzcash_title'  => 'Muhammad Shakeel',
        'jazzcash_number' => '03004097608',
        'bank_name'       => 'Bank Al Habib',
        'bank_title'      => 'Muhammad Shakeel',
        'bank_account'    => '10960081001678010',
    ];

    /** v1.6: the payment accounts as structured data for the apps (empty accounts are left out). */
    public static function paymentAccounts(): array
    {
        $t = self::texts();
        $out = [];
        if ($t['jazzcash_number'] !== '') {
            $out[] = ['method' => 'jazzcash', 'label' => 'JazzCash', 'title' => $t['jazzcash_title'], 'number' => $t['jazzcash_number'], 'bank' => null];
        }
        if ($t['bank_account'] !== '') {
            $out[] = ['method' => 'bank', 'label' => $t['bank_name'] ?: 'Bank', 'title' => $t['bank_title'], 'number' => $t['bank_account'], 'bank' => $t['bank_name']];
        }
        return $out;
    }
    private static ?array $textCache = null;

    public static function texts(): array
    {
        if (self::$textCache === null) {
            $rows = [];
            try {
                $keys = array_keys(self::TEXT_DEFAULTS);
                $in = implode(',', array_fill(0, count($keys), '?'));
                foreach (Db::all("SELECT setting_key, value FROM app_settings WHERE setting_key IN ($in)", $keys) as $row) {
                    $rows[$row['setting_key']] = $row['value'];
                }
            } catch (\PDOException) {
            }
            self::$textCache = array_replace(self::TEXT_DEFAULTS, $rows);
        }
        return self::$textCache;
    }

    public static function text(string $key): string
    {
        return self::texts()[$key] ?? throw new \InvalidArgumentException("Unknown setting $key");
    }

    /** @param array<string, string> $values */
    public static function setText(array $values): array
    {
        $errors = [];
        foreach ($values as $k => $v) {
            $v = trim((string) $v);
            if (!array_key_exists($k, self::TEXT_DEFAULTS)) { $errors[$k] = 'Unknown setting.'; continue; }
            if ($k === 'tiktok_pixel_id' && $v !== '' && !preg_match('/^[A-Z0-9]{8,32}$/', strtoupper($v))) {
                $errors[$k] = 'A TikTok Pixel ID has 8–32 letters and numbers, e.g. CQ1A2B3C4D5E6F7G8H9I.';
            }
            if ($k === 'edu_keep_approved_days' && (!ctype_digit($v) || !in_array((int) $v, EduNews::KEEP_CHOICES, true))) {
                $errors[$k] = 'Choose one of the offered periods.';
            }
            if ($k === 'edu_blocked_words' && mb_strlen($v) > 3000) $errors[$k] = 'Please keep the list under 3000 characters.';
            if ($k === 'course_payment_instructions' && mb_strlen($v) > 1000) {
                $errors[$k] = 'Please keep the payment details under 1000 characters.';
            }
            if (in_array($k, ['jazzcash_number', 'bank_account'], true) && $v !== '' && !preg_match('/^[0-9 \-]{6,34}$/', $v)) {
                $errors[$k] = 'Use digits only (spaces and dashes are allowed).';
            }
            if ($k === 'academy_whatsapp' && $v !== '' && (!preg_match('/^\+?[0-9 \-]{10,20}$/', $v) || strlen(preg_replace('/\D/', '', $v)) < 10)) {
                $errors[$k] = 'Enter a mobile number such as 0300-4097608 or +923004097608.';
            }
            if (in_array($k, ['academy_phone', 'jazzcash_title', 'bank_name', 'bank_title'], true) && mb_strlen($v) > 120) {
                $errors[$k] = 'Must be at most 120 characters.';
            }
        }
        if ($errors) throw HttpError::validation($errors);
        foreach ($values as $k => $v) {
            $v = trim((string) $v);
            if ($k === 'tiktok_pixel_id') $v = strtoupper($v);
            Db::exec(
                'INSERT INTO app_settings (setting_key, value) VALUES (?, ?) ON DUPLICATE KEY UPDATE value = VALUES(value)',
                [$k, $v],
            );
        }
        self::$textCache = null;
        return self::texts();
    }

    private static ?array $cache = null;

    public static function all(): array
    {
        if (self::$cache === null) {
            $rows = [];
            try {
                foreach (Db::all('SELECT setting_key, value FROM app_settings') as $row) {
                    $rows[$row['setting_key']] = $row['value'] === '1';
                }
            } catch (\PDOException) {
                // Table not migrated yet: behave like v1.2 (defaults).
            }
            self::$cache = array_replace(self::DEFAULTS, array_intersect_key($rows, self::DEFAULTS));
        }
        return self::$cache;
    }

    public static function on(string $key): bool
    {
        return self::all()[$key] ?? throw new \InvalidArgumentException("Unknown setting $key");
    }

    /** @param array<string, bool> $values */
    public static function set(array $values): array
    {
        foreach ($values as $k => $v) {
            if (!array_key_exists($k, self::DEFAULTS)) throw HttpError::validation([$k => 'Unknown setting.']);
            Db::exec(
                'INSERT INTO app_settings (setting_key, value) VALUES (?, ?) ON DUPLICATE KEY UPDATE value = VALUES(value)',
                [$k, $v ? '1' : '0'],
            );
        }
        self::$cache = null;
        return self::all();
    }
}
