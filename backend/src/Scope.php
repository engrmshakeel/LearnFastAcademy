<?php
declare(strict_types=1);

namespace LFA;

/** Builds the WHERE clause that limits list queries to batches the user may see. */
final class Scope
{
    /** @return array{0:string,1:array} */
    public static function where(Request $req, string $alias): array
    {
        $user = $req->user;
        $where = [];
        $params = [];
        $batchId = $req->queryInt('batch_id');
        if ($batchId !== null) {
            Auth::assertBatchAccess($user, $batchId);
            $where[] = "$alias.batch_id = ?";
            $params[] = $batchId;
        } elseif ($user['role'] === 'student' || Auth::isScopedTeacher($user)) {
            $ids = Auth::batchIds($user) ?: [0];
            $where[] = "$alias.batch_id IN (" . implode(',', $ids) . ')';
        }
        foreach (['subject_id', 'chapter_id'] as $col) {
            $v = $req->queryInt($col);
            if ($v !== null) { $where[] = "$alias.$col = ?"; $params[] = $v; }
        }
        return [$where ? 'WHERE ' . implode(' AND ', $where) : '', $params];
    }

    /** Validate that subject/chapter ids belong to the batch. */
    public static function assertHierarchy(int $batchId, ?int $subjectId, ?int $chapterId): void
    {
        if ($subjectId && !Db::value('SELECT 1 FROM subjects WHERE id = ? AND batch_id = ?', [$subjectId, $batchId])) {
            throw HttpError::validation(['subject_id' => 'Subject does not belong to this batch.']);
        }
        if ($chapterId) {
            $sid = Db::value('SELECT subject_id FROM chapters WHERE id = ?', [$chapterId]);
            if (!$sid || ($subjectId && (int) $sid !== $subjectId)) {
                throw HttpError::validation(['chapter_id' => 'Chapter does not belong to this subject.']);
            }
        }
    }

    public static function page(Request $req): array
    {
        $limit = min(100, max(1, (int) ($req->query['limit'] ?? 50)));
        $offset = max(0, (int) ($req->query['offset'] ?? 0));
        return [$limit, $offset];
    }
}
