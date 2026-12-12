<?php
declare(strict_types=1);

namespace LFA;

/**
 * Parses bulk question banks for import.
 * CSV header (case-insensitive, order free):
 *   type,question,option_a,option_b,option_c,option_d,option_e,correct,marks,explanation,topic,book_title,page
 *   - type: mcq | short (default mcq)
 *   - correct: A–E for mcq; accepted answer(s) separated by | for short
 * JSON: [{"type":"mcq","question":"…","options":["…"],"correct":"B"|1,"marks":1,"explanation":"…",
 *         "topic":"…","citation":{"book_title":"…","page":12,"material_id":3}}]
 */
final class QuestionParser
{
    /** @return array{questions: array, errors: array} */
    public static function parse(string $format, string $content): array
    {
        $content = preg_replace('/^\xEF\xBB\xBF/', '', $content) ?? $content;
        $rows = $format === 'json' ? self::jsonRows($content) : self::csvRows($content);
        $questions = [];
        $errors = [];
        foreach ($rows as $i => $row) {
            $line = $format === 'json' ? $i + 1 : $i + 2; // +header for CSV
            try {
                $questions[] = self::normalize($row);
            } catch (\InvalidArgumentException $e) {
                $errors[] = ['row' => $line, 'message' => $e->getMessage()];
            }
        }
        if (!$rows) $errors[] = ['row' => 0, 'message' => 'No questions found in the file.'];
        return ['questions' => $questions, 'errors' => $errors];
    }

    private static function jsonRows(string $content): array
    {
        $data = json_decode($content, true);
        if (isset($data['questions']) && is_array($data['questions'])) $data = $data['questions'];
        if (!is_array($data) || !array_is_list($data)) {
            throw HttpError::validation(['content' => 'JSON must be a list of questions or {"questions":[…]}.']);
        }
        return $data;
    }

    private static function csvRows(string $content): array
    {
        $fh = fopen('php://temp', 'r+');
        fwrite($fh, $content);
        rewind($fh);
        $header = fgetcsv($fh, escape: '');
        if (!$header) throw HttpError::validation(['content' => 'CSV is empty.']);
        $header = array_map(fn($h) => strtolower(trim((string) $h)), $header);
        if (!in_array('question', $header, true)) {
            throw HttpError::validation(['content' => 'CSV must have a "question" column. Download the template from the app.']);
        }
        $rows = [];
        while (($r = fgetcsv($fh, escape: '')) !== false) {
            if ($r === [null] || implode('', $r) === '') continue;
            $assoc = [];
            foreach ($header as $k => $h) $assoc[$h] = isset($r[$k]) ? trim((string) $r[$k]) : '';
            $opts = [];
            foreach (['a', 'b', 'c', 'd', 'e', 'f'] as $l) {
                if (($assoc["option_$l"] ?? '') !== '') $opts[] = $assoc["option_$l"];
            }
            $assoc['options'] = $opts;
            if (($assoc['book_title'] ?? '') !== '') {
                $assoc['citation'] = ['book_title' => $assoc['book_title'], 'page' => $assoc['page'] ?? null];
            }
            $rows[] = $assoc;
        }
        fclose($fh);
        return $rows;
    }

    public static function normalize(array $row): array
    {
        $type = strtolower(trim((string) ($row['type'] ?? 'mcq'))) ?: 'mcq';
        if (!in_array($type, ['mcq', 'short'], true)) throw new \InvalidArgumentException("Unknown type \"$type\" (use mcq or short).");
        $body = trim((string) ($row['question'] ?? $row['body'] ?? ''));
        if ($body === '') throw new \InvalidArgumentException('Question text is empty.');
        $marks = ($row['marks'] ?? '') === '' ? 1.0 : (float) $row['marks'];
        if ($marks <= 0 || $marks > 100) throw new \InvalidArgumentException('Marks must be between 0 and 100.');
        $q = [
            'qtype' => $type, 'body' => $body, 'marks' => $marks,
            'explanation' => ($row['explanation'] ?? '') !== '' ? (string) $row['explanation'] : null,
            'topic_tag' => ($row['topic'] ?? $row['topic_tag'] ?? '') !== '' ? mb_substr((string) ($row['topic'] ?? $row['topic_tag']), 0, 80) : null,
            'options' => null, 'correct_index' => null, 'correct_text' => null, 'citations' => [],
        ];
        $correct = $row['correct'] ?? $row['correct_index'] ?? $row['answer'] ?? null;
        if ($type === 'mcq') {
            $opts = array_values(array_filter(array_map(fn($o) => trim((string) $o), (array) ($row['options'] ?? [])), fn($o) => $o !== ''));
            if (count($opts) < 2) throw new \InvalidArgumentException('An MCQ needs at least 2 options.');
            if (count($opts) > 6) throw new \InvalidArgumentException('An MCQ can have at most 6 options.');
            if (is_int($correct) || (is_string($correct) && ctype_digit($correct))) {
                $idx = (int) $correct;
            } else {
                $letter = strtoupper(trim((string) $correct));
                $idx = strlen($letter) === 1 ? ord($letter) - ord('A') : -1;
            }
            if ($idx < 0 || $idx >= count($opts)) throw new \InvalidArgumentException('Correct answer must be a letter matching one of the options.');
            $q['options'] = $opts;
            $q['correct_index'] = $idx;
        } else {
            $ans = trim((string) $correct);
            if ($ans === '') throw new \InvalidArgumentException('Short-answer question needs an accepted answer.');
            $q['correct_text'] = mb_substr($ans, 0, 255);
        }
        $c = $row['citation'] ?? null;
        if (is_array($c) && (($c['book_title'] ?? '') !== '' || !empty($c['material_id']))) {
            $q['citations'][] = [
                'book_title' => (string) ($c['book_title'] ?? ''), 'material_id' => $c['material_id'] ?? null,
                'page' => ($c['page'] ?? '') !== '' ? (int) $c['page'] : null, 'chapter_label' => $c['chapter_label'] ?? null,
            ];
        }
        return $q;
    }
}
