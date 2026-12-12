<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Auth, Db, HttpError, Request, V};

/** In-person home tuition sessions and attendance. */
final class SessionController
{
    private const RULES = [
        'session_date' => 'required|max:10', 'start_time' => 'max:8', 'end_time' => 'max:8',
        'subject_id' => 'int', 'chapter_id' => 'int', 'topic' => 'max:190', 'notes' => 'max:5000',
    ];

    public static function index(Request $r): array
    {
        $batchId = $r->int('id');
        Auth::assertBatchAccess($r->user, $batchId);
        $rows = Db::all(
            "SELECT s.*, sub.name AS subject_name,
               (SELECT COUNT(*) FROM attendance a WHERE a.session_id = s.id AND a.status IN ('present','late')) AS present_count,
               (SELECT COUNT(*) FROM attendance a WHERE a.session_id = s.id) AS marked_count
             FROM class_sessions s
             LEFT JOIN subjects sub ON sub.id = s.subject_id
             WHERE s.batch_id = ? ORDER BY s.session_date DESC, s.start_time DESC LIMIT 100",
            [$batchId],
        );
        return array_map(static fn($s) => [
            'id' => (int) $s['id'], 'batch_id' => (int) $s['batch_id'], 'session_date' => $s['session_date'],
            'start_time' => $s['start_time'], 'end_time' => $s['end_time'], 'topic' => $s['topic'], 'notes' => $s['notes'],
            'subject_id' => $s['subject_id'] ? (int) $s['subject_id'] : null, 'subject_name' => $s['subject_name'],
            'chapter_id' => $s['chapter_id'] ? (int) $s['chapter_id'] : null,
            'present_count' => (int) $s['present_count'], 'marked_count' => (int) $s['marked_count'],
        ], $rows);
    }

    public static function create(Request $r): array
    {
        $batchId = $r->int('id');
        Auth::assertBatchAccess($r->user, $batchId);
        $d = V::check($r->body(), self::RULES);
        $id = Db::insert('class_sessions', $d + ['batch_id' => $batchId, 'created_by' => $r->user['id']]);
        return Db::one('SELECT * FROM class_sessions WHERE id = ?', [$id]);
    }

    public static function update(Request $r): array
    {
        Auth::guardRow($r->user, 'class_sessions', $r->int('id'));
        $rules = self::RULES;
        $rules['session_date'] = 'max:10';
        Db::update('class_sessions', $r->int('id'), V::check($r->body(), $rules));
        return Db::one('SELECT * FROM class_sessions WHERE id = ?', [$r->int('id')]) ?? throw HttpError::notFound('Session');
    }

    public static function delete(Request $r): ?array
    {
        Auth::guardRow($r->user, 'class_sessions', $r->int('id'));
        Db::exec('DELETE FROM class_sessions WHERE id = ?', [$r->int('id')]);
        return null;
    }

    /** Roster with current status (unmarked students included as null). */
    public static function attendance(Request $r): array
    {
        $s = Db::one('SELECT * FROM class_sessions WHERE id = ?', [$r->int('id')]) ?? throw HttpError::notFound('Session');
        Auth::assertBatchAccess($r->user, (int) $s['batch_id']);
        return Db::all(
            'SELECT u.id AS student_id, u.name, u.roll_no, a.status, a.remark
             FROM batch_students bs JOIN users u ON u.id = bs.student_id
             LEFT JOIN attendance a ON a.session_id = ? AND a.student_id = u.id
             WHERE bs.batch_id = ? AND ' . Auth::studentScopeSql($r->user, 'bs.student_id', 'bs.batch_id') . ' ORDER BY u.name',
            [$s['id'], $s['batch_id']],
        );
    }

    /** Body: {"records":[{"student_id":1,"status":"present","remark":null}, ...]} */
    public static function saveAttendance(Request $r): array
    {
        $sessionId = $r->int('id');
        $batchId = Db::value('SELECT batch_id FROM class_sessions WHERE id = ?', [$sessionId]) ?? throw HttpError::notFound('Session');
        Auth::assertBatchAccess($r->user, (int) $batchId);
        $records = $r->input('records', []);
        if (!is_array($records)) throw HttpError::validation(['records' => 'Must be a list.']);
        $allowed = array_map('intval', array_column(Db::all('SELECT bs.student_id FROM batch_students bs WHERE bs.batch_id = ? AND '
            . Auth::studentScopeSql($r->user, 'bs.student_id', 'bs.batch_id'), [$batchId]), 'student_id'));
        Db::tx(static function () use ($records, $sessionId, $allowed) {
            foreach ($records as $rec) {
                if (!in_array((int) ($rec['student_id'] ?? 0), $allowed, true)) continue;
                $status = (string) ($rec['status'] ?? '');
                if (!in_array($status, ['present', 'absent', 'late', 'excused'], true)) continue;
                Db::exec(
                    'REPLACE INTO attendance (session_id, student_id, status, remark) VALUES (?, ?, ?, ?)',
                    [$sessionId, (int) $rec['student_id'], $status, $rec['remark'] ?? null],
                );
            }
        });
        return self::attendance($r);
    }

    public static function myAttendance(Request $r): array
    {
        $rows = Db::all(
            'SELECT s.id AS session_id, s.batch_id, s.session_date, s.topic, a.status
             FROM class_sessions s JOIN batch_students bs ON bs.batch_id = s.batch_id AND bs.student_id = ?
             LEFT JOIN attendance a ON a.session_id = s.id AND a.student_id = ?
             ORDER BY s.session_date DESC LIMIT 200',
            [$r->user['id'], $r->user['id']],
        );
        $marked = array_filter($rows, fn($x) => $x['status'] !== null);
        $present = count(array_filter($marked, fn($x) => in_array($x['status'], ['present', 'late'], true)));
        return [
            'attendance_percent' => $marked ? round(100 * $present / count($marked), 1) : null,
            'sessions' => $rows,
        ];
    }
}
