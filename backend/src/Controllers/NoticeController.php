<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Audit, Auth, Db, HttpError, Perms, Request, V};

/** Home-tuition notice board + fee/payment status. */
final class NoticeController
{
    private const RULES = [
        'batch_id' => 'int', 'category' => 'in:schedule,holiday,reschedule,test,homework,fee,general',
        'title' => 'required|max:190', 'body' => 'required|max:10000', 'event_at' => 'datetime', 'is_pinned' => 'bool',
    ];

    /** ?since=ISO for incremental sync by the app's background worker. */
    public static function index(Request $r): array
    {
        $ids = Auth::batchIds($r->user) ?: [0];
        $where = '(n.batch_id IS NULL OR n.batch_id IN (' . implode(',', $ids) . '))';
        $p = [];
        if (!empty($r->query['since'])) { $where .= ' AND n.created_at > ?'; $p[] = date('Y-m-d H:i:s', strtotime($r->query['since'])); }
        if (!empty($r->query['category'])) { $where .= ' AND n.category = ?'; $p[] = $r->query['category']; }
        $rows = Db::all(
            "SELECT n.*, b.name AS batch_name FROM notices n LEFT JOIN batches b ON b.id = n.batch_id
             WHERE $where ORDER BY n.is_pinned DESC, n.created_at DESC LIMIT 100",
            $p,
        );
        return array_map([self::class, 'map'], $rows);
    }

    public static function create(Request $r): array
    {
        $d = V::check($r->body(), self::RULES);
        if (!empty($d['batch_id'])) Auth::assertBatchAccess($r->user, $d['batch_id']);
        $id = Db::insert('notices', $d + ['created_by' => $r->user['id']]);
        // v1.9: students get it in the inbox (and on the phone)
        $nb = mb_strlen((string) ($d['body'] ?? '')) > 140 ? rtrim(mb_substr((string) $d['body'], 0, 137)) . '…' : ($d['body'] ?? null);
        if (!empty($d['batch_id'])) \LFA\Notify::batchStudents((int) $d['batch_id'], 'notice', '📢 ' . $d['title'], $nb, '/app/notices');
        else \LFA\Notify::everyone('notice', '📢 ' . $d['title'], $nb, '/app/notices');
        return self::map(Db::one('SELECT n.*, b.name AS batch_name FROM notices n LEFT JOIN batches b ON b.id = n.batch_id WHERE n.id = ?', [$id]));
    }

    public static function update(Request $r): array
    {
        Auth::guardRow($r->user, 'notices', $r->int('id'));
        $rules = self::RULES;
        $rules['title'] = 'max:190';
        $rules['body'] = 'max:10000';
        Db::update('notices', $r->int('id'), V::check($r->body(), $rules));
        $n = Db::one('SELECT n.*, b.name AS batch_name FROM notices n LEFT JOIN batches b ON b.id = n.batch_id WHERE n.id = ?', [$r->int('id')]);
        return self::map($n ?? throw HttpError::notFound('Notice'));
    }

    public static function delete(Request $r): ?array
    {
        Auth::guardRow($r->user, 'notices', $r->int('id'));
        Db::exec('DELETE FROM notices WHERE id = ?', [$r->int('id')]);
        return null;
    }

    /** Student: own fee records. Teacher: ?batch_id=&period=YYYY-MM roster with status. */
    public static function fees(Request $r): array
    {
        if ($r->user['role'] === 'student') {
            return array_map([self::class, 'fee'], Db::all(
                'SELECT f.*, b.name AS batch_name FROM fee_records f JOIN batches b ON b.id = f.batch_id
                 WHERE f.student_id = ? ORDER BY f.period DESC',
                [$r->user['id']],
            ));
        }
        $batchId = $r->queryInt('batch_id') ?? throw HttpError::validation(['batch_id' => 'Choose a batch.']);
        Auth::assertBatchAccess($r->user, $batchId);
        $period = $r->query['period'] ?? date('Y-m');
        return array_map([self::class, 'fee'], Db::all(
            'SELECT u.id AS student_id, u.name, u.roll_no, f.id, f.amount, f.status, f.due_date, f.paid_at, f.note,
                    f.invoice_no, f.paid_amount, f.last_payment_at, b.monthly_fee,
                    COALESCE(f.amount, b.monthly_fee) AS expected_amount
             FROM batch_students bs JOIN users u ON u.id = bs.student_id JOIN batches b ON b.id = bs.batch_id
             LEFT JOIN fee_records f ON f.student_id = u.id AND f.batch_id = bs.batch_id AND f.period = ?
             WHERE bs.batch_id = ? AND ' . Auth::studentScopeSql($r->user, 'bs.student_id', 'bs.batch_id') . ' ORDER BY u.name',
            [$period, $batchId],
        ));
    }

    /** DECIMAL columns arrive as strings from PDO; send real numbers to the app. */
    private static function fee(array $f): array
    {
        foreach (['amount', 'expected_amount', 'paid_amount', 'monthly_fee'] as $k) {
            if (array_key_exists($k, $f)) $f[$k] = $f[$k] === null ? null : (float) $f[$k];
        }
        foreach (['id', 'batch_id', 'student_id'] as $k) {
            if (isset($f[$k])) $f[$k] = (int) $f[$k];
        }
        return $f;
    }

    public static function upsertFee(Request $r): array
    {
        $d = V::check($r->body(), [
            'batch_id' => 'required|int', 'student_id' => 'required|int', 'period' => 'required|max:7',
            'amount' => 'required|num', 'status' => 'required|in:due,paid,waived', 'due_date' => 'max:10', 'note' => 'max:255',
        ]);
        if (!preg_match('/^\d{4}-\d{2}$/', $d['period'])) throw HttpError::validation(['period' => 'Use YYYY-MM.']);
        // v1.6: teachers see their students' fees read-only; only the admin (or a co-admin) changes financial records.
        if (empty($r->user['is_admin'])) throw HttpError::forbidden('Only the academy admin can change fees. You can view them.');
        Perms::require($r->user, 'fees.manage'); // v1.6: per co-admin
        Auth::assertBatchAccess($r->user, $d['batch_id']);
        Auth::assertStudentVisible($r->user, $d['student_id']);
        Db::exec(
            'INSERT INTO fee_records (batch_id, student_id, period, amount, status, due_date, paid_at, note)
             VALUES (?, ?, ?, ?, ?, ?, ?, ?)
             ON DUPLICATE KEY UPDATE amount = VALUES(amount), status = VALUES(status), due_date = VALUES(due_date),
                                     paid_at = VALUES(paid_at), note = VALUES(note)',
            [$d['batch_id'], $d['student_id'], $d['period'], $d['amount'], $d['status'], $d['due_date'] ?? null,
             $d['status'] === 'paid' ? date('Y-m-d H:i:s') : null, $d['note'] ?? null],
        );
        // v1.6 stage 3: keep the invoice number and paid amount in step when the admin edits a record directly
        FeeController::numberInvoices();
        try {
            Db::exec("UPDATE fee_records SET paid_amount = IF(status = 'paid', GREATEST(paid_amount, amount), paid_amount),
                      last_payment_at = IF(status = 'paid', COALESCE(last_payment_at, paid_at), last_payment_at)
                      WHERE batch_id = ? AND student_id = ? AND period = ?", [$d['batch_id'], $d['student_id'], $d['period']]);
        } catch (\PDOException) {
        }
        Audit::log($r->user, 'fee.upsert', 'fee', null, $d);
        return self::fee(Db::one('SELECT * FROM fee_records WHERE batch_id = ? AND student_id = ? AND period = ?', [$d['batch_id'], $d['student_id'], $d['period']]));
    }

    private static function map(array $n): array
    {
        return [
            'id' => (int) $n['id'], 'batch_id' => $n['batch_id'] ? (int) $n['batch_id'] : null, 'batch_name' => $n['batch_name'],
            'category' => $n['category'], 'title' => $n['title'], 'body' => $n['body'], 'event_at' => $n['event_at'],
            'is_pinned' => (bool) $n['is_pinned'], 'created_at' => $n['created_at'],
        ];
    }
}
