<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Auth, Config, Db, HttpError, Jaas, Notify, Request, Settings, V};

/**
 * v1.4 live online classes. Each class gets a private, hard-to-guess video room on a Jitsi Meet server
 * (default https://meet.jit.si, free; set 'live_class_server' in config.php to use your own).
 * Students can join while the teacher has the class live; joins are recorded as online attendance.
 */
final class LiveClassController
{
    private const JOIN_EARLY_MIN = 15;   // teacher may open the room this early
    private const AUTO_END_GRACE_MIN = 60; // a forgotten "live" class ends this long after its planned end

    /** GET /live-classes?batch_id=&scope=upcoming|past */
    public static function index(Request $r): array
    {
        self::assertEnabled($r->user);
        self::autoEnd();
        $ids = Auth::batchIds($r->user) ?: [0];
        $where = 'l.batch_id IN (' . implode(',', array_map('intval', $ids)) . ')';
        $args = [];
        if (($b = $r->queryInt('batch_id')) !== null) { Auth::assertBatchAccess($r->user, $b); $where .= ' AND l.batch_id = ?'; $args[] = $b; }
        $past = ($r->query['scope'] ?? 'upcoming') === 'past';
        $where .= $past ? " AND l.status IN ('ended','cancelled')" : " AND l.status IN ('scheduled','live')";
        $order = $past ? 'l.starts_at DESC' : "(l.status = 'live') DESC, l.starts_at ASC";
        $rows = Db::all(
            "SELECT l.*, b.name AS batch_name, u.name AS teacher_name,
                    (SELECT COUNT(*) FROM live_class_joins j WHERE j.live_class_id = l.id) AS joined_count,
                    (SELECT 1 FROM live_class_joins j WHERE j.live_class_id = l.id AND j.user_id = ?) AS i_joined
             FROM live_classes l JOIN batches b ON b.id = l.batch_id JOIN users u ON u.id = l.created_by
             WHERE $where ORDER BY $order LIMIT 100",
            [$r->user['id'], ...$args],
        );
        return array_map(static fn ($l) => self::map($l, $r->user), $rows);
    }

    /** GET /live-classes/{id} — teachers also get who joined. */
    public static function show(Request $r): array
    {
        self::assertEnabled($r->user);
        self::autoEnd();
        $l = self::find($r);
        $out = self::map($l, $r->user);
        if (Auth::teaches($r->user, (int) $l['batch_id'])) {
            $out['attendees'] = array_map(static fn ($a) => [
                'user_id' => (int) $a['user_id'], 'name' => $a['name'], 'roll_no' => $a['roll_no'], 'role' => $a['role'],
                'first_joined_at' => $a['first_joined_at'], 'last_joined_at' => $a['last_joined_at'], 'joins' => (int) $a['joins'],
            ], Db::all(
                'SELECT j.*, u.name, u.roll_no, u.role FROM live_class_joins j JOIN users u ON u.id = j.user_id
                 WHERE j.live_class_id = ? AND (u.role <> \'student\' OR ' . Auth::studentScopeSql($r->user, 'j.user_id', (string) (int) $l['batch_id']) . ')
                 ORDER BY j.first_joined_at', [$l['id']]));
            $out['absent'] = array_map(static fn ($s) => ['user_id' => (int) $s['id'], 'name' => $s['name'], 'roll_no' => $s['roll_no']], Db::all(
                'SELECT u.id, u.name, u.roll_no FROM batch_students bs JOIN users u ON u.id = bs.student_id
                 WHERE bs.batch_id = ? AND u.id NOT IN (SELECT user_id FROM live_class_joins WHERE live_class_id = ?)
                   AND ' . Auth::studentScopeSql($r->user, 'bs.student_id', 'bs.batch_id') . ' ORDER BY u.name',
                [$l['batch_id'], $l['id']]));
        }
        return $out;
    }

    /** POST /live-classes {batch_id, title, description, starts_at, duration_min, start_now, post_notice} */
    public static function create(Request $r): array
    {
        $d = V::check($r->body(), [
            'batch_id' => 'required|int', 'title' => 'required|min:2|max:190', 'description' => 'max:1000',
            'starts_at' => 'datetime', 'duration_min' => 'int', 'start_now' => 'bool', 'post_notice' => 'bool',
        ]);
        Auth::assertBatchAccess($r->user, $d['batch_id']);
        $startNow = !empty($d['start_now']);
        if (!$startNow && empty($d['starts_at'])) throw HttpError::validation(['starts_at' => 'Choose the date and time, or start the class now.']);
        $duration = self::duration($d['duration_min'] ?? 60);
        $startsAt = $startNow ? date('Y-m-d H:i:s') : date('Y-m-d H:i:s', strtotime($d['starts_at']));
        $id = Db::insert('live_classes', [
            'batch_id' => $d['batch_id'], 'title' => $d['title'], 'description' => $d['description'] ?? null,
            'starts_at' => $startsAt, 'duration_min' => $duration, 'room' => self::newRoom(),
            'status' => $startNow ? 'live' : 'scheduled', 'started_at' => $startNow ? date('Y-m-d H:i:s') : null,
            'created_by' => $r->user['id'],
        ]);
        if ($d['post_notice'] ?? true) {
            $when = $startNow ? 'now' : date('D j M, g:i A', strtotime($startsAt));
            Db::insert('notices', [
                'batch_id' => $d['batch_id'], 'category' => 'schedule', 'created_by' => $r->user['id'],
                'title' => ($startNow ? '🔴 Live class now: ' : '🎥 Live online class: ') . $d['title'],
                'body' => "Join from the app or website: Live classes → {$d['title']} ($when, $duration min).",
                'event_at' => $startsAt,
            ]);
        }
        // v1.6 inbox notification for the class's students
        Notify::batchStudents((int) $d['batch_id'], 'live_class', ($startNow ? 'Live class now: ' : 'Upcoming live class: ') . $d['title'],
            $startNow ? 'Join now from Live classes.' : date('D j M, g:i A', strtotime($startsAt)) . " · $duration min", '/app/live');
        return self::map(self::one($id), $r->user);
    }

    /** PATCH /live-classes/{id} {title, description, starts_at, duration_min} */
    public static function update(Request $r): array
    {
        $l = self::find($r);
        $d = V::check($r->body(), ['title' => 'min:2|max:190', 'description' => 'max:1000', 'starts_at' => 'datetime', 'duration_min' => 'int']);
        if (isset($d['starts_at'])) $d['starts_at'] = date('Y-m-d H:i:s', strtotime($d['starts_at']));
        if (isset($d['duration_min'])) $d['duration_min'] = self::duration($d['duration_min']);
        if ($d) Db::update('live_classes', (int) $l['id'], $d);
        return self::map(self::one((int) $l['id']), $r->user);
    }

    public static function start(Request $r): array
    {
        $l = self::find($r);
        if (in_array($l['status'], ['ended', 'cancelled'], true)) throw new HttpError(409, 'class_over', 'This class has ended. Schedule a new one.');
        if ($l['status'] !== 'live') Db::update('live_classes', (int) $l['id'], ['status' => 'live', 'started_at' => date('Y-m-d H:i:s')]);
        return self::map(self::one((int) $l['id']), $r->user);
    }

    public static function end(Request $r): array
    {
        $l = self::find($r);
        if ($l['status'] === 'live') Db::update('live_classes', (int) $l['id'], ['status' => 'ended', 'ended_at' => date('Y-m-d H:i:s')]);
        elseif ($l['status'] === 'scheduled') Db::update('live_classes', (int) $l['id'], ['status' => 'cancelled']);
        return self::map(self::one((int) $l['id']), $r->user);
    }

    public static function delete(Request $r): ?array
    {
        $l = self::find($r);
        Db::exec('DELETE FROM live_classes WHERE id = ?', [$l['id']]);
        return null;
    }

    /**
     * POST /live-classes/{id}/join → {url, room, server, display_name}. Records attendance.
     * Teachers may open the room from 15 minutes before the start (this also puts the class live).
     */
    public static function join(Request $r): array
    {
        self::assertEnabled($r->user);
        self::autoEnd();
        $l = self::find($r);
        $teacher = Auth::teaches($r->user, (int) $l['batch_id']);
        if (in_array($l['status'], ['ended', 'cancelled'], true)) throw new HttpError(409, 'class_over', 'This class has ended.');
        if ($l['status'] === 'scheduled') {
            if (!$teacher) {
                throw new HttpError(409, 'not_started', 'The teacher has not started this class yet. It is planned for '
                    . date('D j M, g:i A', strtotime($l['starts_at'])) . '.');
            }
            if (strtotime($l['starts_at']) - time() > self::JOIN_EARLY_MIN * 60) {
                throw new HttpError(409, 'too_early', 'You can start this class from ' . self::JOIN_EARLY_MIN . ' minutes before its time, or edit the time.');
            }
            Db::update('live_classes', (int) $l['id'], ['status' => 'live', 'started_at' => date('Y-m-d H:i:s')]);
        }
        Db::exec(
            'INSERT INTO live_class_joins (live_class_id, user_id, first_joined_at, last_joined_at, joins) VALUES (?, ?, NOW(), NOW(), 1)
             ON DUPLICATE KEY UPDATE last_joined_at = NOW(), joins = joins + 1',
            [$l['id'], $r->user['id']],
        );
        $name = self::displayName($r->user);
        $server = rtrim((string) Config::get('live_class_server', 'https://meet.jit.si'), '/');
        // Jitsi reads these settings from the URL fragment (never sent to the server).
        $hash = 'userInfo.displayName=' . rawurlencode(json_encode($name, JSON_UNESCAPED_UNICODE))
            . '&config.subject=' . rawurlencode(json_encode($l['title'], JSON_UNESCAPED_UNICODE))
            . '&config.disableDeepLinking=false';
        // v1.5: with JaaS keys on the server the room opens inside the app / web app (embed); otherwise in the browser.
        $embed = Jaas::enabled() ? Jaas::embed((string) $l['room'], $r->user, $name, $teacher, (string) $l['title']) : null;
        return [
            'embed' => $embed,
            'url' => $embed['url'] ?? "$server/{$l['room']}#$hash",
            'app_url' => $embed['url'] ?? "$server/{$l['room']}",
            'room' => $l['room'],
            'server' => $server,
            'display_name' => $name,
            'is_moderator' => $teacher,
            'live_class' => self::map(['i_joined' => 1] + self::one((int) $l['id']), $r->user),
        ];
    }

    // ------------------------------------------------------------------ helpers
    private static function assertEnabled(array $user): void
    {
        if ($user['role'] === 'student' && !Settings::on('live_classes_enabled')) {
            throw new HttpError(403, 'feature_off', 'Live classes are turned off by the academy right now.');
        }
    }

    /** Classes left "live" long after their planned end are closed automatically. */
    private static function autoEnd(): void
    {
        Db::exec("UPDATE live_classes SET status = 'ended', ended_at = NOW()
                  WHERE status = 'live' AND GREATEST(starts_at, COALESCE(started_at, starts_at)) + INTERVAL (duration_min + ?) MINUTE < NOW()",
            [self::AUTO_END_GRACE_MIN]);
    }

    private static function find(Request $r): array
    {
        $l = self::one($r->int('id'));
        Auth::assertBatchAccess($r->user, (int) $l['batch_id']);
        return $l;
    }

    private static function one(int $id): array
    {
        return Db::one(
            'SELECT l.*, b.name AS batch_name, u.name AS teacher_name,
                    (SELECT COUNT(*) FROM live_class_joins j WHERE j.live_class_id = l.id) AS joined_count
             FROM live_classes l JOIN batches b ON b.id = l.batch_id JOIN users u ON u.id = l.created_by WHERE l.id = ?', [$id],
        ) ?? throw HttpError::notFound('Live class');
    }

    private static function newRoom(): string
    {
        return 'LearnFastAcademy-' . bin2hex(random_bytes(10));
    }

    private static function duration(mixed $v): int
    {
        return max(15, min(240, (int) $v ?: 60));
    }

    private static function displayName(array $u): string
    {
        $name = trim((string) $u['name']);
        return $u['role'] === 'student' && $u['roll_no'] ? "$name ({$u['roll_no']})" : $name . ($u['role'] !== 'student' ? ' (Teacher)' : '');
    }

    private static function map(array $l, array $me): array
    {
        $start = strtotime($l['starts_at']);
        $teacher = Auth::teaches($me, (int) $l['batch_id']);
        $live = $l['status'] === 'live';
        return [
            'id' => (int) $l['id'],
            'batch_id' => (int) $l['batch_id'],
            'batch_name' => $l['batch_name'] ?? null,
            'title' => $l['title'],
            'description' => $l['description'],
            'starts_at' => $l['starts_at'],
            'ends_at' => date('Y-m-d H:i:s', $start + (int) $l['duration_min'] * 60),
            'duration_min' => (int) $l['duration_min'],
            'status' => $l['status'],
            'started_at' => $l['started_at'],
            'ended_at' => $l['ended_at'],
            'teacher_name' => $l['teacher_name'] ?? null,
            'joined_count' => $teacher ? (int) ($l['joined_count'] ?? 0) : null,
            'i_joined' => !empty($l['i_joined']),
            'can_join' => $live || ($teacher && $l['status'] === 'scheduled' && $start - time() <= self::JOIN_EARLY_MIN * 60),
            'can_manage' => $teacher,
        ];
    }
}
