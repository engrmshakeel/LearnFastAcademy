<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Auth, Db, HttpError, Request};

final class StatsController
{
    private static function studentId(Request $r): int
    {
        $id = $r->int('id');
        if ($r->user['role'] === 'student' && $id !== (int) $r->user['id']) throw HttpError::forbidden('You can only view your own scoreboard.');
        if ($r->user['role'] === 'teacher') Auth::assertStudentVisible($r->user, $id);
        return $id;
    }

    /** Overall average, XP, accuracy, pass/fail, rank trend. */
    public static function scoreboard(Request $r): array
    {
        $sid = self::studentId($r);
        $agg = Db::one(
            "SELECT COUNT(*) AS tests_taken, ROUND(AVG(percent),2) AS avg_percent, COALESCE(SUM(xp),0) AS total_xp,
                    SUM(passed) AS passed, SUM(1 - passed) AS failed, SUM(correct_count) AS correct, SUM(wrong_count) AS wrong,
                    MAX(percent) AS best_percent
             FROM attempts WHERE student_id = ? AND status = 'submitted'",
            [$sid],
        );
        $trend = Db::all(
            "SELECT a.submitted_at, a.rank_in_test, a.percent, t.title,
               (SELECT COUNT(*) FROM attempts z WHERE z.test_id = a.test_id AND z.status = 'submitted') AS participants
             FROM attempts a JOIN tests t ON t.id = a.test_id
             WHERE a.student_id = ? AND a.status = 'submitted' ORDER BY a.submitted_at DESC LIMIT 12",
            [$sid],
        );
        // Current rank by XP within each batch the student belongs to
        $ranks = [];
        foreach (Db::all('SELECT b.id, b.name FROM batch_students bs JOIN batches b ON b.id = bs.batch_id WHERE bs.student_id = ?', [$sid]) as $b) {
            $board = self::ranked((int) $b['id'], null, null, 'points');
            foreach ($board as $row) {
                if ($row['student_id'] === $sid) $ranks[] = ['batch_id' => (int) $b['id'], 'batch_name' => $b['name'], 'rank' => $row['rank'], 'of' => count($board)];
            }
        }
        $c = (int) $agg['correct']; $w = (int) $agg['wrong'];
        return [
            'student_id' => $sid,
            'tests_taken' => (int) $agg['tests_taken'],
            'avg_percent' => $agg['avg_percent'] !== null ? (float) $agg['avg_percent'] : null,
            'best_percent' => $agg['best_percent'] !== null ? (float) $agg['best_percent'] : null,
            'total_xp' => (int) $agg['total_xp'],
            'accuracy' => $c + $w > 0 ? round(100 * $c / ($c + $w), 1) : null,
            'passed' => (int) $agg['passed'], 'failed' => (int) $agg['failed'],
            'batch_ranks' => $ranks,
            'rank_trend' => array_reverse(array_map(fn($t) => [
                'date' => $t['submitted_at'], 'test_title' => $t['title'], 'rank' => (int) $t['rank_in_test'],
                'participants' => (int) $t['participants'], 'percent' => (float) $t['percent'],
            ], $trend)),
        ];
    }

    public static function history(Request $r): array
    {
        $sid = self::studentId($r);
        $rows = Db::all(
            "SELECT a.*, t.title, t.batch_id, s.name AS subject_name
             FROM attempts a JOIN tests t ON t.id = a.test_id LEFT JOIN subjects s ON s.id = t.subject_id
             WHERE a.student_id = ? AND a.status = 'submitted' ORDER BY a.submitted_at DESC",
            [$sid],
        );
        return array_map(fn($a) => AttemptController::summary($a) + ['test_title' => $a['title'], 'subject_name' => $a['subject_name']], $rows);
    }

    /** Student improvement dashboard: progression, subject/chapter accuracy, weak topics with study links. */
    public static function improvement(Request $r): array
    {
        $sid = self::studentId($r);
        $progression = Db::all(
            "SELECT DATE(a.submitted_at) AS date, a.percent, t.title, s.name AS subject
             FROM attempts a JOIN tests t ON t.id = a.test_id LEFT JOIN subjects s ON s.id = t.subject_id
             WHERE a.student_id = ? AND a.status = 'submitted' ORDER BY a.submitted_at",
            [$sid],
        );
        $bySubject = Db::all(
            "SELECT s.id AS subject_id, s.name AS subject, COUNT(*) AS answered, SUM(aa.is_correct) AS correct
             FROM attempt_answers aa JOIN attempts a ON a.id = aa.attempt_id AND a.status = 'submitted'
             JOIN tests t ON t.id = a.test_id JOIN subjects s ON s.id = t.subject_id
             WHERE a.student_id = ? AND aa.is_correct IS NOT NULL GROUP BY s.id, s.name ORDER BY s.name",
            [$sid],
        );
        $byChapter = Db::all(
            "SELECT c.id AS chapter_id, c.title AS chapter, s.name AS subject, COUNT(*) AS answered, SUM(aa.is_correct) AS correct
             FROM attempt_answers aa JOIN attempts a ON a.id = aa.attempt_id AND a.status = 'submitted'
             JOIN questions q ON q.id = aa.question_id JOIN tests t ON t.id = a.test_id
             JOIN chapters c ON c.id = COALESCE(q.chapter_id, t.chapter_id) JOIN subjects s ON s.id = c.subject_id
             WHERE a.student_id = ? AND aa.is_correct IS NOT NULL GROUP BY c.id, c.title, s.name",
            [$sid],
        );
        $pct = fn($row) => $row['answered'] > 0 ? round(100 * $row['correct'] / $row['answered'], 1) : 0.0;
        $weak = array_values(array_filter($byChapter, fn($c) => $c['answered'] >= 3 && $pct($c) < 60));
        usort($weak, fn($a, $b) => $pct($a) <=> $pct($b));
        $suggestions = [];
        foreach (array_slice($weak, 0, 5) as $c) {
            $cid = (int) $c['chapter_id'];
            $suggestions[] = [
                'chapter_id' => $cid, 'chapter' => $c['chapter'], 'subject' => $c['subject'], 'accuracy' => $pct($c),
                'materials' => Db::all('SELECT id, title, file_id FROM materials WHERE chapter_id = ? AND is_archived = 0 ORDER BY seq LIMIT 3', [$cid]),
                'videos' => Db::all('SELECT id, title FROM videos WHERE chapter_id = ? AND is_archived = 0 ORDER BY seq LIMIT 3', [$cid]),
                // exact book pages the student got wrong
                'citations' => Db::all(
                    "SELECT DISTINCT ci.material_id, ci.book_title, ci.page, ci.chapter_label
                     FROM attempt_answers aa JOIN attempts a ON a.id = aa.attempt_id
                     JOIN questions q ON q.id = aa.question_id JOIN tests t ON t.id = q.test_id
                     JOIN citations ci ON ci.owner_type = 'question' AND ci.owner_id = q.id
                     WHERE a.student_id = ? AND aa.is_correct = 0 AND COALESCE(q.chapter_id, t.chapter_id) = ? LIMIT 5",
                    [$sid, $cid],
                ),
                'topics' => array_column(Db::all(
                    "SELECT q.topic_tag, COUNT(*) n FROM attempt_answers aa JOIN attempts a ON a.id = aa.attempt_id
                     JOIN questions q ON q.id = aa.question_id JOIN tests t ON t.id = q.test_id
                     WHERE a.student_id = ? AND aa.is_correct = 0 AND q.topic_tag IS NOT NULL AND COALESCE(q.chapter_id, t.chapter_id) = ?
                     GROUP BY q.topic_tag ORDER BY n DESC LIMIT 3",
                    [$sid, $cid],
                ), 'topic_tag'),
            ];
        }
        return [
            'progression' => array_map(fn($p) => ['date' => $p['date'], 'percent' => (float) $p['percent'], 'test_title' => $p['title'], 'subject' => $p['subject']], $progression),
            'subjects' => array_map(fn($s) => ['subject_id' => (int) $s['subject_id'], 'subject' => $s['subject'], 'answered' => (int) $s['answered'], 'accuracy' => $pct($s)], $bySubject),
            'chapters' => array_map(fn($c) => ['chapter_id' => (int) $c['chapter_id'], 'chapter' => $c['chapter'], 'subject' => $c['subject'], 'answered' => (int) $c['answered'], 'accuracy' => $pct($c)], $byChapter),
            'weak_topics' => $suggestions,
        ];
    }

    /** ?scope=batch|subject|test&batch_id=&subject_id=&test_id=&metric=points|score|accuracy */
    public static function leaderboard(Request $r): array
    {
        $scope = $r->query['scope'] ?? 'batch';
        $metric = $r->query['metric'] ?? 'points';
        $testId = $r->queryInt('test_id');
        $subjectId = $r->queryInt('subject_id');
        $batchId = $r->queryInt('batch_id');
        if ($scope === 'test') {
            $testId ?? throw HttpError::validation(['test_id' => 'Choose a test.']);
            $batchId = (int) Db::value('SELECT batch_id FROM tests WHERE id = ?', [$testId]);
        } elseif ($scope === 'subject') {
            $subjectId ?? throw HttpError::validation(['subject_id' => 'Choose a subject.']);
            $batchId = (int) Db::value('SELECT batch_id FROM subjects WHERE id = ?', [$subjectId]);
        }
        if (!$batchId) {
            $ids = Auth::batchIds($r->user);
            $batchId = $ids[0] ?? throw HttpError::notFound('Batch');
        }
        Auth::assertBatchAccess($r->user, $batchId);
        $rows = self::ranked($batchId, $scope === 'subject' ? $subjectId : null, $scope === 'test' ? $testId : null, $metric);
        $me = (int) $r->user['id'];
        $isTeacher = $r->user['role'] === 'teacher';
        if (Auth::isScopedTeacher($r->user)) { // only the teacher's own students (ranks stay class-wide)
            $mine = array_map('intval', array_column(Db::all('SELECT bs.student_id FROM batch_students bs WHERE bs.batch_id = ? AND '
                . Auth::studentScopeSql($r->user, 'bs.student_id', 'bs.batch_id'), [$batchId]), 'student_id'));
            $rows = array_values(array_filter($rows, static fn ($x) => in_array($x['student_id'], $mine, true)));
        }
        return [
            'scope' => $scope, 'metric' => $metric, 'batch_id' => $batchId,
            'entries' => array_map(static function ($x) use ($me, $isTeacher) {
                $display = ($isTeacher || $x['show_full_name'] || $x['student_id'] === $me)
                    ? $x['name'] : ($x['handle'] ?: ('Roll #' . ($x['roll_no'] ?: $x['student_id'])));
                unset($x['name'], $x['handle'], $x['show_full_name'], $x['roll_no']);
                return $x + ['display_name' => $display, 'is_me' => $x['student_id'] === $me];
            }, $rows),
        ];
    }

    public static function ranked(int $batchId, ?int $subjectId, ?int $testId, string $metric): array
    {
        $cond = 't.batch_id = ?';
        $p = [$batchId];
        if ($subjectId) { $cond .= ' AND t.subject_id = ?'; $p[] = $subjectId; }
        if ($testId) { $cond .= ' AND t.id = ?'; $p[] = $testId; }
        $order = match ($metric) {
            'score' => 'avg_percent DESC, points DESC',
            'accuracy' => 'accuracy DESC, points DESC',
            default => 'points DESC, avg_percent DESC',
        };
        $rows = Db::all(
            "SELECT u.id AS student_id, u.name, u.handle, u.roll_no, u.show_full_name,
                    COALESCE(SUM(a.xp),0) AS points, ROUND(AVG(a.percent),2) AS avg_percent,
                    ROUND(100 * SUM(a.correct_count) / NULLIF(SUM(a.correct_count + a.wrong_count),0),1) AS accuracy,
                    COUNT(a.id) AS tests_taken
             FROM batch_students bs JOIN users u ON u.id = bs.student_id AND u.is_active = 1
             LEFT JOIN attempts a ON a.student_id = u.id AND a.status = 'submitted'
                  AND a.test_id IN (SELECT t.id FROM tests t WHERE $cond)
             WHERE bs.batch_id = ?
             GROUP BY u.id, u.name, u.handle, u.roll_no, u.show_full_name HAVING COUNT(a.id) > 0 ORDER BY $order",
            array_merge($p, [$batchId]),
        );
        $rank = 0; $prev = null; $i = 0;
        $out = [];
        foreach ($rows as $x) {
            $i++;
            $key = $metric === 'accuracy' ? $x['accuracy'] : ($metric === 'score' ? $x['avg_percent'] : $x['points']);
            if ($key !== $prev) { $rank = $i; $prev = $key; } // competition ranking (1,2,2,4)
            $out[] = [
                'rank' => $rank, 'student_id' => (int) $x['student_id'], 'name' => $x['name'], 'handle' => $x['handle'],
                'roll_no' => $x['roll_no'], 'show_full_name' => (bool) $x['show_full_name'],
                'points' => (int) $x['points'], 'avg_percent' => (float) $x['avg_percent'],
                'accuracy' => $x['accuracy'] !== null ? (float) $x['accuracy'] : null, 'tests_taken' => (int) $x['tests_taken'],
            ];
        }
        return $out;
    }

    /** Teacher dashboard: struggling students, most-missed MCQs, low-scoring chapters. */
    public static function insights(Request $r): array
    {
        $batchId = $r->int('id');
        Auth::assertBatchAccess($r->user, $batchId);
        $students = Db::all(
            "SELECT u.id, u.name, u.roll_no, COUNT(a.id) AS tests, ROUND(AVG(a.percent),1) AS avg_percent,
                    SUBSTRING_INDEX(GROUP_CONCAT(a.percent ORDER BY a.submitted_at DESC), ',', 3) AS last3
             FROM batch_students bs JOIN users u ON u.id = bs.student_id
             LEFT JOIN attempts a ON a.student_id = u.id AND a.status = 'submitted'
                  AND a.test_id IN (SELECT id FROM tests WHERE batch_id = ?)
             WHERE bs.batch_id = ? AND " . Auth::studentScopeSql($r->user, 'bs.student_id', 'bs.batch_id') . "
             GROUP BY u.id, u.name, u.roll_no ORDER BY avg_percent",
            [$batchId, $batchId],
        );
        $struggling = [];
        foreach ($students as $s) {
            $last = $s['last3'] ? array_map('floatval', explode(',', $s['last3'])) : [];
            $declining = count($last) === 3 && $last[0] < $last[1] && $last[1] < $last[2];
            if ($s['tests'] > 0 && ((float) $s['avg_percent'] < 50 || $declining)) {
                $struggling[] = ['student_id' => (int) $s['id'], 'name' => $s['name'], 'roll_no' => $s['roll_no'],
                    'avg_percent' => (float) $s['avg_percent'], 'declining' => $declining, 'recent' => array_reverse($last)];
            }
        }
        $missed = Db::all(
            "SELECT q.id, q.body, t.title AS test_title, COUNT(*) AS answered, SUM(aa.is_correct = 0) AS wrong
             FROM attempt_answers aa JOIN questions q ON q.id = aa.question_id JOIN tests t ON t.id = q.test_id
             JOIN attempts a ON a.id = aa.attempt_id AND a.status = 'submitted'
             WHERE t.batch_id = ? AND aa.is_correct IS NOT NULL
             GROUP BY q.id, q.body, t.title HAVING COUNT(*) >= 2 ORDER BY SUM(aa.is_correct = 0) / COUNT(*) DESC, SUM(aa.is_correct = 0) DESC LIMIT 10",
            [$batchId],
        );
        $chapters = Db::all(
            "SELECT c.id, c.title, s.name AS subject, COUNT(*) AS answered, ROUND(100 * SUM(aa.is_correct) / COUNT(*),1) AS accuracy
             FROM attempt_answers aa JOIN attempts a ON a.id = aa.attempt_id AND a.status = 'submitted'
             JOIN questions q ON q.id = aa.question_id JOIN tests t ON t.id = q.test_id
             JOIN chapters c ON c.id = COALESCE(q.chapter_id, t.chapter_id) JOIN subjects s ON s.id = c.subject_id
             WHERE t.batch_id = ? AND aa.is_correct IS NOT NULL GROUP BY c.id, c.title, s.name ORDER BY accuracy LIMIT 10",
            [$batchId],
        );
        $overview = Db::one(
            "SELECT COUNT(DISTINCT a.student_id) AS active_students, COUNT(*) AS attempts, ROUND(AVG(a.percent),1) AS avg_percent,
                    ROUND(100 * SUM(a.passed) / NULLIF(COUNT(*),0),1) AS pass_rate
             FROM attempts a JOIN tests t ON t.id = a.test_id WHERE t.batch_id = ? AND a.status = 'submitted'",
            [$batchId],
        );
        return [
            'overview' => array_map(fn($v) => $v === null ? null : (float) $v, $overview),
            'student_averages' => array_map(fn($s) => ['student_id' => (int) $s['id'], 'name' => $s['name'], 'tests' => (int) $s['tests'],
                'avg_percent' => $s['avg_percent'] !== null ? (float) $s['avg_percent'] : null], $students),
            'struggling_students' => $struggling,
            'most_missed_questions' => array_map(fn($m) => ['question_id' => (int) $m['id'], 'body' => mb_substr($m['body'], 0, 200),
                'test_title' => $m['test_title'], 'answered' => (int) $m['answered'], 'wrong' => (int) $m['wrong'],
                'wrong_rate' => round(100 * $m['wrong'] / $m['answered'], 1)], $missed),
            'low_scoring_chapters' => array_map(fn($c) => ['chapter_id' => (int) $c['id'], 'chapter' => $c['title'], 'subject' => $c['subject'],
                'answered' => (int) $c['answered'], 'accuracy' => (float) $c['accuracy']], $chapters),
        ];
    }
}
