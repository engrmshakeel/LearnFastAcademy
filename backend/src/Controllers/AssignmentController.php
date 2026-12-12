<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Auth, Citations, Db, HttpError, Request, Scope, V};

final class AssignmentController
{
    private const RULES = [
        'batch_id' => 'required|int', 'subject_id' => 'int', 'chapter_id' => 'int',
        'title' => 'required|max:190', 'instructions' => 'max:10000', 'prompt_file_id' => 'int',
        'due_at' => 'required|datetime', 'max_marks' => 'num', 'allow_late' => 'bool',
    ];

    public static function index(Request $r): array
    {
        [$where, $p] = Scope::where($r, 'a');
        $isStudent = $r->user['role'] === 'student';
        $rows = Db::all(
            "SELECT a.*, s.name AS subject_name, c.title AS chapter_title,
               (SELECT COUNT(*) FROM batch_students bs WHERE bs.batch_id = a.batch_id) AS student_count,
               (SELECT COUNT(*) FROM submissions x WHERE x.assignment_id = a.id) AS submitted_count,
               (SELECT COUNT(*) FROM submissions x WHERE x.assignment_id = a.id AND x.status = 'reviewed') AS reviewed_count,
               my.id AS my_submission_id, my.status AS my_status, my.marks AS my_marks
             FROM assignments a
             LEFT JOIN subjects s ON s.id = a.subject_id LEFT JOIN chapters c ON c.id = a.chapter_id
             LEFT JOIN submissions my ON my.assignment_id = a.id AND my.student_id = ?
             $where ORDER BY a.due_at DESC",
            array_merge([$isStudent ? $r->user['id'] : 0], $p),
        );
        $cites = Citations::forOwners('assignment', array_column($rows, 'id'));
        return array_map(static fn($a) => self::map($a, $cites[(int) $a['id']] ?? [], $isStudent), $rows);
    }

    public static function show(Request $r): array
    {
        $a = self::find($r->int('id'), (int) $r->user['id']);
        Auth::assertBatchAccess($r->user, (int) $a['batch_id']);
        return self::map($a, Citations::forOwners('assignment', [$a['id']])[(int) $a['id']] ?? [], $r->user['role'] === 'student');
    }

    public static function create(Request $r): array
    {
        $d = V::check($r->body(), self::RULES);
        Auth::assertBatchAccess($r->user, $d['batch_id']);
        Scope::assertHierarchy($d['batch_id'], $d['subject_id'] ?? null, $d['chapter_id'] ?? null);
        $id = Db::tx(static function () use ($d, $r) {
            $id = Db::insert('assignments', $d + ['created_by' => $r->user['id']]);
            Citations::replace('assignment', $id, $r->input('citations'));
            return $id;
        });
        \LFA\Notify::batchStudents((int) $d['batch_id'], 'homework_new', '📚 New homework: ' . $d['title'], null, '/app/tasks'); // v1.9
        $r->params['id'] = (string) $id;
        return self::show($r);
    }

    public static function update(Request $r): array
    {
        Auth::guardRow($r->user, 'assignments', $r->int('id'));
        $id = $r->int('id');
        self::find($id, 0);
        $d = V::check($r->body(), array_map(fn($x) => str_replace('required|', '', $x), self::RULES));
        Db::tx(static function () use ($id, $d, $r) {
            Db::update('assignments', $id, $d);
            Citations::replace('assignment', $id, $r->input('citations'));
        });
        return self::show($r);
    }

    public static function delete(Request $r): ?array
    {
        Auth::guardRow($r->user, 'assignments', $r->int('id'));
        Db::exec('DELETE FROM assignments WHERE id = ?', [$r->int('id')]);
        Citations::deleteFor('assignment', $r->int('id'));
        return null;
    }

    /** Per-student status table: Pending / Submitted / Late / Reviewed. */
    public static function submissions(Request $r): array
    {
        Auth::guardRow($r->user, 'assignments', $r->int('id'));
        $a = self::find($r->int('id'), 0);
        $rows = Db::all(
            'SELECT u.id AS student_id, u.name, u.roll_no, s.id AS submission_id, s.status, s.submitted_at,
                    s.marks, s.grade, (SELECT COUNT(*) FROM submission_files sf WHERE sf.submission_id = s.id) AS file_count
             FROM batch_students bs JOIN users u ON u.id = bs.student_id
             LEFT JOIN submissions s ON s.assignment_id = ? AND s.student_id = u.id
             WHERE bs.batch_id = ? AND ' . Auth::studentScopeSql($r->user, 'bs.student_id', 'bs.batch_id') . ' ORDER BY (s.id IS NULL), s.submitted_at, u.name',
            [$a['id'], $a['batch_id']],
        );
        return array_map(static fn($x) => [
            'student_id' => (int) $x['student_id'], 'name' => $x['name'], 'roll_no' => $x['roll_no'],
            'submission_id' => $x['submission_id'] ? (int) $x['submission_id'] : null,
            'status' => $x['status'] ?? 'pending', 'submitted_at' => $x['submitted_at'],
            'marks' => $x['marks'] !== null ? (float) $x['marks'] : null, 'grade' => $x['grade'],
            'file_count' => (int) $x['file_count'],
        ], $rows);
    }

    /**
     * Student submits (or re-submits before review) a set of already-uploaded files.
     * Body: {"file_ids":[12,13,14], "note":"Page 2 is the diagram"}  (file order = page order)
     */
    public static function submit(Request $r): array
    {
        $a = self::find($r->int('id'), (int) $r->user['id']);
        Auth::assertBatchAccess($r->user, (int) $a['batch_id']);
        $d = V::check($r->body(), ['file_ids' => 'required|array', 'note' => 'max:2000']);
        $fileIds = array_values(array_unique(array_map('intval', $d['file_ids'])));
        if (!$fileIds || count($fileIds) > 30) throw HttpError::validation(['file_ids' => 'Attach between 1 and 30 pages/files.']);
        $owned = (int) Db::value(
            "SELECT COUNT(*) FROM files WHERE owner_id = ? AND purpose = 'submission' AND id IN (" . implode(',', $fileIds) . ')',
            [$r->user['id']],
        );
        if ($owned !== count($fileIds)) throw HttpError::validation(['file_ids' => 'Some files were not uploaded by you.']);
        $late = strtotime($a['due_at']) < time();
        if ($late && !$a['allow_late']) throw HttpError::forbidden('The due date has passed and late submissions are closed.');
        if (($a['my_status'] ?? null) === 'reviewed') throw new HttpError(409, 'already_reviewed', 'Your teacher has already reviewed this submission.');

        $sid = Db::tx(static function () use ($a, $r, $d, $fileIds, $late) {
            Db::exec(
                'INSERT INTO submissions (assignment_id, student_id, student_note, status, submitted_at)
                 VALUES (?, ?, ?, ?, NOW())
                 ON DUPLICATE KEY UPDATE student_note = VALUES(student_note), status = VALUES(status), submitted_at = NOW()',
                [$a['id'], $r->user['id'], $d['note'] ?? null, $late ? 'late' : 'submitted'],
            );
            $sid = (int) Db::value('SELECT id FROM submissions WHERE assignment_id = ? AND student_id = ?', [$a['id'], $r->user['id']]);
            Db::exec('DELETE FROM submission_files WHERE submission_id = ?', [$sid]);
            foreach ($fileIds as $i => $fid) {
                Db::insert('submission_files', ['submission_id' => $sid, 'file_id' => $fid, 'seq' => $i]);
            }
            return $sid;
        });
        return self::submissionPayload($sid);
    }

    public static function submission(Request $r): array
    {
        $s = Db::one('SELECT * FROM submissions WHERE id = ?', [$r->int('id')]) ?? throw HttpError::notFound('Submission');
        if ($r->user['role'] === 'student' && (int) $s['student_id'] !== (int) $r->user['id']) throw HttpError::forbidden();
        if ($r->user['role'] === 'teacher') Auth::assertStudentVisible($r->user, (int) $s['student_id']);
        return self::submissionPayload((int) $s['id']);
    }

    public static function review(Request $r): array
    {
        $sid = $r->int('id');
        $owner = Db::value('SELECT student_id FROM submissions WHERE id = ?', [$sid]) ?? throw HttpError::notFound('Submission');
        Auth::assertStudentVisible($r->user, (int) $owner);
        $d = V::check($r->body(), ['marks' => 'num', 'grade' => 'max:10', 'feedback' => 'max:5000']);
        Db::exec(
            "UPDATE submissions SET marks = ?, grade = ?, feedback = ?, status = 'reviewed', reviewed_at = NOW() WHERE id = ?",
            [$d['marks'] ?? null, $d['grade'] ?? null, $d['feedback'] ?? null, $sid],
        );
        return self::submissionPayload($sid);
    }

    private static function submissionPayload(int $sid): array
    {
        $s = Db::one(
            'SELECT s.*, u.name AS student_name, a.title AS assignment_title, a.max_marks
             FROM submissions s JOIN users u ON u.id = s.student_id JOIN assignments a ON a.id = s.assignment_id WHERE s.id = ?',
            [$sid],
        );
        $files = Db::all(
            'SELECT f.id, f.original_name AS name, f.mime, f.size_bytes FROM submission_files sf
             JOIN files f ON f.id = sf.file_id WHERE sf.submission_id = ? ORDER BY sf.seq',
            [$sid],
        );
        return [
            'id' => (int) $s['id'], 'assignment_id' => (int) $s['assignment_id'], 'assignment_title' => $s['assignment_title'],
            'student_id' => (int) $s['student_id'], 'student_name' => $s['student_name'], 'note' => $s['student_note'],
            'status' => $s['status'], 'submitted_at' => $s['submitted_at'],
            'marks' => $s['marks'] !== null ? (float) $s['marks'] : null,
            'max_marks' => $s['max_marks'] !== null ? (float) $s['max_marks'] : null,
            'grade' => $s['grade'], 'feedback' => $s['feedback'], 'reviewed_at' => $s['reviewed_at'],
            'files' => array_map(fn($f) => ['id' => (int) $f['id'], 'name' => $f['name'], 'mime' => $f['mime'], 'size_bytes' => (int) $f['size_bytes']], $files),
        ];
    }

    private static function find(int $id, int $userId): array
    {
        return Db::one(
            'SELECT a.*, s.name AS subject_name, c.title AS chapter_title, my.id AS my_submission_id,
                    my.status AS my_status, my.marks AS my_marks
             FROM assignments a LEFT JOIN subjects s ON s.id = a.subject_id LEFT JOIN chapters c ON c.id = a.chapter_id
             LEFT JOIN submissions my ON my.assignment_id = a.id AND my.student_id = ?
             WHERE a.id = ?',
            [$userId, $id],
        ) ?? throw HttpError::notFound('Assignment');
    }

    private static function map(array $a, array $citations, bool $forStudent): array
    {
        $out = [
            'id' => (int) $a['id'], 'batch_id' => (int) $a['batch_id'],
            'subject_id' => $a['subject_id'] ? (int) $a['subject_id'] : null, 'subject_name' => $a['subject_name'],
            'chapter_id' => $a['chapter_id'] ? (int) $a['chapter_id'] : null, 'chapter_title' => $a['chapter_title'],
            'title' => $a['title'], 'instructions' => $a['instructions'],
            'prompt_file_id' => $a['prompt_file_id'] ? (int) $a['prompt_file_id'] : null,
            'due_at' => $a['due_at'], 'max_marks' => $a['max_marks'] !== null ? (float) $a['max_marks'] : null,
            'allow_late' => (bool) $a['allow_late'], 'citations' => $citations,
        ];
        if ($forStudent) {
            $status = $a['my_status'] ?? (strtotime($a['due_at']) < time() ? 'overdue' : 'pending');
            $out += ['my_status' => $status, 'my_submission_id' => $a['my_submission_id'] ? (int) $a['my_submission_id'] : null,
                     'my_marks' => $a['my_marks'] !== null ? (float) $a['my_marks'] : null];
        } else {
            $out += ['student_count' => (int) ($a['student_count'] ?? 0), 'submitted_count' => (int) ($a['submitted_count'] ?? 0),
                     'reviewed_count' => (int) ($a['reviewed_count'] ?? 0)];
        }
        return $out;
    }
}
