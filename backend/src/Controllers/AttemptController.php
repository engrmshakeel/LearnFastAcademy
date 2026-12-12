<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Auth, Citations, Db, HttpError, Request};

/**
 * Test attempts. The timer is enforced on the SERVER (deadline_at) — the
 * client countdown is only a display. Answers autosave; late submits after
 * the deadline are graded on whatever was saved and flagged auto_submitted.
 */
final class AttemptController
{
    private const GRACE_SEC = 30; // network latency allowance

    public static function start(Request $r): array
    {
        $test = TestController::find($r->int('id'), (int) $r->user['id']);
        Auth::assertBatchAccess($r->user, (int) $test['batch_id']);
        $now = time();
        if (!$test['is_published']) throw HttpError::notFound('Test');
        if ($test['available_from'] && $now < strtotime($test['available_from'])) {
            throw new HttpError(403, 'test_not_open', 'This test opens at ' . date('d M, h:i A', strtotime($test['available_from'])) . '.');
        }
        $existing = Db::one('SELECT * FROM attempts WHERE test_id = ? AND student_id = ?', [$test['id'], $r->user['id']]);
        if ($existing && $existing['status'] === 'submitted') {
            throw new HttpError(409, 'already_attempted', 'You have already submitted this test.');
        }
        if (!$existing) {
            if ($test['available_until'] && $now > strtotime($test['available_until'])) {
                throw new HttpError(403, 'test_closed', 'This test is closed.');
            }
            $deadline = $now + 60 * (int) $test['duration_min'];
            if ($test['available_until']) $deadline = min($deadline, strtotime($test['available_until']));
            Db::insert('attempts', [
                'test_id' => $test['id'], 'student_id' => $r->user['id'],
                'started_at' => date('Y-m-d H:i:s', $now), 'deadline_at' => date('Y-m-d H:i:s', $deadline),
            ]);
            $existing = Db::one('SELECT * FROM attempts WHERE test_id = ? AND student_id = ?', [$test['id'], $r->user['id']]);
        } elseif ($now > strtotime($existing['deadline_at']) + self::GRACE_SEC) {
            // Came back after time ran out (app killed / offline) → grade what was saved.
            self::grade((int) $existing['id'], true);
            throw new HttpError(409, 'time_over', 'Time is over. Your saved answers were submitted automatically.');
        }

        $questions = TestController::loadQuestions((int) $test['id'], false);
        if ($test['shuffle_questions']) {
            mt_srand((int) $existing['id']); // stable order per attempt when resuming
            shuffle($questions);
            mt_srand();
        }
        $saved = Db::all('SELECT question_id, selected_index, answer_text, marked_review FROM attempt_answers WHERE attempt_id = ?', [$existing['id']]);
        return [
            'attempt_id' => (int) $existing['id'],
            'test' => TestController::map($test),
            'server_time' => date('c', $now),
            'deadline_at' => date('c', strtotime($existing['deadline_at'])),
            'remaining_sec' => max(0, strtotime($existing['deadline_at']) - $now),
            'questions' => $questions,
            'saved_answers' => array_map(fn($a) => [
                'question_id' => (int) $a['question_id'],
                'selected_index' => $a['selected_index'] !== null ? (int) $a['selected_index'] : null,
                'answer_text' => $a['answer_text'], 'marked_review' => (bool) $a['marked_review'],
            ], $saved),
        ];
    }

    /** Autosave. Body: {"answers":[{"question_id":1,"selected_index":2,"answer_text":null,"marked_review":false}]} */
    public static function saveAnswers(Request $r): array
    {
        $a = self::own($r);
        if ($a['status'] !== 'in_progress') throw new HttpError(409, 'already_submitted', 'This test was already submitted.');
        if (time() > strtotime($a['deadline_at']) + self::GRACE_SEC) {
            self::grade((int) $a['id'], true);
            throw new HttpError(409, 'time_over', 'Time is over. Your saved answers were submitted automatically.');
        }
        self::storeAnswers($a, (array) $r->input('answers', []));
        return ['saved' => true, 'remaining_sec' => max(0, strtotime($a['deadline_at']) - time())];
    }

    public static function submit(Request $r): array
    {
        $a = self::own($r);
        if ($a['status'] === 'submitted') return self::reviewPayload((int) $a['id'], $r->user);
        $late = time() > strtotime($a['deadline_at']) + self::GRACE_SEC;
        if (!$late) self::storeAnswers($a, (array) $r->input('answers', []));
        self::grade((int) $a['id'], $late || (bool) $r->input('auto', false));
        return self::reviewPayload((int) $a['id'], $r->user);
    }

    public static function review(Request $r): array
    {
        $a = Db::one('SELECT * FROM attempts WHERE id = ?', [$r->int('id')]) ?? throw HttpError::notFound('Attempt');
        if ($r->user['role'] === 'student' && (int) $a['student_id'] !== (int) $r->user['id']) throw HttpError::forbidden();
        if ($r->user['role'] === 'teacher') Auth::assertStudentVisible($r->user, (int) $a['student_id']);
        if ($a['status'] !== 'submitted') throw new HttpError(409, 'not_submitted', 'This attempt is still in progress.');
        return self::reviewPayload((int) $a['id'], $r->user);
    }

    // ---------------------------------------------------------------------
    private static function storeAnswers(array $attempt, array $answers): void
    {
        $valid = array_flip(array_map('intval', array_column(
            Db::all('SELECT id FROM questions WHERE test_id = ?', [$attempt['test_id']]), 'id')));
        Db::tx(static function () use ($answers, $attempt, $valid) {
            foreach ($answers as $ans) {
                $qid = (int) ($ans['question_id'] ?? 0);
                if (!isset($valid[$qid])) continue;
                Db::exec(
                    'REPLACE INTO attempt_answers (attempt_id, question_id, selected_index, answer_text, marked_review) VALUES (?, ?, ?, ?, ?)',
                    [$attempt['id'], $qid,
                     isset($ans['selected_index']) ? (int) $ans['selected_index'] : null,
                     isset($ans['answer_text']) ? mb_substr(trim((string) $ans['answer_text']), 0, 255) : null,
                     !empty($ans['marked_review']) ? 1 : 0],
                );
            }
        });
    }

    /** Score, negative marking, XP and rank recomputation. */
    public static function grade(int $attemptId, bool $auto): void
    {
        Db::tx(static function () use ($attemptId, $auto) {
            $a = Db::one('SELECT * FROM attempts WHERE id = ? FOR UPDATE', [$attemptId]);
            if ($a['status'] === 'submitted') return;
            $test = Db::one('SELECT * FROM tests WHERE id = ?', [$a['test_id']]);
            $questions = Db::all('SELECT * FROM questions WHERE test_id = ?', [$a['test_id']]);
            $answers = [];
            foreach (Db::all('SELECT * FROM attempt_answers WHERE attempt_id = ?', [$attemptId]) as $x) $answers[(int) $x['question_id']] = $x;

            $score = 0.0; $max = 0.0; $correct = 0; $wrong = 0; $skipped = 0;
            foreach ($questions as $q) {
                $max += (float) $q['marks'];
                $ans = $answers[(int) $q['id']] ?? null;
                $answered = $ans && ($q['qtype'] === 'mcq' ? $ans['selected_index'] !== null : trim((string) $ans['answer_text']) !== '');
                if (!$answered) {
                    $skipped++;
                    Db::exec('INSERT IGNORE INTO attempt_answers (attempt_id, question_id) VALUES (?, ?)', [$attemptId, $q['id']]);
                    continue;
                }
                $isCorrect = $q['qtype'] === 'mcq'
                    ? (int) $ans['selected_index'] === (int) $q['correct_index']
                    : self::shortMatches((string) $ans['answer_text'], (string) $q['correct_text']);
                $awarded = $isCorrect ? (float) $q['marks'] : ($test['negative_marking'] && $q['qtype'] === 'mcq' ? -(float) $test['negative_marks'] : 0.0);
                $isCorrect ? $correct++ : $wrong++;
                $score += $awarded;
                Db::exec(
                    'UPDATE attempt_answers SET is_correct = ?, marks_awarded = ? WHERE attempt_id = ? AND question_id = ?',
                    [$isCorrect ? 1 : 0, $awarded, $attemptId, $q['id']],
                );
            }
            $score = max(0.0, $score);
            $percent = $max > 0 ? round(100 * $score / $max, 2) : 0.0;
            $passed = $percent >= (float) $test['pass_percent'];
            // XP: 1 per percent, +10 for passing, +15 for ≥90 %, +5 for no skips
            $xp = (int) round($percent) + ($passed ? 10 : 0) + ($percent >= 90 ? 15 : 0) + ($skipped === 0 && $questions ? 5 : 0);
            $submittedAt = min(time(), strtotime($a['deadline_at']));
            Db::exec(
                "UPDATE attempts SET status = 'submitted', submitted_at = ?, time_taken_sec = ?, score = ?, max_score = ?,
                   correct_count = ?, wrong_count = ?, skipped_count = ?, percent = ?, passed = ?, xp = ?, auto_submitted = ?
                 WHERE id = ?",
                [date('Y-m-d H:i:s', $submittedAt), max(0, $submittedAt - strtotime($a['started_at'])), $score, $max,
                 $correct, $wrong, $skipped, $percent, $passed ? 1 : 0, $xp, $auto ? 1 : 0, $attemptId],
            );
            // Dense ranking by score desc, then faster time.
            $rank = 0; $prev = null;
            foreach (Db::all("SELECT id, score, time_taken_sec FROM attempts WHERE test_id = ? AND status = 'submitted' ORDER BY score DESC, time_taken_sec ASC", [$a['test_id']]) as $row) {
                $key = $row['score'] . '|' . $row['time_taken_sec'];
                if ($key !== $prev) { $rank++; $prev = $key; }
                Db::exec('UPDATE attempts SET rank_in_test = ? WHERE id = ?', [$rank, $row['id']]);
            }
        });
    }

    private static function shortMatches(string $given, string $accepted): bool
    {
        $norm = fn(string $s) => preg_replace('/\s+/', ' ', mb_strtolower(trim($s)));
        foreach (explode('|', $accepted) as $opt) {
            if ($norm($opt) !== '' && $norm($opt) === $norm($given)) return true;
        }
        return false;
    }

    private static function own(Request $r): array
    {
        $a = Db::one('SELECT * FROM attempts WHERE id = ? AND student_id = ?', [$r->int('id'), $r->user['id']]);
        return $a ?? throw HttpError::notFound('Attempt');
    }

    public static function summary(array $a): array
    {
        return [
            'attempt_id' => (int) $a['id'], 'test_id' => (int) $a['test_id'], 'student_id' => (int) $a['student_id'],
            'started_at' => $a['started_at'], 'submitted_at' => $a['submitted_at'],
            'time_taken_sec' => (int) $a['time_taken_sec'], 'score' => (float) $a['score'], 'max_score' => (float) $a['max_score'],
            'percent' => (float) $a['percent'], 'passed' => (bool) $a['passed'], 'xp' => (int) $a['xp'],
            'correct' => (int) $a['correct_count'], 'wrong' => (int) $a['wrong_count'], 'skipped' => (int) $a['skipped_count'],
            'rank_in_test' => $a['rank_in_test'] !== null ? (int) $a['rank_in_test'] : null,
            'auto_submitted' => (bool) $a['auto_submitted'],
        ];
    }

    /** Per-question review: student answer vs correct answer + explanation + PDF citation. */
    private static function reviewPayload(int $attemptId, array $viewer): array
    {
        $a = Db::one('SELECT * FROM attempts WHERE id = ?', [$attemptId]);
        $test = TestController::find((int) $a['test_id'], (int) $a['student_id']);
        $reveal = $viewer['role'] === 'teacher' || $test['show_answers_after'];
        $qs = Db::all(
            'SELECT q.*, aa.selected_index, aa.answer_text, aa.is_correct, aa.marks_awarded, aa.marked_review
             FROM questions q LEFT JOIN attempt_answers aa ON aa.question_id = q.id AND aa.attempt_id = ?
             WHERE q.test_id = ? ORDER BY q.seq, q.id',
            [$attemptId, $a['test_id']],
        );
        $cites = $reveal ? Citations::forOwners('question', array_column($qs, 'id')) : [];
        $totalInTest = (int) Db::value("SELECT COUNT(*) FROM attempts WHERE test_id = ? AND status = 'submitted'", [$a['test_id']]);
        return self::summary($a) + [
            'test' => TestController::map($test),
            'participants' => $totalInTest,
            'answers_revealed' => $reveal,
            'questions' => array_map(static fn($q) => [
                'id' => (int) $q['id'], 'qtype' => $q['qtype'], 'body' => $q['body'],
                'options' => $q['options_json'] ? json_decode($q['options_json'], true) : [],
                'marks' => (float) $q['marks'], 'topic_tag' => $q['topic_tag'],
                'selected_index' => $q['selected_index'] !== null ? (int) $q['selected_index'] : null,
                'answer_text' => $q['answer_text'],
                'is_correct' => $q['is_correct'] !== null ? (bool) $q['is_correct'] : null,
                'marks_awarded' => (float) ($q['marks_awarded'] ?? 0),
                'correct_index' => $reveal && $q['correct_index'] !== null ? (int) $q['correct_index'] : null,
                'correct_text' => $reveal ? $q['correct_text'] : null,
                'explanation' => $reveal ? $q['explanation'] : null,
                'citations' => $cites[(int) $q['id']] ?? [],
            ], $qs),
        ];
    }
}
