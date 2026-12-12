<?php
declare(strict_types=1);

namespace LFA;

/**
 * v1.6 admin-managed lists (table `lookups`): class levels, subjects, course types, freelancing / professional
 * categories and teacher skills. Items are switched off (is_active = 0) rather than deleted while anything uses them.
 */
final class Lookups
{
    public const KINDS = ['class_level', 'subject', 'course_type', 'freelance_category', 'teacher_skill'];

    /** Starting lists (kind => group => names). The migration inserts them once; the admin edits them afterwards. */
    public const SEED = [
        'class_level' => ['' => ['KG', 'Nursery / Prep', 'Class 1', 'Class 2', 'Class 3', 'Class 4', 'Class 5', 'Class 6', 'Class 7',
            'Class 8', 'Class 9', 'Class 10', 'Class 11', 'Class 12', 'O Level', 'A Level']],
        'subject' => [
            'General Academic Subjects' => ['English', 'Mathematics', 'Physics', 'Chemistry', 'Biology', 'Computer Science', 'Urdu',
                'Sindhi', 'Pakistan Studies', 'Islamiat', 'General Science', 'Social Studies'],
            'Arabic and Quran Education' => ['Arabic', 'Nazra Quran', 'Hifz-ul-Quran', 'Tajweed', 'Quran Translation', 'Islamic Studies'],
        ],
        'course_type' => ['' => ['Academic Courses', 'School Tuition', 'Computer Courses', 'Freelancing Courses', 'Professional Training',
            'Language Courses', 'Special Training']],
        'freelance_category' => ['' => ['Freelancing for Beginners', 'Graphic Designing', 'Web Designing', 'WordPress Development',
            'Website Development', 'Android App Development', 'Video Editing', 'AI Video Generation', 'AI Tools & Automation',
            'Digital Marketing', 'SEO', 'Social Media Marketing', 'Content Creation', 'E-Commerce', 'Virtual Assistance',
            'Amazon and E-Commerce Training']],
        'teacher_skill' => ['' => ['Freelancing', 'Video Generation', 'AI Video Editing', 'Graphic Designing', 'Web Designing',
            'WordPress Development', 'App Development', 'Android Development', 'Software Development', 'IT Teacher',
            'Computer Science Teacher', 'Digital Marketing', 'SEO Expert', 'Content Creator', 'Other Skills']],
    ];

    /** @return list<array{id:int,kind:string,name:string,group:?string,seq:int,is_active:bool}> */
    public static function list(?string $kind = null, bool $activeOnly = true): array
    {
        $where = [];
        $args = [];
        if ($kind !== null) { $where[] = 'kind = ?'; $args[] = $kind; }
        if ($activeOnly) $where[] = 'is_active = 1';
        try {
            $rows = Db::all('SELECT * FROM lookups' . ($where ? ' WHERE ' . implode(' AND ', $where) : '') . ' ORDER BY kind, seq, name', $args);
        } catch (\PDOException) {
            return []; // not migrated yet
        }
        return array_map([self::class, 'map'], $rows);
    }

    public static function map(array $l): array
    {
        return ['id' => (int) $l['id'], 'kind' => $l['kind'], 'name' => $l['name'], 'group' => $l['grp'],
            'seq' => (int) $l['seq'], 'is_active' => (bool) $l['is_active']];
    }

    /** Throws a validation error unless $id is an item of $kind. */
    public static function assertKind(?int $id, string $kind, string $field): void
    {
        if ($id === null) return;
        if (!Db::value('SELECT 1 FROM lookups WHERE id = ? AND kind = ?', [$id, $kind])) {
            throw HttpError::validation([$field => 'Choose an item from the list.']);
        }
    }

    /** True while a course, class or profile still refers to the item (it is then switched off, not deleted). */
    public static function inUse(array $l): bool
    {
        return match ($l['kind']) {
            'course_type' => (bool) Db::value('SELECT 1 FROM batches WHERE course_type_id = ? LIMIT 1', [$l['id']]),
            'freelance_category' => (bool) Db::value('SELECT 1 FROM batches WHERE category_id = ? LIMIT 1', [$l['id']]),
            default => false, // class levels, subjects and skills are stored as text on profiles: deleting the item keeps those
        };
    }
}
