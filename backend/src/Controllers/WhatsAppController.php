<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Auth, Config, Db, HttpError, Perms, RateLimiter, Request, Settings, V};

/**
 * v1.8 "Option 1" WhatsApp to parents — free, no WhatsApp API.
 *
 * The admin taps "Send on WhatsApp" next to an invoice, a receipt or a student. The server writes the message (with a
 * signed link to a printable copy) and the parent's WhatsApp number; the app or website then opens WhatsApp with that
 * chat and the text ready, and the admin presses Send. Every prepared message is logged (whatsapp_log).
 *
 * Share links (https://learnfastacademy.site/share/?k=invoice&id=12&e=…&t=…) work without signing in, for 60 days,
 * and show only that one document (no phone numbers). The signature uses the server's secret, so links cannot be guessed
 * or changed to show someone else's invoice.
 */
final class WhatsAppController
{
    public const KINDS = ['invoice', 'receipt', 'report'];
    private const LINK_DAYS = 60;

    /** POST /admin/whatsapp/prepare {kind: invoice|receipt|report, id} → {to, to_label, message, link, wa_url, app_url} */
    public static function prepare(Request $r): array
    {
        $d = V::check($r->body(), ['kind' => 'required|in:' . implode(',', self::KINDS), 'id' => 'required|int']);
        $kind = (string) $d['kind'];
        $id = (int) $d['id'];
        if ($kind !== 'report') Perms::require($r->user, 'fees.manage');
        $doc = self::document($kind, $id) ?? throw HttpError::notFound(ucfirst($kind));
        if ($kind === 'receipt' && $doc['payment']['status'] !== 'approved') {
            throw HttpError::validation(['id' => 'A receipt can be sent after the payment is approved.']);
        }
        $sid = (int) $doc['student']['id'];
        [$to, $toLabel] = self::parentNumber($sid);
        $link = self::link($kind, $id);
        $message = self::message($kind, $doc, $link);
        Db::insert('whatsapp_log', ['kind' => $kind, 'ref_id' => $id, 'student_id' => $sid, 'to_phone' => $to, 'sent_by' => (int) $r->user['id']]);
        $q = rawurlencode($message);
        return [
            'kind' => $kind, 'id' => $id, 'student_name' => $doc['student']['name'],
            'to' => $to, 'to_label' => $toLabel, 'message' => $message, 'link' => $link,
            'wa_url' => $to ? "https://wa.me/$to?text=$q" : "https://wa.me/?text=$q",
            'app_url' => 'whatsapp://send?' . ($to ? "phone=$to&" : '') . "text=$q",
        ];
    }

    /** GET /admin/whatsapp/log → last 100 prepared messages */
    public static function log(Request $r): array
    {
        return array_map(static fn ($x) => [
            'id' => (int) $x['id'], 'kind' => $x['kind'], 'ref_id' => (int) $x['ref_id'], 'student_id' => (int) $x['student_id'],
            'student_name' => $x['student_name'], 'to_phone' => $x['to_phone'], 'sent_by_name' => $x['sent_by_name'], 'created_at' => $x['created_at'],
        ], Db::all('SELECT w.*, s.name AS student_name, u.name AS sent_by_name FROM whatsapp_log w
            LEFT JOIN users s ON s.id = w.student_id LEFT JOIN users u ON u.id = w.sent_by ORDER BY w.id DESC LIMIT 100'));
    }

    /** GET /share/{kind}/{id}?e=…&t=… — public, for the parent's link. */
    public static function shared(Request $r): array
    {
        RateLimiter::hit('share:' . $r->ip(), 120, 3600);
        $kind = (string) ($r->params['kind'] ?? '');
        $id = $r->int('id');
        $exp = (int) ($r->query['e'] ?? 0);
        $t = (string) ($r->query['t'] ?? '');
        if (!in_array($kind, self::KINDS, true) || !hash_equals(self::sign($kind, $id, $exp), $t)) {
            throw HttpError::notFound('Document');
        }
        if ($exp < time()) throw new HttpError(410, 'link_expired', 'This link has expired. Ask the academy to send it again.');
        $doc = self::document($kind, $id) ?? throw HttpError::notFound('Document');
        if ($kind === 'receipt' && $doc['payment']['status'] !== 'approved') throw HttpError::notFound('Document');
        unset($doc['student']['phone']);
        $doc['kind'] = $kind;
        $doc['academy'] = self::academy();
        return $doc;
    }

    // ------------------------------------------------------------------ helpers
    public static function link(string $kind, int $id): string
    {
        $exp = time() + self::LINK_DAYS * 86400;
        $base = rtrim((string) Config::get('site_url', 'https://learnfastacademy.site'), '/');
        return "$base/share/?k=$kind&id=$id&e=$exp&t=" . self::sign($kind, $id, $exp);
    }

    private static function sign(string $kind, int $id, int $exp): string
    {
        return substr(hash_hmac('sha256', "share|$kind|$id|$exp", (string) Config::get('jwt_secret')), 0, 32);
    }

    /** International number without "+" for wa.me (Pakistani 03xx… becomes 923xx…), or null. */
    public static function waNumber(?string $phone): ?string
    {
        $d = preg_replace('/\D+/', '', (string) $phone);
        if (str_starts_with($d, '00')) $d = substr($d, 2);
        if (str_starts_with($d, '03') && strlen($d) === 11) $d = '92' . substr($d, 1);
        if (str_starts_with($d, '3') && strlen($d) === 10) $d = '92' . $d;
        return strlen($d) >= 10 && strlen($d) <= 15 ? $d : null;
    }

    /** @return array{0: ?string, 1: ?string} the parent's WhatsApp number and where it came from */
    private static function parentNumber(int $sid): array
    {
        $u = Db::one('SELECT u.phone, u.guardian_phone, p.guardian_whatsapp FROM users u LEFT JOIN user_profiles p ON p.user_id = u.id WHERE u.id = ?', [$sid]) ?? [];
        foreach ([['guardian_whatsapp', "Parent's WhatsApp"], ['guardian_phone', "Parent's phone"]] as [$k, $label]) {
            if ($n = self::waNumber($u[$k] ?? null)) return [$n, $label];
        }
        return [null, null];
    }

    private static function academy(): array
    {
        return ['name' => 'Learn Fast Academy', 'phone' => Settings::text('academy_phone'), 'whatsapp' => Settings::text('academy_whatsapp'),
            'website' => 'learnfastacademy.site', 'payment_accounts' => Settings::paymentAccounts()];
    }

    /** The document a link or message is about (null when it does not exist). */
    private static function document(string $kind, int $id): ?array
    {
        if ($kind === 'invoice') {
            $f = Db::one('SELECT f.*, b.name AS batch_name, b.grade AS batch_grade FROM fee_records f JOIN batches b ON b.id = f.batch_id WHERE f.id = ?', [$id]);
            if (!$f) return null;
            $pays = Db::all("SELECT receipt_no, amount, method, paid_on, decided_at FROM payments WHERE fee_id = ? AND status = 'approved' ORDER BY decided_at", [$id]);
            return ['invoice' => FeeController::invoice($f), 'student' => FeeController::studentInfo((int) $f['student_id']),
                'payments' => array_map(static fn ($p) => ['receipt_no' => $p['receipt_no'], 'amount' => (float) $p['amount'],
                    'method' => FeeController::METHODS[$p['method']] ?? $p['method'], 'paid_on' => $p['paid_on']], $pays)];
        }
        if ($kind === 'receipt') {
            $p = Db::one('SELECT p.*, f.invoice_no, f.period, f.amount AS invoice_amount, f.paid_amount AS invoice_paid, f.status AS invoice_status, b.name AS batch_name
                FROM payments p LEFT JOIN fee_records f ON f.id = p.fee_id LEFT JOIN batches b ON b.id = COALESCE(p.batch_id, f.batch_id) WHERE p.id = ?', [$id]);
            if (!$p) return null;
            return ['payment' => [
                'id' => (int) $p['id'], 'ref' => $p['ref'], 'receipt_no' => $p['receipt_no'], 'amount' => (float) $p['amount'],
                'method' => FeeController::METHODS[$p['method']] ?? $p['method'], 'txn_ref' => $p['txn_ref'], 'paid_on' => $p['paid_on'],
                'status' => $p['status'], 'approved_at' => $p['decided_at'], 'invoice_no' => $p['invoice_no'], 'period' => $p['period'],
                'batch_name' => $p['batch_name'],
                'invoice_balance' => $p['invoice_amount'] !== null && $p['invoice_status'] === 'due'
                    ? max(0.0, round((float) $p['invoice_amount'] - (float) $p['invoice_paid'], 2)) : ($p['invoice_amount'] !== null ? 0.0 : null),
            ], 'student' => FeeController::studentInfo((int) $p['student_id'])];
        }
        // report: a short progress report for one student
        $u = Db::one("SELECT id FROM users WHERE id = ? AND role = 'student'", [$id]);
        if (!$u) return null;
        $att = Db::one("SELECT COUNT(*) AS total, SUM(a.status IN ('present','late')) AS present, SUM(a.status = 'absent') AS absent
            FROM attendance a JOIN class_sessions s ON s.id = a.session_id WHERE a.student_id = ? AND s.session_date >= CURDATE() - INTERVAL 30 DAY", [$id]);
        $tests = Db::all("SELECT t.title, a.score, a.max_score, a.percent, a.passed, a.submitted_at FROM attempts a JOIN tests t ON t.id = a.test_id
            WHERE a.student_id = ? AND a.status = 'submitted' ORDER BY a.submitted_at DESC LIMIT 8", [$id]);
        $fees = Db::one("SELECT COALESCE(SUM(GREATEST(amount - paid_amount, 0)), 0) AS balance, COUNT(*) AS due FROM fee_records WHERE student_id = ? AND status = 'due'", [$id]);
        $total = (int) ($att['total'] ?? 0);
        return ['student' => FeeController::studentInfo($id), 'report' => [
            'period' => 'Last 30 days', 'generated_at' => date('Y-m-d H:i:s'),
            'attendance' => ['total' => $total, 'present' => (int) ($att['present'] ?? 0), 'absent' => (int) ($att['absent'] ?? 0),
                'percent' => $total ? round(100 * (int) $att['present'] / $total) : null],
            'tests' => array_map(static fn ($t) => ['title' => $t['title'], 'score' => $t['score'] !== null ? (float) $t['score'] : null,
                'max_score' => $t['max_score'] !== null ? (float) $t['max_score'] : null, 'percent' => $t['percent'] !== null ? (float) $t['percent'] : null,
                'passed' => $t['passed'] !== null ? (bool) $t['passed'] : null, 'date' => substr((string) $t['submitted_at'], 0, 10)], $tests),
            'fee_balance' => round((float) ($fees['balance'] ?? 0), 2), 'invoices_due' => (int) ($fees['due'] ?? 0),
        ]];
    }

    private static function rs(float $v): string { return 'Rs ' . number_format($v, $v == floor($v) ? 0 : 2); }

    private static function period(?string $p): string
    {
        $t = $p ? strtotime($p . (strlen($p) === 7 ? '-01' : '')) : false;
        return $t ? date('F Y', $t) : (string) $p;
    }

    private static function message(string $kind, array $doc, string $link): string
    {
        $s = $doc['student'];
        $parent = trim((string) ($s['parent_name'] ?? ''));
        $hello = 'Assalam-o-Alaikum' . ($parent !== '' ? " $parent" : '') . ',';
        $who = $s['name'] . ' (' . $s['student_code'] . ($s['class'] ? ', ' . $s['class'] : '') . ')';
        $wa = Settings::text('academy_whatsapp') ?: Settings::text('academy_phone');
        $sign = "\n\nLearn Fast Academy" . ($wa !== '' ? "\nWhatsApp: $wa" : '');
        if ($kind === 'invoice') {
            $i = $doc['invoice'];
            $lines = [$hello, '', "Fee invoice *{$i['invoice_no']}* for $who — " . self::period($i['period']) . '.',
                'Class: ' . ($i['batch_name'] ?? '-'), 'Amount: ' . self::rs($i['amount'])];
            if ($i['paid_amount'] > 0) $lines[] = 'Paid: ' . self::rs($i['paid_amount']);
            if ($i['status'] === 'paid') $lines[] = 'Status: *Paid* ✅ Thank you!';
            elseif ($i['status'] === 'waived') $lines[] = 'Status: Waived';
            else {
                $lines[] = '*Balance due: ' . self::rs($i['balance']) . '*' . ($i['due_date'] ? ' (due ' . date('j M Y', strtotime($i['due_date'])) . ')' : '');
                $acc = array_map(static fn ($a) => "{$a['label']}: {$a['number']} ({$a['title']})", Settings::paymentAccounts());
                if ($acc) { $lines[] = ''; $lines[] = 'Pay to:'; array_push($lines, ...$acc); $lines[] = 'Then send the payment screenshot in the Learn Fast Academy app.'; }
            }
            $lines[] = '';
            $lines[] = "View or download the invoice: $link";
            return implode("\n", $lines) . $sign;
        }
        if ($kind === 'receipt') {
            $p = $doc['payment'];
            $lines = [$hello, '', "Payment received ✅ for $who.", "Receipt: *{$p['receipt_no']}*", 'Amount: ' . self::rs($p['amount']) . " by {$p['method']}",
                'Paid on: ' . date('j M Y', strtotime((string) $p['paid_on']))];
            if ($p['invoice_no']) $lines[] = "Invoice: {$p['invoice_no']}" . ($p['period'] ? ' (' . self::period($p['period']) . ')' : '');
            if ($p['invoice_balance'] !== null) $lines[] = $p['invoice_balance'] > 0 ? 'Remaining balance: ' . self::rs($p['invoice_balance']) : 'Invoice fully paid. Thank you!';
            $lines[] = '';
            $lines[] = "View or download the receipt: $link";
            return implode("\n", $lines) . $sign;
        }
        $rep = $doc['report'];
        $a = $rep['attendance'];
        $lines = [$hello, '', "Progress report for $who — last 30 days:",
            $a['total'] ? "Attendance: {$a['present']}/{$a['total']} classes ({$a['percent']}%)" : 'Attendance: no classes marked yet'];
        if ($rep['tests']) {
            $lines[] = 'Recent tests:';
            foreach (array_slice($rep['tests'], 0, 4) as $t) {
                $lines[] = "• {$t['title']}: " . ($t['score'] !== null ? rtrim(rtrim(number_format($t['score'], 2), '0'), '.') . '/' . rtrim(rtrim(number_format((float) $t['max_score'], 2), '0'), '.') : '-')
                    . ($t['percent'] !== null ? ' (' . round($t['percent']) . '%)' : '');
            }
        }
        $lines[] = $rep['fee_balance'] > 0 ? 'Fee balance: ' . self::rs($rep['fee_balance']) : 'Fees: nothing due ✅';
        $lines[] = '';
        $lines[] = "Full report: $link";
        return implode("\n", $lines) . $sign;
    }
}
