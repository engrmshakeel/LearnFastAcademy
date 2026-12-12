<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Auth, Citations, Db, HttpError, QuestionParser, Request, Response, V};

final class ImportExportController
{
    /**
     * Bulk import MCQs/short questions into a test.
     * Body: {"format":"csv"|"json","content":"<file text>","mode":"append"|"replace","dry_run":true}
     * dry_run (or any row error) → nothing is written; returns a validation preview.
     */
    public static function import(Request $r): array
    {
        Auth::guardRow($r->user, 'tests', $r->int('id'));
        $test = TestController::find($r->int('id'), 0);
        $d = V::check($r->body(), [
            'format' => 'required|in:csv,json', 'content' => 'required|max:5000000',
            'mode' => 'in:append,replace', 'dry_run' => 'bool',
        ]);
        $parsed = QuestionParser::parse($d['format'], $d['content']);
        $preview = [
            'valid_count' => count($parsed['questions']),
            'error_count' => count($parsed['errors']),
            'errors' => array_slice($parsed['errors'], 0, 200),
            'preview' => array_slice(array_map(fn($q) => [
                'qtype' => $q['qtype'], 'body' => mb_substr($q['body'], 0, 140),
                'options' => $q['options'] ?? [], 'correct_index' => $q['correct_index'],
                'correct_text' => $q['correct_text'], 'marks' => $q['marks'],
            ], $parsed['questions']), 0, 20),
            'imported' => 0,
        ];
        if (!empty($d['dry_run']) || $parsed['errors']) return $preview;
        if ($test['attempt_count'] > 0 && ($d['mode'] ?? 'append') === 'replace') {
            throw new HttpError(409, 'has_attempts', 'Students have already attempted this test; use "append" instead of "replace".');
        }
        Db::tx(static function () use ($test, $parsed, $d) {
            if (($d['mode'] ?? 'append') === 'replace') {
                foreach (Db::all('SELECT id FROM questions WHERE test_id = ?', [$test['id']]) as $q) Citations::deleteFor('question', (int) $q['id']);
                Db::exec('DELETE FROM questions WHERE test_id = ?', [$test['id']]);
            }
            foreach ($parsed['questions'] as $q) {
                $q['chapter_id'] = $test['chapter_id'];
                TestController::insertQuestion((int) $test['id'], $q);
            }
        });
        $preview['imported'] = count($parsed['questions']);
        return $preview;
    }

    /** ?format=csv|json&answers=1 — answer key included only when answers=1. */
    public static function exportQuestions(Request $r): ?array
    {
        Auth::guardRow($r->user, 'tests', $r->int('id'));
        $test = TestController::find($r->int('id'), 0);
        $withAnswers = ($r->query['answers'] ?? '1') === '1';
        $qs = TestController::loadQuestions((int) $test['id'], true);
        $fmt = $r->query['format'] ?? 'csv';
        $slug = preg_replace('/[^a-z0-9]+/i', '-', $test['title']);
        if ($fmt === 'json') {
            header('Content-Disposition: attachment; filename="' . $slug . '.json"');
            return ['test' => ['title' => $test['title'], 'duration_min' => (int) $test['duration_min']],
                'questions' => array_map(fn($q) => [
                    'type' => $q['qtype'], 'question' => $q['body'], 'options' => $q['options'],
                    'correct' => $withAnswers ? ($q['qtype'] === 'mcq' ? chr(65 + (int) $q['correct_index']) : $q['correct_text']) : null,
                    'marks' => $q['marks'], 'explanation' => $withAnswers ? $q['explanation'] : null, 'topic' => $q['topic_tag'],
                    'citation' => $q['citations'][0] ?? null,
                ], $qs)];
        }
        $rows = array_map(static function ($q) use ($withAnswers) {
            $o = array_pad($q['options'], 5, '');
            $c = $q['citations'][0] ?? null;
            return [$q['qtype'], $q['body'], $o[0], $o[1], $o[2], $o[3], $o[4],
                $withAnswers ? ($q['qtype'] === 'mcq' ? chr(65 + (int) $q['correct_index']) : $q['correct_text']) : '',
                $q['marks'], $withAnswers ? (string) $q['explanation'] : '', (string) $q['topic_tag'],
                $c['book_title'] ?? '', $c['page'] ?? ''];
        }, $qs);
        Response::csv("$slug.csv",
            ['type', 'question', 'option_a', 'option_b', 'option_c', 'option_d', 'option_e', 'correct', 'marks', 'explanation', 'topic', 'book_title', 'page'],
            $rows);
        return null;
    }

    public static function exportResults(Request $r): ?array
    {
        Auth::guardRow($r->user, 'tests', $r->int('id'));
        $test = TestController::find($r->int('id'), 0);
        $rows = Db::all(
            "SELECT u.roll_no, u.name, a.score, a.max_score, a.percent, a.correct_count, a.wrong_count, a.skipped_count,
                    a.time_taken_sec, a.rank_in_test, a.passed, a.submitted_at, a.auto_submitted
             FROM attempts a JOIN users u ON u.id = a.student_id
             WHERE a.test_id = ? AND a.status = 'submitted' AND " . Auth::studentScopeSql($r->user, 'a.student_id', (string) (int) $test['batch_id']) . ' ORDER BY a.rank_in_test',
            [$test['id']],
        );
        Response::csv(
            preg_replace('/[^a-z0-9]+/i', '-', $test['title']) . '-results.csv',
            ['rank', 'roll_no', 'name', 'score', 'max_score', 'percent', 'correct', 'wrong', 'skipped', 'time_taken_min', 'result', 'submitted_at', 'auto_submitted'],
            array_map(fn($x) => [$x['rank_in_test'], $x['roll_no'], $x['name'], $x['score'], $x['max_score'], $x['percent'],
                $x['correct_count'], $x['wrong_count'], $x['skipped_count'], round($x['time_taken_sec'] / 60, 1),
                $x['passed'] ? 'PASS' : 'FAIL', $x['submitted_at'], $x['auto_submitted'] ? 'yes' : 'no'], $rows),
        );
        return null;
    }
}
