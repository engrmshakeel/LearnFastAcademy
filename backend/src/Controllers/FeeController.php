<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Audit, Auth, Db, HttpError, Notify, Payments, Perms, RateLimiter, Request, Settings, V};

/**
 * v1.6 stage 3: invoices and fee payments.
 *
 * fee_records is the invoice ledger (one row per student, class and month, with invoice_no and paid_amount so partial
 * payments add up). A student submits a payment (JazzCash / Bank Al Habib, transaction ID, date, screenshot); it stays
 * "pending" (Pending Verification) until an admin with "fees.manage" approves or rejects it. Only an approval changes
 * the invoice: a screenshot or transaction ID alone never marks anything paid.
 */
final class FeeController
{
    public const METHODS = ['jazzcash' => 'JazzCash', 'bank' => 'Bank Al Habib'];

    // ------------------------------------------------------------------ student
    /** GET /me/fees → {student, outstanding, invoices:[…], payments:[…]} */
    public static function mine(Request $r): array
    {
        if ($r->user['role'] !== 'student') throw HttpError::forbidden('Only students have fee invoices.');
        $sid = (int) $r->user['id'];
        $invoices = array_map([self::class, 'invoice'], Db::all(self::INVOICE_SQL . ' WHERE f.student_id = ? ORDER BY f.period DESC, f.id DESC', [$sid]));
        $payments = array_map(static fn ($p) => self::payment($p, false), Db::all(self::PAYMENT_SQL . ' WHERE p.student_id = ? ORDER BY p.id DESC LIMIT 100', [$sid]));
        return [
            'student' => self::studentInfo($sid),
            'outstanding' => round(array_sum(array_map(static fn ($i) => $i['status'] === 'waived' ? 0 : $i['balance'], $invoices)), 2),
            'invoices' => $invoices,
            'payments' => $payments,
        ];
    }

    /**
     * POST /payments {fee_id?, amount, method: jazzcash|bank, txn_ref, paid_on: YYYY-MM-DD, proof_file_id, ocr_text?, note?}
     * Saves the payment as Pending Verification. The same transaction ID or screenshot cannot be sent twice.
     */
    public static function submit(Request $r): array
    {
        if ($r->user['role'] !== 'student') throw HttpError::forbidden('Only students submit fee payments.');
        RateLimiter::hit('payment:' . $r->user['id'], 20, 3600);
        $d = V::check($r->body(), [
            'fee_id' => 'int', 'amount' => 'required|num', 'method' => 'required|in:' . implode(',', array_keys(self::METHODS)),
            'txn_ref' => 'required|max:80', 'paid_on' => 'required|max:10', 'proof_file_id' => 'required|int',
            'ocr_text' => 'max:6000', 'note' => 'max:500',
        ]);
        $sid = (int) $r->user['id'];
        $errors = [];
        $txn = strtoupper(preg_replace('/\s+/', '', (string) $d['txn_ref']));
        if (!preg_match('/^[A-Z0-9][A-Z0-9\-\/]{4,39}$/', $txn)) $errors['txn_ref'] = 'Enter the transaction ID from your receipt (letters and numbers, at least 5).';
        if ($d['amount'] <= 0 || $d['amount'] > 1000000) $errors['amount'] = 'Enter the amount you paid.';
        $t = strtotime((string) $d['paid_on']);
        if (!preg_match('/^\d{4}-\d{2}-\d{2}$/', (string) $d['paid_on']) || !$t) $errors['paid_on'] = 'Enter the payment date.';
        elseif ($t > strtotime('tomorrow') || $t < strtotime('-1 year')) $errors['paid_on'] = 'The payment date must be within the last year.';
        $fee = null;
        if (!empty($d['fee_id'])) {
            $fee = Db::one('SELECT * FROM fee_records WHERE id = ? AND student_id = ?', [$d['fee_id'], $sid]);
            if (!$fee) $errors['fee_id'] = 'Choose one of your invoices.';
            elseif ($fee['status'] !== 'due') $errors['fee_id'] = $fee['status'] === 'paid' ? 'This invoice is already paid.' : 'This invoice was waived.';
        }
        $file = Db::one('SELECT id, owner_id, purpose, sha256 FROM files WHERE id = ?', [$d['proof_file_id']]);
        if (!$file || (int) $file['owner_id'] !== $sid || $file['purpose'] !== 'payment') $errors['proof_file_id'] = 'Upload the payment screenshot again.';
        if ($errors) throw HttpError::validation($errors);

        // Duplicate protection: an open or approved payment (or a paid course / class request) with the same transaction
        // ID, or the very same picture, is refused. A rejected payment may be corrected and sent again.
        if (Db::value("SELECT 1 FROM payments WHERE txn_ref = ? AND status <> 'rejected' LIMIT 1", [$txn])
            || Db::value("SELECT 1 FROM course_enrollments WHERE txn_ref = ? AND status IN ('pending','active') LIMIT 1", [$txn])) {
            throw new HttpError(409, 'duplicate_payment', 'A payment with this transaction ID was already sent. You do not need to send it again.');
        }
        if ($file['sha256'] && Db::value("SELECT 1 FROM payments p JOIN files f ON f.id = p.proof_file_id WHERE f.sha256 = ? AND p.status <> 'rejected' LIMIT 1", [$file['sha256']])) {
            throw new HttpError(409, 'duplicate_payment', 'This screenshot was already sent with another payment.');
        }
        $read = isset($d['ocr_text']) && trim((string) $d['ocr_text']) !== '' ? Payments::parse((string) $d['ocr_text']) : null;
        $ref = self::newRef();
        $id = Db::insert('payments', [
            'ref' => $ref, 'student_id' => $sid, 'fee_id' => $fee['id'] ?? null, 'batch_id' => $fee['batch_id'] ?? null,
            'amount' => round((float) $d['amount'], 2), 'method' => $d['method'], 'txn_ref' => $txn, 'paid_on' => $d['paid_on'],
            'proof_file_id' => (int) $file['id'], 'note' => $d['note'] ?? null,
            'ocr_json' => $read !== null ? json_encode(['fields' => $read, 'text' => mb_substr((string) $d['ocr_text'], 0, 3000)], JSON_UNESCAPED_UNICODE) : null,
        ]);
        Notify::admins('fee_payment', 'New fee payment: ' . $r->user['name'],
            'Rs ' . number_format((float) $d['amount']) . ' · ' . self::METHODS[$d['method']] . " · ref $ref · Pending verification", '/app/admin?tab=payments');
        return self::one($id, $r->user);
    }

    // ------------------------------------------------------------------ shared
    /** GET /payments?status=&q=&student_id= — students: their own; admins: everyone. */
    public static function index(Request $r): array
    {
        $where = ['1 = 1'];
        $args = [];
        $admin = !empty($r->user['is_admin']);
        if (!$admin) {
            if ($r->user['role'] !== 'student') throw HttpError::forbidden('Only the academy admin can see payments.');
            $where[] = 'p.student_id = ?'; $args[] = $r->user['id'];
        }
        $status = (string) ($r->query['status'] ?? '');
        if ($status !== '') {
            if (!in_array($status, ['pending', 'approved', 'rejected'], true)) throw HttpError::validation(['status' => 'Invalid value.']);
            $where[] = 'p.status = ?'; $args[] = $status;
        }
        if ($admin && ($sid = $r->queryInt('student_id')) !== null) { $where[] = 'p.student_id = ?'; $args[] = $sid; }
        if (($q = trim((string) ($r->query['q'] ?? ''))) !== '') {
            $where[] = '(u.name LIKE ? OR u.phone LIKE ? OR u.roll_no LIKE ? OR p.txn_ref LIKE ? OR p.ref LIKE ?)';
            array_push($args, "%$q%", "%$q%", "%$q%", "%$q%", "%$q%");
        }
        $rows = Db::all(self::PAYMENT_SQL . ' WHERE ' . implode(' AND ', $where) . " ORDER BY (p.status = 'pending') DESC, p.id DESC LIMIT 300", $args);
        return array_map(static fn ($p) => self::payment($p, $admin), $rows);
    }

    /** GET /payments/{id} — the payer or an admin; includes the receipt details once approved. */
    public static function show(Request $r): array
    {
        return self::one($r->int('id'), $r->user);
    }

    /** GET /invoices/{id} — the student, an admin, or (read only) a teacher who teaches the student. */
    public static function showInvoice(Request $r): array
    {
        $f = Db::one(self::INVOICE_SQL . ' WHERE f.id = ?', [$r->int('id')]) ?? throw HttpError::notFound('Invoice');
        $u = $r->user;
        if ($u['role'] === 'student' && (int) $f['student_id'] !== (int) $u['id']) throw HttpError::notFound('Invoice');
        if ($u['role'] !== 'student') Auth::assertStudentVisible($u, (int) $f['student_id']);
        $out = self::invoice($f);
        $out['student'] = self::studentInfo((int) $f['student_id']);
        $out['payments'] = array_map(static fn ($p) => self::payment($p, false), Db::all(self::PAYMENT_SQL . ' WHERE p.fee_id = ? ORDER BY p.id', [$f['id']]));
        $out['academy'] = self::academy();
        return $out;
    }

    // ------------------------------------------------------------------ admin
    /** POST /admin/payments/{id}/approve {fee_id?, admin_note?} — confirms the payment and updates the invoice. */
    public static function approve(Request $r): array
    {
        Perms::requireAdmin($r->user, 'fees.manage');
        $d = V::check($r->body(), ['fee_id' => 'int', 'admin_note' => 'max:500']);
        $by = (int) $r->user['id'];
        $id = $r->int('id');
        Db::tx(static function () use ($id, $d, $by) {
            $p = Db::one('SELECT * FROM payments WHERE id = ? FOR UPDATE', [$id]) ?? throw HttpError::notFound('Payment');
            if ($p['status'] !== 'pending') throw new HttpError(409, 'not_pending', 'This payment was already ' . $p['status'] . '.');
            $feeId = $d['fee_id'] ?? ($p['fee_id'] !== null ? (int) $p['fee_id'] : null);
            if ($feeId !== null) {
                $f = Db::one('SELECT * FROM fee_records WHERE id = ? AND student_id = ? FOR UPDATE', [$feeId, $p['student_id']])
                    ?? throw HttpError::validation(['fee_id' => "Choose one of this student's invoices."]);
                $paid = round((float) $f['paid_amount'] + (float) $p['amount'], 2);
                $full = $paid + 0.009 >= (float) $f['amount'];
                Db::update('fee_records', (int) $f['id'], ['paid_amount' => $paid, 'last_payment_at' => date('Y-m-d H:i:s')]
                    + ($full && $f['status'] === 'due' ? ['status' => 'paid', 'paid_at' => date('Y-m-d H:i:s')] : []));
            }
            Db::update('payments', $id, ['status' => 'approved', 'decided_by' => $by, 'decided_at' => date('Y-m-d H:i:s'),
                'admin_note' => $d['admin_note'] ?? null, 'fee_id' => $feeId, 'receipt_no' => 'RCT-' . date('ym') . '-' . str_pad((string) $id, 5, '0', STR_PAD_LEFT)]
                + ($feeId !== null ? ['batch_id' => Db::value('SELECT batch_id FROM fee_records WHERE id = ?', [$feeId])] : []));
        });
        $p = Db::one('SELECT * FROM payments WHERE id = ?', [$id]);
        Audit::log($r->user, 'payment.approve', 'payment', $id, ['ref' => $p['ref'], 'amount' => (float) $p['amount'], 'fee_id' => $p['fee_id']]);
        Notify::users((int) $p['student_id'], 'payment_approved', 'Payment confirmed: Rs ' . number_format((float) $p['amount']),
            "Receipt {$p['receipt_no']} · ref {$p['ref']}", '/app/fees');
        return self::one($id, $r->user);
    }

    /** POST /admin/payments/{id}/reject {admin_note} — keeps the payment and screenshot; the student may send a corrected one. */
    public static function reject(Request $r): array
    {
        Perms::requireAdmin($r->user, 'fees.manage');
        $d = V::check($r->body(), ['admin_note' => 'required|min:3|max:500']);
        $p = Db::one('SELECT * FROM payments WHERE id = ?', [$r->int('id')]) ?? throw HttpError::notFound('Payment');
        if ($p['status'] !== 'pending') throw new HttpError(409, 'not_pending', 'This payment was already ' . $p['status'] . '.');
        Db::update('payments', (int) $p['id'], ['status' => 'rejected', 'decided_by' => $r->user['id'], 'decided_at' => date('Y-m-d H:i:s'),
            'admin_note' => $d['admin_note']]);
        Audit::log($r->user, 'payment.reject', 'payment', (int) $p['id'], ['ref' => $p['ref'], 'reason' => $d['admin_note']]);
        Notify::users((int) $p['student_id'], 'payment_rejected', 'Payment not confirmed: ref ' . $p['ref'],
            'Reason: ' . $d['admin_note'] . ' Please check and send a corrected payment.', '/app/fees');
        return self::one((int) $p['id'], $r->user);
    }

    /**
     * POST /admin/invoices/generate {batch_id, period: YYYY-MM, due_date?} — one invoice per active student of the class
     * at its monthly fee. Students who already have that month's invoice are skipped (never duplicated).
     */
    public static function generate(Request $r): array
    {
        Perms::requireAdmin($r->user, 'fees.manage');
        $d = V::check($r->body(), ['batch_id' => 'required|int', 'period' => 'required|max:7', 'due_date' => 'max:10', 'amount' => 'num']);
        if (!preg_match('/^\d{4}-\d{2}$/', $d['period'])) throw HttpError::validation(['period' => 'Use YYYY-MM.']);
        $b = Db::one('SELECT id, name, monthly_fee FROM batches WHERE id = ?', [$d['batch_id']]) ?? throw HttpError::notFound('Class');
        $amount = $d['amount'] ?? ($b['monthly_fee'] !== null ? (float) $b['monthly_fee'] : null);
        if (!$amount || $amount <= 0) throw HttpError::validation(['amount' => 'Set the monthly fee of this class first, or enter an amount.']);
        $students = array_map('intval', array_column(Db::all(
            "SELECT bs.student_id FROM batch_students bs JOIN users u ON u.id = bs.student_id
             WHERE bs.batch_id = ? AND u.is_active = 1 AND (bs.access_until IS NULL OR bs.access_until > NOW())", [$b['id']]), 'student_id'));
        $made = 0;
        foreach ($students as $sid) {
            $n = Db::exec('INSERT IGNORE INTO fee_records (batch_id, student_id, period, amount, status, due_date, issued_at) VALUES (?, ?, ?, ?, \'due\', ?, NOW())',
                [$b['id'], $sid, $d['period'], $amount, $d['due_date'] ?? null]);
            if ($n) {
                $made++;
                Notify::users($sid, 'invoice', 'New fee invoice: ' . $b['name'], 'Rs ' . number_format($amount) . ' for ' . $d['period'] . ($d['due_date'] ?? null ? ' · due ' . $d['due_date'] : ''), '/app/fees');
            }
        }
        self::numberInvoices();
        Audit::log($r->user, 'invoices.generate', 'batch', (int) $b['id'], ['period' => $d['period'], 'amount' => $amount, 'created' => $made]);
        return ['created' => $made, 'skipped' => count($students) - $made, 'students' => count($students)];
    }

    /** Gives every invoice without a number one (INV-YYYYMM-00042). Called after fee records are created. */
    public static function numberInvoices(): void
    {
        try {
            Db::exec("UPDATE fee_records SET invoice_no = CONCAT('INV-', REPLACE(period, '-', ''), '-', LPAD(id, 5, '0')), issued_at = COALESCE(issued_at, NOW())
                      WHERE invoice_no IS NULL");
        } catch (\PDOException) {
            // not migrated yet
        }
    }

    // ------------------------------------------------------------------ helpers
    private const INVOICE_SQL = 'SELECT f.*, b.name AS batch_name, b.grade AS batch_grade FROM fee_records f JOIN batches b ON b.id = f.batch_id';
    private const PAYMENT_SQL = 'SELECT p.*, u.name AS student_name, u.roll_no, u.phone AS student_phone, f.invoice_no, f.period, f.amount AS invoice_amount,
          f.paid_amount AS invoice_paid, b.name AS batch_name, d.name AS decided_by_name
        FROM payments p JOIN users u ON u.id = p.student_id LEFT JOIN fee_records f ON f.id = p.fee_id
        LEFT JOIN batches b ON b.id = COALESCE(p.batch_id, f.batch_id) LEFT JOIN users d ON d.id = p.decided_by';

    private static function newRef(): string
    {
        do { $ref = 'PAY-' . date('ymd') . '-' . strtoupper(bin2hex(random_bytes(3))); } while (Db::value('SELECT 1 FROM payments WHERE ref = ?', [$ref]));
        return $ref;
    }

    private static function one(int $id, array $user): array
    {
        $p = Db::one(self::PAYMENT_SQL . ' WHERE p.id = ?', [$id]) ?? throw HttpError::notFound('Payment');
        $admin = !empty($user['is_admin']);
        if (!$admin && (int) $p['student_id'] !== (int) $user['id']) throw HttpError::notFound('Payment');
        $out = self::payment($p, $admin);
        $out['student'] = self::studentInfo((int) $p['student_id']);
        $out['academy'] = self::academy();
        return $out;
    }

    public static function invoice(array $f): array
    {
        $amount = (float) $f['amount'];
        $paid = isset($f['paid_amount']) ? (float) $f['paid_amount'] : ($f['status'] === 'paid' ? $amount : 0.0);
        return [
            'id' => (int) $f['id'], 'invoice_no' => $f['invoice_no'] ?? null, 'period' => $f['period'],
            'batch_id' => (int) $f['batch_id'], 'batch_name' => $f['batch_name'] ?? null, 'student_id' => (int) $f['student_id'],
            'amount' => $amount, 'paid_amount' => $paid, 'balance' => $f['status'] === 'due' ? max(0.0, round($amount - $paid, 2)) : 0.0,
            'status' => $f['status'], 'due_date' => $f['due_date'], 'paid_at' => $f['paid_at'], 'issued_at' => $f['issued_at'] ?? null,
            'last_payment_at' => $f['last_payment_at'] ?? null, 'note' => $f['note'],
            'pending_payment' => (bool) Db::value("SELECT 1 FROM payments WHERE fee_id = ? AND status = 'pending' LIMIT 1", [$f['id']]),
        ];
    }

    private static function payment(array $p, bool $admin): array
    {
        $out = [
            'id' => (int) $p['id'], 'ref' => $p['ref'], 'student_id' => (int) $p['student_id'], 'student_name' => $p['student_name'],
            'roll_no' => $p['roll_no'], 'fee_id' => $p['fee_id'] !== null ? (int) $p['fee_id'] : null, 'invoice_no' => $p['invoice_no'],
            'period' => $p['period'], 'batch_name' => $p['batch_name'], 'amount' => (float) $p['amount'], 'method' => $p['method'],
            'method_label' => self::METHODS[$p['method']] ?? $p['method'], 'txn_ref' => $p['txn_ref'], 'paid_on' => $p['paid_on'],
            'proof_file_id' => $p['proof_file_id'] !== null ? (int) $p['proof_file_id'] : null, 'note' => $p['note'],
            'status' => $p['status'], 'status_label' => ['pending' => 'Pending Verification', 'approved' => 'Approved', 'rejected' => 'Rejected'][$p['status']],
            'admin_note' => $p['admin_note'], 'decided_at' => $p['decided_at'], 'decided_by_name' => $p['decided_by_name'] ?? null,
            'receipt_no' => $p['receipt_no'], 'created_at' => $p['created_at'],
        ];
        if ($admin) {
            $out['student_phone'] = $p['student_phone'];
            $out['invoice_amount'] = $p['invoice_amount'] !== null ? (float) $p['invoice_amount'] : null;
            $out['invoice_balance'] = $p['invoice_amount'] !== null ? max(0.0, round((float) $p['invoice_amount'] - (float) $p['invoice_paid'], 2)) : null;
            $out['checks'] = $p['status'] === 'pending' ? self::checks($p) : null;
        }
        return $out;
    }

    /** Hints for the admin (never decisions): amount vs invoice, our account on the receipt, ID on the receipt, duplicates. */
    private static function checks(array $p): array
    {
        $ocr = !empty($p['ocr_json']) ? json_decode((string) $p['ocr_json'], true) : null;
        $fields = $ocr['fields'] ?? null;
        $text = (string) ($ocr['text'] ?? '');
        $digits = preg_replace('/\D/', '', $text);
        $accounts = [];
        foreach ([Settings::text('jazzcash_number'), Settings::text('bank_account')] as $n) {
            $n = preg_replace('/\D/', '', $n); if (strlen($n) >= 10) $accounts[] = substr($n, -10);
        }
        $balance = $p['invoice_amount'] !== null ? round((float) $p['invoice_amount'] - (float) $p['invoice_paid'], 2) : null;
        $sha = $p['proof_file_id'] ? Db::value('SELECT sha256 FROM files WHERE id = ?', [$p['proof_file_id']]) : null;
        return [
            'amount_seen' => isset($fields['amount']) ? (float) $fields['amount'] : null,
            'amount_matches' => $balance !== null ? abs((float) $p['amount'] - $balance) < 0.01 : null,
            'receipt_amount_matches' => isset($fields['amount']) ? abs((float) $fields['amount'] - (float) $p['amount']) < 0.01 : null,
            'account_matches' => $accounts && $digits !== '' ? (bool) array_filter($accounts, static fn ($a) => str_contains($digits, $a)) : null,
            'ref_on_receipt' => $text !== '' ? str_contains(strtoupper(preg_replace('/\s+/', '', $text)), (string) $p['txn_ref']) : null,
            'duplicate_ref' => (bool) Db::value("SELECT 1 FROM payments WHERE txn_ref = ? AND id <> ? AND status <> 'rejected' LIMIT 1", [$p['txn_ref'], $p['id']])
                || (bool) Db::value("SELECT 1 FROM course_enrollments WHERE txn_ref = ? AND status IN ('pending','active') LIMIT 1", [$p['txn_ref']]),
            'duplicate_image' => $sha !== null && (bool) Db::value(
                "SELECT 1 FROM payments x JOIN files f ON f.id = x.proof_file_id WHERE f.sha256 = ? AND x.id <> ? AND x.status <> 'rejected' LIMIT 1", [$sha, $p['id']]),
            'receipt' => $fields,
        ];
    }

    /** Student details shown on the form, invoices and receipts (auto-filled from the account). */
    public static function studentInfo(int $sid): array
    {
        $u = Db::one('SELECT u.id, u.name, u.roll_no, u.phone, p.parent_name, p.class_level FROM users u LEFT JOIN user_profiles p ON p.user_id = u.id WHERE u.id = ?', [$sid]) ?? [];
        $batches = Db::all("SELECT b.name, b.grade FROM batch_students bs JOIN batches b ON b.id = bs.batch_id
                            WHERE bs.student_id = ? AND b.is_course = 0 AND (bs.access_until IS NULL OR bs.access_until > NOW()) ORDER BY b.name", [$sid]);
        return [
            'id' => $sid, 'student_code' => Auth::studentCode($sid), 'name' => $u['name'] ?? null, 'roll_no' => $u['roll_no'] ?? null,
            'phone' => $u['phone'] ?? null, 'parent_name' => $u['parent_name'] ?? null,
            'class' => $batches ? ($batches[0]['grade'] ?: ($u['class_level'] ?? null)) : ($u['class_level'] ?? null),
            'batch' => $batches ? implode(', ', array_column($batches, 'name')) : null,
        ];
    }

    private static function academy(): array
    {
        return ['name' => 'Learn Fast Academy', 'phone' => Settings::text('academy_phone'), 'website' => 'learnfastacademy.site'];
    }
}
