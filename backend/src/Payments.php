<?php
declare(strict_types=1);

namespace LFA;

/**
 * v1.5 payment proof. A paid join / enrolment request must carry a screenshot of the payment (files.purpose 'payment').
 * The app or browser reads the text in the image (on-device OCR) and sends it as ocr_text; this class turns that text
 * into fields (method, amount, transaction ID, date, sender, receiver) for the form and for the admin, and works out
 * the checks shown on the request: amount matches the fee, the academy's account number appears on the receipt,
 * the transaction ID or the same picture was already used on another request.
 */
final class Payments
{
    public const METHODS = ['jazzcash', 'easypaisa', 'bank', 'other'];

    /** Fields found in receipt text. Every field may be null. */
    public static function parse(string $text): array
    {
        $text = mb_substr(str_replace("\r", '', $text), 0, 6000);
        $flat = preg_replace('/[ \t]+/', ' ', $text);
        $out = ['method' => null, 'amount' => null, 'txn_ref' => null, 'date' => null, 'sender' => null, 'receiver' => null, 'account' => null];

        if (preg_match('/jazz\s*cash|jazzcash|mobilink/i', $flat)) $out['method'] = 'jazzcash';
        elseif (preg_match('/easy\s*paisa|easypaisa|telenor\s*micro/i', $flat)) $out['method'] = 'easypaisa';
        elseif (preg_match('/\b(bank|HBL|UBL|MCB|Meezan|Alfalah|Allied|ABL|Askari|Faysal|Habib|JS\s*Bank|Standard\s*Chartered|NayaPay|SadaPay|Raast|IBFT|IBAN)\b/i', $flat)) $out['method'] = 'bank';

        // Amount: prefer a number next to "amount"/"total"/"paid", else the first Rs / PKR figure.
        $num = '([0-9]{1,3}(?:,[0-9]{3})+(?:\.[0-9]{1,2})?|[0-9]+(?:\.[0-9]{1,2})?)';
        foreach ([
            '/(?:total\s*amount|amount\s*(?:paid|sent|transferred)?|total|paid)\s*[:\-]?\s*(?:rs\.?|pkr)?\s*' . $num . '/i',
            '/(?:rs\.?|pkr)\s*' . $num . '/i',
            '/' . $num . '\s*(?:rs\.?|pkr)\b/i',
        ] as $re) {
            if (preg_match($re, $flat, $m)) {
                $v = (float) str_replace(',', '', $m[1]);
                if ($v > 0 && $v < 10000000) { $out['amount'] = $v; break; }
            }
        }

        // Transaction ID / reference: the first code after a label that contains a digit
        $label = '(?:\bTID\b|\bTrx\b\.?|\bTxn\b\.?|\bTransaction\b|\bTrans\b\.?|\bRef(?:erence)?\b\.?|\bReceipt\b|\bRRN\b|\bSTAN\b)'
            . '(?:\s*(?:ID|Ref(?:erence)?|No\.?|Number|#)\b\.?)*';
        if (preg_match_all('/' . $label . '\s*[:#\-]?\s*((?=[A-Z0-9\-]*\d)[A-Z0-9][A-Z0-9\-]{3,29})/i', $flat, $mm)) {
            $out['txn_ref'] = strtoupper(trim($mm[1][0], '-'));
        }

        // Date
        $months = 'jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec';
        if (preg_match('/\b(\d{4})-(\d{1,2})-(\d{1,2})\b/', $flat, $m) && checkdate((int) $m[2], (int) $m[3], (int) $m[1])) {
            $out['date'] = sprintf('%04d-%02d-%02d', $m[1], $m[2], $m[3]);
        } elseif (preg_match('/\b(\d{1,2})[\/.\-](\d{1,2})[\/.\-](\d{2,4})\b/', $flat, $m)) {
            $y = (int) $m[3] < 100 ? 2000 + (int) $m[3] : (int) $m[3];
            if (checkdate((int) $m[2], (int) $m[1], $y)) $out['date'] = sprintf('%04d-%02d-%02d', $y, $m[2], $m[1]); // day first (Pakistan)
        } elseif (preg_match("/\\b(\\d{1,2})[\\s\\-]*($months)[a-z]*[,\\s\\-]*(\\d{4})\\b/i", $flat, $m)
            || preg_match("/\\b($months)[a-z]*\\s+(\\d{1,2}),?\\s+(\\d{4})\\b/i", $flat, $m2)) {
            if (!empty($m2)) $m = [0, $m2[2], $m2[1], $m2[3]];
            $t = strtotime("{$m[1]} {$m[2]} {$m[3]}");
            if ($t) $out['date'] = date('Y-m-d', $t);
        }

        // Names: the rest of the line after a label
        $line = static function (string $labels) use ($text): ?string {
            if (!preg_match('/^\s*(?:' . $labels . ')\b\s*[:\-]?\s*(.{2,60})$/imu', $text, $m)) return null;
            $v = trim(preg_replace('/\s+/', ' ', $m[1]), " :-\t");
            return $v !== '' ? $v : null;
        };
        $out['receiver'] = $line('to|sent\s*to|receiver(?:\s*name)?|beneficiary(?:\s*name)?|recipient|paid\s*to|account\s*title');
        $out['sender'] = $line('from|sender(?:\s*name)?|sent\s*by|paid\s*by');

        // Pakistani mobile wallet number or a long account number on the receipt
        if (preg_match('/\b(03\d{2})[\s\-]?(\d{7})\b/', $flat, $m)) $out['account'] = $m[1] . $m[2];
        elseif (preg_match('/\b(PK\d{2}[A-Z]{4}\d{16})\b/i', str_replace(' ', '', $flat), $m)) $out['account'] = strtoupper($m[1]);

        $out['looks_like_receipt'] = $out['amount'] !== null && ($out['txn_ref'] !== null || $out['method'] !== null);
        return $out;
    }

    /**
     * Validated course_enrollments columns for a join / enrolment request.
     * Paid: method + a payment screenshot uploaded by this user; the fields read from it fill txn_ref / amount when empty.
     * $allowFree: a teacher may instead ask the admin for free access.
     */
    public static function fromRequest(array $body, array $user, ?float $expected, bool $allowFree = false): array
    {
        $d = V::check($body, [
            'method' => 'in:' . implode(',', self::METHODS), 'txn_ref' => 'max:80', 'amount' => 'num', 'note' => 'max:500',
            'proof_file_id' => 'int', 'ocr_text' => 'max:6000', 'free_request' => 'bool',
        ]);
        if ($allowFree && !empty($d['free_request'])) {
            return ['method' => 'free_request', 'free_request' => 1, 'amount' => 0, 'txn_ref' => null, 'proof_file_id' => null,
                'ocr_json' => null, 'expected_amount' => $expected, 'note' => $d['note'] ?? null];
        }
        $errors = [];
        if (empty($d['proof_file_id'])) $errors['proof_file_id'] = 'Upload a screenshot of your payment. It is required.';
        if (empty($d['method'])) $errors['method'] = 'Choose how you paid.';
        if ($errors) throw HttpError::validation($errors);
        $file = Db::one("SELECT id, owner_id, purpose, sha256 FROM files WHERE id = ?", [$d['proof_file_id']]);
        if (!$file || (int) $file['owner_id'] !== (int) $user['id'] || $file['purpose'] !== 'payment') {
            throw HttpError::validation(['proof_file_id' => 'Upload the payment screenshot again.']);
        }
        $read = isset($d['ocr_text']) && trim($d['ocr_text']) !== '' ? self::parse($d['ocr_text']) : null;
        $txn = trim((string) ($d['txn_ref'] ?? '')) ?: ($read['txn_ref'] ?? null);
        $amount = $d['amount'] ?? $read['amount'] ?? $expected;
        if ($amount !== null && ($amount < 0 || $amount > 10000000)) throw HttpError::validation(['amount' => 'Enter a valid amount.']);
        return [
            'method' => $d['method'], 'txn_ref' => $txn !== null ? mb_substr($txn, 0, 80) : null, 'amount' => $amount,
            'note' => $d['note'] ?? null, 'proof_file_id' => (int) $file['id'], 'free_request' => 0, 'expected_amount' => $expected,
            'ocr_json' => $read !== null ? json_encode(['fields' => $read, 'text' => mb_substr($d['ocr_text'], 0, 3000)], JSON_UNESCAPED_UNICODE) : null,
        ];
    }

    /**
     * Checks for the admin, worked out when the request is shown:
     *  amount_matches   — the amount on the receipt equals the fee (null when unknown)
     *  account_matches  — a phone / account number from the payment instructions appears on the receipt (null when unknown)
     *  ref_on_receipt   — the transaction ID typed in is found in the screenshot text (null when there is no text)
     *  duplicate_ref    — another request used the same transaction ID
     *  duplicate_image  — another request used the very same picture
     */
    public static function checks(array $e): ?array
    {
        if (empty($e['proof_file_id']) && empty($e['txn_ref'])) return null;
        $ocr = !empty($e['ocr_json']) ? json_decode((string) $e['ocr_json'], true) : null;
        $fields = $ocr['fields'] ?? null;
        $text = (string) ($ocr['text'] ?? '');
        $expected = isset($e['expected_amount']) && $e['expected_amount'] !== null ? (float) $e['expected_amount'] : null;
        $seen = $fields['amount'] ?? null;
        $digits = preg_replace('/\D/', '', $text);
        $accounts = [];
        // v1.6: the structured JazzCash number and bank account count as "our" accounts too.
        preg_match_all('/\d[\d\s\-]{9,30}\d/', Settings::text('course_payment_instructions') . "\n" . Settings::text('jazzcash_number')
            . "\n" . Settings::text('bank_account'), $m);
        foreach ($m[0] as $n) { $n = preg_replace('/\D/', '', $n); if (strlen($n) >= 10) $accounts[] = substr($n, -10); }
        $sha = !empty($e['proof_file_id']) ? Db::value('SELECT sha256 FROM files WHERE id = ?', [$e['proof_file_id']]) : null;
        return [
            'amount_seen' => $seen !== null ? (float) $seen : null,
            'amount_matches' => $seen !== null && $expected !== null && $expected > 0 ? abs((float) $seen - $expected) < 0.01 : null,
            'account_matches' => $accounts && $digits !== '' ? (bool) array_filter($accounts, static fn ($a) => str_contains($digits, $a)) : null,
            'ref_on_receipt' => !empty($e['txn_ref']) && $text !== ''
                ? str_contains(strtoupper(preg_replace('/\s+/', '', $text)), strtoupper(preg_replace('/\s+/', '', (string) $e['txn_ref']))) : null,
            'duplicate_ref' => !empty($e['txn_ref']) && (bool) Db::value(
                "SELECT 1 FROM course_enrollments WHERE txn_ref = ? AND id <> ? AND status <> 'cancelled' LIMIT 1", [$e['txn_ref'], $e['id']]),
            'duplicate_image' => $sha !== null && (bool) Db::value(
                "SELECT 1 FROM course_enrollments e JOIN files f ON f.id = e.proof_file_id
                 WHERE f.sha256 = ? AND e.id <> ? AND e.status <> 'cancelled' LIMIT 1", [$sha, $e['id']]),
            'receipt' => $fields,
        ];
    }
}
