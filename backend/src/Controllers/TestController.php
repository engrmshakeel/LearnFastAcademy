<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Auth, Citations, Db, HttpError, QuestionParser, Request, Scope, V};

final class TestController
{
    private const RULES = [
        'batch_id' => 'required|int', 'subject_id' => 'int', 'chapter_id' => 'int',
        'title' => 'required|max:190', 'instructions' => 'max:5000', 'duration_min' => 'int',
        'negative_marking' => 'bool', 'negative_marks' => 'num', 'pass_percent' => 'num',
        'available_from' => 'datetime', 'available_until' => 'datetime', 'shuffle_questions' => 'bool',
        'is_published' => 'bool', 'show_answers_after' => 'bool',
    ];

    public static function index(Request $r): array
    {
        [$where, $p] = Scope::where($r, 't');
        $isStudent = $r->user['role'] === 'student';
        if ($isStudent) $where .= ($where ? ' AND' : 'WHERE') . ' t.is_published = 1';
        $rows = Db::all(
            "SELECT t.*, s.name AS subject_name, c.title AS chapter_title,
               (SELECT COUNT(*) FROM questions q WHERE q.test_id = t.id) AS question_count,
               (SELECT COALESCE(SUM(q.marks),0) FROM questions q WHERE q.test_id = t.id) AS total_marks,
               (SELECT COUNT(*) FROM attempts x WHERE x.test_id = t.id AND x.status = 'submitted') AS attempt_count,
               my.id AS my_attempt_id, my.status AS my_status, my.percent AS my_percent
             FROM tests t LEFT JOIN subjects s ON s.id = t.subject_id LEFT JOIN chapters c ON c.id = t.chapter_id
             LEFT JOIN attempts my ON my.test_id = t.id AND my.student_id = ?
             $where ORDER BY COALESCE(t.available_from, t.created_at) DESC",
            array_merge([$isStudent ? $r->user['id'] : 0], $p),
        );
        return array_map(fn($t) => self::map($t), $rows);
    }

    public static function show(Request $r): array
    {
        $t = self::find($r->int('id'), (int) $r->user['id']);
        Auth::assertBatchAccess($r->user, (int) $t['batch_id']);
        if ($r->user['role'] === 'student' && !$t['is_published']) throw HttpError::notFound('Test');
        return self::map($t);
    }

    public static function create(Request $r): array
    {
        $d = V::check($r->body(), self::RULES);
        Auth::assertBatchAccess($r->user, $d['batch_id']);
        Scope::assertHierarchy($d['batch_id'], $d['subject_id'] ?? null, $d['chapter_id'] ?? null);
        self::assertWindow($d);
        $id = Db::insert('tests', $d + ['created_by' => $r->user['id']]);
        $r->params['id'] = (string) $id;
        return self::show($r);
    }

    public static function update(Request $r): array
    {
        Auth::guardRow($r->user, 'tests', $r->int('id'));
        $id = $r->int('id');
        self::find($id, 0);
        $d = V::check($r->body(), array_map(fn($x) => str_replace('required|', '', $x), self::RULES));
        self::assertWindow($d);
        if (!empty($d['is_published']) && !Db::value('SELECT 1 FROM questions WHERE test_id = ?', [$id])) {
            throw HttpError::validation(['is_published' => 'Add at least one question before publishing.']);
        }
        $was = (int) Db::value('SELECT is_published FROM tests WHERE id = ?', [$id]);
        Db::update('tests', $id, $d);
        if (!empty($d['is_published']) && !$was) { // v1.9
            $t = Db::one('SELECT title, batch_id FROM tests WHERE id = ?', [$id]);
            \LFA\Notify::batchStudents((int) $t['batch_id'], 'test_new', '📝 New test: ' . $t['title'], null, '/app/tests/' . $id);
        }
        return self::show($r);
    }

    public static function delete(Request $r): ?array
    {
        Auth::guardRow($r->user, 'tests', $r->int('id'));
        $qids = array_column(Db::all('SELECT id FROM questions WHERE test_id = ?', [$r->int('id')]), 'id');
        foreach ($qids as $q) Citations::deleteFor('question', (int) $q);
        Db::exec('DELETE FROM tests WHERE id = ?', [$r->int('id')]);
        return null;
    }

    /** Teacher view with answers. */
    public static function questions(Request $r): array
    {
        Auth::guardRow($r->user, 'tests', $r->int('id'));
        return self::loadQuestions($r->int('id'), true);
    }

    public static function addQuestion(Request $r): array
    {
        Auth::guardRow($r->user, 'tests', $r->int('id'));
        $testId = $r->int('id');
        self::find($testId, 0);
        try {
            $q = QuestionParser::normalize($r->body() + ['question' => $r->input('body')]);
        } catch (\InvalidArgumentException $e) {
            throw HttpError::validation(['body' => $e->getMessage()]);
        }
        $q['chapter_id'] = $r->input('chapter_id');
        $id = self::insertQuestion($testId, $q, $r->input('citations'));
        return self::loadQuestions($testId, true, $id)[0];
    }

    public static function updateQuestion(Request $r): array
    {
        $id = $r->int('id');
        $old = Db::one('SELECT * FROM questions WHERE id = ?', [$id]) ?? throw HttpError::notFound('Question');
        Auth::assertBatchAccess($r->user, (int) self::find((int) $old['test_id'], 0)['batch_id']);
        $merged = [
            'type' => $r->input('qtype', $old['qtype']),
            'question' => $r->input('body', $old['body']),
            'options' => $r->input('options', json_decode((string) $old['options_json'], true)),
            'correct' => $r->input('correct_index', $r->input('correct_text', $old['qtype'] === 'mcq' ? $old['correct_index'] : $old['correct_text'])),
            'marks' => $r->input('marks', $old['marks']),
            'explanation' => $r->input('explanation', $old['explanation']),
            'topic' => $r->input('topic_tag', $old['topic_tag']),
        ];
        try {
            $q = QuestionParser::normalize($merged);
        } catch (\InvalidArgumentException $e) {
            throw HttpError::validation(['body' => $e->getMessage()]);
        }
        Db::tx(static function () use ($id, $q, $r, $old) {
            Db::update('questions', $id, [
                'qtype' => $q['qtype'], 'body' => $q['body'], 'marks' => $q['marks'],
                'options_json' => $q['options'] !== null ? json_encode($q['options'], JSON_UNESCAPED_UNICODE) : null,
                'correct_index' => $q['correct_index'], 'correct_text' => $q['correct_text'],
                'explanation' => $q['explanation'], 'topic_tag' => $q['topic_tag'],
                'chapter_id' => $r->input('chapter_id', $old['chapter_id']), 'seq' => (int) $r->input('seq', $old['seq']),
            ]);
            Citations::replace('question', $id, $r->input('citations'));
        });
        return self::loadQuestions((int) $old['test_id'], true, $id)[0];
    }

    public static function deleteQuestion(Request $r): ?array
    {
        $testId = Db::value('SELECT test_id FROM questions WHERE id = ?', [$r->int('id')]) ?? throw HttpError::notFound('Question');
        Auth::assertBatchAccess($r->user, (int) self::find((int) $testId, 0)['batch_id']);
        Db::exec('DELETE FROM questions WHERE id = ?', [$r->int('id')]);
        Citations::deleteFor('question', $r->int('id'));
        return null;
    }

    /** Teacher: all attempts for a test, ranked. */
    public static function results(Request $r): array
    {
        Auth::guardRow($r->user, 'tests', $r->int('id'));
        $test = self::find($r->int('id'), 0);
        $rows = Db::all(
            "SELECT a.*, u.name, u.roll_no FROM attempts a JOIN users u ON u.id = a.student_id
             WHERE a.test_id = ? AND a.status = 'submitted' AND " . Auth::studentScopeSql($r->user, 'a.student_id', (string) (int) $test['batch_id']) . "
             ORDER BY a.rank_in_test, a.score DESC",
            [$test['id']],
        );
        $not = Db::all(
            'SELECT u.id, u.name, u.roll_no FROM batch_students bs JOIN users u ON u.id = bs.student_id
             WHERE bs.batch_id = ? AND u.id NOT IN (SELECT student_id FROM attempts WHERE test_id = ? AND status = \'submitted\')
               AND (bs.access_until IS NULL OR bs.access_until > NOW()) AND ' . Auth::studentScopeSql($r->user, 'bs.student_id', 'bs.batch_id'),
            [$test['batch_id'], $test['id']],
        );
        return [
            'test' => self::map($test),
            'attempts' => array_map(fn($a) => AttemptController::summary($a) + ['name' => $a['name'], 'roll_no' => $a['roll_no']], $rows),
            'not_attempted' => $not,
        ];
    }

    // ---------------------------------------------------------------------
    public static function insertQuestion(int $testId, array $q, mixed $citations = null): int
    {
        $seq = (int) Db::value('SELECT COALESCE(MAX(seq), 0) + 1 FROM questions WHERE test_id = ?', [$testId]);
        $id = Db::insert('questions', [
            'test_id' => $testId, 'qtype' => $q['qtype'], 'body' => $q['body'],
            'options_json' => $q['options'] !== null ? json_encode($q['options'], JSON_UNESCAPED_UNICODE) : null,
            'correct_index' => $q['correct_index'], 'correct_text' => $q['correct_text'], 'marks' => $q['marks'],
            'explanation' => $q['explanation'], 'topic_tag' => $q['topic_tag'],
            'chapter_id' => isset($q['chapter_id']) ? (int) $q['chapter_id'] ?: null : null, 'seq' => $seq,
        ]);
        Citations::replace('question', $id, is_array($citations) ? $citations : ($q['citations'] ?: null));
        return $id;
    }

    public static function loadQuestions(int $testId, bool $withAnswers, ?int $onlyId = null): array
    {
        $rows = Db::all(
            'SELECT * FROM questions WHERE test_id = ?' . ($onlyId ? ' AND id = ' . (int) $onlyId : '') . ' ORDER BY seq, id',
            [$testId],
        );
        $cites = $withAnswers ? Citations::forOwners('question', array_column($rows, 'id')) : [];
        return array_map(static function ($q) use ($withAnswers, $cites) {
            $out = [
                'id' => (int) $q['id'], 'qtype' => $q['qtype'], 'body' => $q['body'],
                'options' => $q['options_json'] ? json_decode($q['options_json'], true) : [],
                'marks' => (float) $q['marks'], 'topic_tag' => $q['topic_tag'], 'seq' => (int) $q['seq'],
                'chapter_id' => $q['chapter_id'] ? (int) $q['chapter_id'] : null,
            ];
            if ($withAnswers) {
                $out += [
                    'correct_index' => $q['correct_index'] !== null ? (int) $q['correct_index'] : null,
                    'correct_text' => $q['correct_text'], 'explanation' => $q['explanation'],
                    'citations' => $cites[(int) $q['id']] ?? [],
                ];
            }
            return $out;
        }, $rows);
    }

    public static function find(int $id, int $userId): array
    {
        return Db::one(
            "SELECT t.*, s.name AS subject_name, c.title AS chapter_title,
               (SELECT COUNT(*) FROM questions q WHERE q.test_id = t.id) AS question_count,
               (SELECT COALESCE(SUM(q.marks),0) FROM questions q WHERE q.test_id = t.id) AS total_marks,
               (SELECT COUNT(*) FROM attempts x WHERE x.test_id = t.id AND x.status = 'submitted') AS attempt_count,
               my.id AS my_attempt_id, my.status AS my_status, my.percent AS my_percent
             FROM tests t LEFT JOIN subjects s ON s.id = t.subject_id LEFT JOIN chapters c ON c.id = t.chapter_id
             LEFT JOIN attempts my ON my.test_id = t.id AND my.student_id = ?
             WHERE t.id = ?",
            [$userId, $id],
        ) ?? throw HttpError::notFound('Test');
    }

    private static function assertWindow(array $d): void
    {
        if (!empty($d['available_from']) && !empty($d['available_until']) && $d['available_until'] <= $d['available_from']) {
            throw HttpError::validation(['available_until' => 'End time must be after start time.']);
        }
    }

    public static function map(array $t): array
    {
        $now = date('Y-m-d H:i:s');
        $state = match (true) {
            !$t['is_published'] => 'draft',
            $t['available_from'] && $now < $t['available_from'] => 'upcoming',
            $t['available_until'] && $now > $t['available_until'] => 'closed',
            default => 'open',
        };
        return [
            'id' => (int) $t['id'], 'batch_id' => (int) $t['batch_id'],
            'subject_id' => $t['subject_id'] ? (int) $t['subject_id'] : null, 'subject_name' => $t['subject_name'] ?? null,
            'chapter_id' => $t['chapter_id'] ? (int) $t['chapter_id'] : null, 'chapter_title' => $t['chapter_title'] ?? null,
            'title' => $t['title'], 'instructions' => $t['instructions'], 'duration_min' => (int) $t['duration_min'],
            'negative_marking' => (bool) $t['negative_marking'], 'negative_marks' => (float) $t['negative_marks'],
            'pass_percent' => (float) $t['pass_percent'], 'available_from' => $t['available_from'],
            'available_until' => $t['available_until'], 'shuffle_questions' => (bool) $t['shuffle_questions'],
            'is_published' => (bool) $t['is_published'], 'show_answers_after' => (bool) $t['show_answers_after'],
            'question_count' => (int) ($t['question_count'] ?? 0), 'total_marks' => (float) ($t['total_marks'] ?? 0),
            'attempt_count' => (int) ($t['attempt_count'] ?? 0), 'state' => $state,
            'my_attempt_id' => !empty($t['my_attempt_id']) ? (int) $t['my_attempt_id'] : null,
            'my_status' => $t['my_status'] ?? null,
            'my_percent' => isset($t['my_percent']) ? (float) $t['my_percent'] : null,
        ];
    }
}
