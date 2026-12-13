<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Audit, Auth, Db, HttpError, Perms, Request, V};

final class BatchController
{
    private const BATCH_RULES = [
        'name' => 'required|min:2|max:120', 'grade' => 'max:40', 'time_slot' => 'max:60',
        'days' => 'max:60', 'location_note' => 'max:255', 'monthly_fee' => 'num', 'is_archived' => 'bool',
    ];

    public static function index(Request $r): array
    {
        $ids = Auth::batchIds($r->user) ?: [0];
        $rows = Db::all(
            'SELECT b.*, (SELECT COUNT(*) FROM batch_students s WHERE s.batch_id = b.id) AS student_count
             FROM batches b WHERE b.id IN (' . implode(',', $ids) . ') ORDER BY b.is_archived, b.name',
        );
        return array_map([self::class, 'mapBatch'], $rows);
    }

    public static function show(Request $r): array
    {
        $id = $r->int('id');
        Auth::assertBatchAccess($r->user, $id);
        $b = Db::one('SELECT b.*, (SELECT COUNT(*) FROM batch_students s WHERE s.batch_id = b.id) AS student_count FROM batches b WHERE id = ?', [$id]);
        $out = self::mapBatch($b);
        $out['subjects'] = self::subjects($r);
        return $out;
    }

    public static function create(Request $r): array
    {
        // v1.6: co-admins need "academics.manage", other teachers "teacher.create_classes" (main admin: always)
        Perms::require($r->user, Auth::isCoAdmin($r->user) ? 'academics.manage' : 'teacher.create_classes');
        $d = V::check($r->body(), self::BATCH_RULES);
        $id = Db::insert('batches', $d + ['created_by' => $r->user['id']]);
        $r->params['id'] = (string) $id;
        return self::show($r);
    }

    public static function update(Request $r): array
    {
        $id = $r->int('id');
        Auth::assertCanManageBatch($r->user, $id);
        $rules = self::BATCH_RULES;
        $rules['name'] = 'min:2|max:120';
        Db::update('batches', $id, V::check($r->body(), $rules));
        return self::show($r);
    }

    /**
     * v1.6 safeguard: deleting a class removes every subject, video, test, fee and attendance record in it, so only an
     * admin may do it and the request must repeat the class name (?confirm_name= or body). Archiving is the safe option.
     */
    public static function delete(Request $r): ?array
    {
        $id = $r->int('id');
        Auth::assertCanManageBatch($r->user, $id);
        $b = Db::one('SELECT id, name FROM batches WHERE id = ?', [$id]) ?? throw HttpError::notFound('Batch');
        if (empty($r->user['is_admin'])) {
            throw HttpError::forbidden('Only the academy admin can delete a class. Archive it instead to hide it.');
        }
        $confirm = trim((string) ($r->query['confirm_name'] ?? $r->input('confirm_name', '')));
        if (mb_strtolower($confirm) !== mb_strtolower(trim((string) $b['name']))) {
            throw new HttpError(409, 'confirm_delete', 'Deleting a class removes all its lessons, tests, fees and attendance for good. '
                . 'Archive it instead, or type the class name exactly to confirm.');
        }
        Db::exec('DELETE FROM batches WHERE id = ?', [$id]);
        Audit::log($r->user, 'batch.delete', 'batch', $id, ['name' => $b['name']]);
        return null;
    }

    public static function students(Request $r): array
    {
        Auth::assertBatchAccess($r->user, $r->int('id'));
        // v1.4: a teacher sees only the students they teach (admins see everyone)
        $rows = Db::all(
            'SELECT u.*, bs.joined_at FROM batch_students bs JOIN users u ON u.id = bs.student_id
             WHERE bs.batch_id = ? AND (bs.access_until IS NULL OR bs.access_until > NOW()) AND '
                . Auth::studentScopeSql($r->user, 'bs.student_id', 'bs.batch_id') . ' ORDER BY u.name',
            [$r->int('id')],
        );
        return array_map(static fn($u) => Auth::publicUser($u) + ['joined_at' => $u['joined_at'], 'is_active' => (bool) $u['is_active']], $rows);
    }

    public static function addStudents(Request $r): array
    {
        $batchId = $r->int('id');
        $d = V::check($r->body(), ['student_ids' => 'required|array']);
        if (Auth::isScopedTeacher($r->user)) {
            // v1.5: a teacher's additions wait for the admin (teacher_requests).
            foreach ($d['student_ids'] as $sid) {
                TeacherRequestController::open($r->user, ['kind' => 'add_student', 'batch_id' => $batchId, 'student_id' => (int) $sid]);
            }
            return self::students($r);
        }
        Auth::assertCanManageBatch($r->user, $batchId, 'assign.students');
        foreach ($d['student_ids'] as $sid) {
            Db::exec(
                "INSERT IGNORE INTO batch_students (batch_id, student_id, joined_at)
                 SELECT ?, id, CURDATE() FROM users WHERE id = ? AND role = 'student'",
                [$batchId, (int) $sid],
            );
        }
        return self::students($r);
    }

    public static function removeStudent(Request $r): ?array
    {
        if (Auth::isScopedTeacher($r->user)) {
            // v1.5: removing a student waits for the admin.
            $id = TeacherRequestController::open($r->user, ['kind' => 'remove_student', 'batch_id' => $r->int('id'), 'student_id' => $r->int('studentId')]);
            return ['request_id' => $id, 'status' => 'pending', 'message' => 'Request sent. The admin will remove the student after approval.'];
        }
        Auth::assertCanManageBatch($r->user, $r->int('id'), 'assign.students');
        Db::exec('DELETE FROM batch_students WHERE batch_id = ? AND student_id = ?', [$r->int('id'), $r->int('studentId')]);
        return null;
    }

    // ---- subjects ---------------------------------------------------------
    public static function subjects(Request $r): array
    {
        $batchId = $r->int('id');
        Auth::assertBatchAccess($r->user, $batchId);
        return array_map([self::class, 'mapSubject'], Db::all(
            'SELECT s.*, t.name AS teacher_name, (SELECT COUNT(*) FROM chapters c WHERE c.subject_id = s.id) AS chapter_count
             FROM subjects s LEFT JOIN users t ON t.id = s.teacher_id WHERE s.batch_id = ? ORDER BY s.seq, s.name',
            [$batchId],
        ));
    }

    private const SUBJECT_RULES = ['name' => 'max:120', 'color_hex' => 'max:7', 'seq' => 'int', 'teacher_id' => 'int'];

    public static function createSubject(Request $r): array
    {
        $batchId = $r->int('id');
        Auth::assertCanManageBatch($r->user, $batchId);
        $d = self::validSubject($r, V::check($r->body(), ['name' => 'required|max:120'] + self::SUBJECT_RULES));
        $d['teacher_id'] ??= (int) $r->user['id']; // v1.5: every subject has a teacher
        $id = Db::insert('subjects', $d + ['batch_id' => $batchId]);
        return self::subject($id);
    }

    /** PATCH /subjects/{id} {name?, color_hex?, seq?, teacher_id?} — teacher_id is the subject's default teacher. */
    public static function updateSubject(Request $r): array
    {
        $id = $r->int('id');
        Auth::assertCanManageBatch($r->user, (int) (Db::value('SELECT batch_id FROM subjects WHERE id = ?', [$id]) ?? throw HttpError::notFound('Subject')));
        $d = self::validSubject($r, V::check($r->body(), self::SUBJECT_RULES));
        if ($d) Db::update('subjects', $id, $d);
        return self::subject($id);
    }

    public static function deleteSubject(Request $r): ?array
    {
        $id = $r->int('id');
        $batchId = Db::value('SELECT batch_id FROM subjects WHERE id = ?', [$id]);
        if ($batchId === null) return null;
        Auth::assertCanManageBatch($r->user, (int) $batchId);
        Db::exec('DELETE FROM subjects WHERE id = ?', [$id]);
        return null;
    }

    private static function validSubject(Request $r, array $d): array
    {
        if (array_key_exists('teacher_id', $d)) {
            if (!$d['teacher_id']) throw HttpError::validation(['teacher_id' => 'Every subject needs a teacher. Choose one.']);
            // v1.6: a co-admin choosing someone else as the teacher needs "assign.teachers"
            if (Auth::isCoAdmin($r->user) && (int) $d['teacher_id'] !== (int) $r->user['id']) Perms::require($r->user, 'assign.teachers');
            if (empty($r->user['is_admin']) && $d['teacher_id'] !== null && (int) $d['teacher_id'] !== (int) $r->user['id']) {
                throw HttpError::forbidden('Only the academy admin can choose another teacher for a subject.');
            }
            if ($d['teacher_id'] !== null && !Db::value(
                "SELECT 1 FROM users WHERE id = ? AND role IN ('teacher', 'admin') AND is_active = 1 AND approval_status = 'approved'", [$d['teacher_id']])) {
                throw HttpError::validation(['teacher_id' => 'Choose an active teacher.']);
            }
        }
        return $d;
    }

    private static function subject(int $id): array
    {
        return self::mapSubject(Db::one(
            'SELECT s.*, t.name AS teacher_name, (SELECT COUNT(*) FROM chapters c WHERE c.subject_id = s.id) AS chapter_count
             FROM subjects s LEFT JOIN users t ON t.id = s.teacher_id WHERE s.id = ?', [$id]) ?? throw HttpError::notFound('Subject'));
    }

    private static function mapSubject(array $s): array
    {
        return [
            'id' => (int) $s['id'], 'batch_id' => (int) $s['batch_id'], 'name' => $s['name'],
            'color_hex' => $s['color_hex'], 'seq' => (int) $s['seq'], 'chapter_count' => (int) $s['chapter_count'],
            'teacher_id' => isset($s['teacher_id']) ? (int) $s['teacher_id'] : null, 'teacher_name' => $s['teacher_name'] ?? null,
        ];
    }

    // ---- chapters ---------------------------------------------------------
    public static function chapters(Request $r): array
    {
        $subjectId = $r->int('id');
        $batchId = (int) (Db::value('SELECT batch_id FROM subjects WHERE id = ?', [$subjectId]) ?? throw HttpError::notFound('Subject'));
        Auth::assertBatchAccess($r->user, $batchId);
        $rows = Db::all(
            "SELECT c.*, (SELECT GROUP_CONCAT(t.name ORDER BY t.name SEPARATOR ',') FROM chapter_tags ct
                          JOIN topic_tags t ON t.id = ct.tag_id WHERE ct.chapter_id = c.id) AS tags,
               (SELECT COUNT(*) FROM materials m WHERE m.chapter_id = c.id AND m.is_archived = 0) AS material_count,
               (SELECT COUNT(*) FROM videos v WHERE v.chapter_id = c.id AND v.is_archived = 0) AS video_count
             FROM chapters c
             WHERE c.subject_id = ? ORDER BY c.seq, c.id",
            [$subjectId],
        );
        return array_map(static fn($c) => [
            'id' => (int) $c['id'], 'subject_id' => (int) $c['subject_id'], 'title' => $c['title'],
            'seq' => (int) $c['seq'], 'tags' => $c['tags'] ? explode(',', $c['tags']) : [],
            'material_count' => (int) $c['material_count'], 'video_count' => (int) $c['video_count'],
        ], $rows);
    }

    public static function createChapter(Request $r): array
    {
        $subjectId = $r->int('id');
        Auth::assertBatchAccess($r->user, (int) (Db::value('SELECT batch_id FROM subjects WHERE id = ?', [$subjectId]) ?? throw HttpError::notFound('Subject')));
        $d = V::check($r->body(), ['title' => 'required|max:190', 'seq' => 'int', 'tags' => 'array']);
        $tags = $d['tags'] ?? null;
        unset($d['tags']);
        $d['seq'] ??= (int) Db::value('SELECT COALESCE(MAX(seq), 0) + 1 FROM chapters WHERE subject_id = ?', [$subjectId]);
        $id = Db::insert('chapters', $d + ['subject_id' => $subjectId]);
        self::syncTags($id, $tags);
        return ['id' => $id, 'subject_id' => $subjectId, 'title' => $d['title'], 'seq' => $d['seq'], 'tags' => $tags ?? []];
    }

    public static function updateChapter(Request $r): array
    {
        $id = $r->int('id');
        self::assertChapterAccess($r, $id);
        $d = V::check($r->body(), ['title' => 'max:190', 'seq' => 'int', 'tags' => 'array']);
        $tags = $d['tags'] ?? null;
        unset($d['tags']);
        Db::update('chapters', $id, $d);
        self::syncTags($id, $tags);
        return Db::one('SELECT * FROM chapters WHERE id = ?', [$id]) ?? throw HttpError::notFound('Chapter');
    }

    public static function deleteChapter(Request $r): ?array
    {
        self::assertChapterAccess($r, $r->int('id'));
        Db::exec('DELETE FROM chapters WHERE id = ?', [$r->int('id')]);
        return null;
    }

    /** Everything for one chapter in lesson order: PDFs, videos, assignments, tests. */
    public static function chapterContent(Request $r): array
    {
        $id = $r->int('id');
        $batchId = (int) (Db::value('SELECT s.batch_id FROM chapters c JOIN subjects s ON s.id = c.subject_id WHERE c.id = ?', [$id])
            ?? throw HttpError::notFound('Chapter'));
        Auth::assertBatchAccess($r->user, $batchId);
        $published = $r->user['role'] === 'student' ? ' AND is_published = 1' : '';
        $live = $r->user['role'] === 'student' ? ' AND is_archived = 0' : ''; // v2.4
        return [
            'chapter' => Db::one('SELECT id, subject_id, title, seq FROM chapters WHERE id = ?', [$id]),
            'materials' => Db::all("SELECT id, kind, title, author, page_count, file_id FROM materials WHERE chapter_id = ?$live ORDER BY seq, id", [$id]),
            'videos' => Db::all("SELECT id, title, duration_sec, file_id, thumbnail_file_id FROM videos WHERE chapter_id = ?$live ORDER BY seq, id", [$id]),
            'assignments' => Db::all('SELECT id, title, due_at FROM assignments WHERE chapter_id = ? ORDER BY due_at DESC', [$id]),
            'tests' => Db::all("SELECT id, title, duration_min, available_from, available_until FROM tests WHERE chapter_id = ? $published ORDER BY id DESC", [$id]),
        ];
    }

    private static function assertChapterAccess(Request $r, int $id): void
    {
        $batchId = Db::value('SELECT s.batch_id FROM chapters c JOIN subjects s ON s.id = c.subject_id WHERE c.id = ?', [$id]);
        if ($batchId === null) throw HttpError::notFound('Chapter');
        Auth::assertBatchAccess($r->user, (int) $batchId);
    }

    private static function syncTags(int $chapterId, ?array $tags): void
    {
        if ($tags === null) return;
        Db::exec('DELETE FROM chapter_tags WHERE chapter_id = ?', [$chapterId]);
        foreach (array_unique(array_filter(array_map(fn($t) => mb_strtolower(trim((string) $t)), $tags))) as $tag) {
            Db::exec('INSERT IGNORE INTO topic_tags (name) VALUES (?)', [mb_substr($tag, 0, 80)]);
            $tid = Db::value('SELECT id FROM topic_tags WHERE name = ?', [mb_substr($tag, 0, 80)]);
            Db::exec('INSERT IGNORE INTO chapter_tags (chapter_id, tag_id) VALUES (?, ?)', [$chapterId, $tid]);
        }
    }

    private static function mapBatch(array $b): array
    {
        return [
            'id' => (int) $b['id'], 'name' => $b['name'], 'grade' => $b['grade'], 'time_slot' => $b['time_slot'],
            'days' => $b['days'], 'location_note' => $b['location_note'],
            'monthly_fee' => $b['monthly_fee'] !== null ? (float) $b['monthly_fee'] : null,
            'is_archived' => (bool) $b['is_archived'], 'student_count' => (int) ($b['student_count'] ?? 0),
            'is_course' => (bool) ($b['is_course'] ?? false),
        ];
    }
}
