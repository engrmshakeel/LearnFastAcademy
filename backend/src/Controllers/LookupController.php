<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Audit, Db, HttpError, Lookups, Request, V};

/** v1.6 admin-managed lists: class levels, subjects, course types, freelancing categories, teacher skills. */
final class LookupController
{
    /** GET /lookups?kind= — public (sign-up forms need it): active items only, grouped by kind. */
    public static function index(Request $r): array
    {
        $kind = $r->query['kind'] ?? null;
        if ($kind !== null && !in_array($kind, Lookups::KINDS, true)) throw HttpError::validation(['kind' => 'Unknown list.']);
        return self::grouped(Lookups::list($kind));
    }

    /** GET /admin/lookups — every item, including switched-off ones. */
    public static function all(Request $r): array
    {
        return self::grouped(Lookups::list(null, false));
    }

    /** POST /admin/lookups {kind, name, group?, seq?} */
    public static function create(Request $r): array
    {
        $d = V::check($r->body(), ['kind' => 'required|in:' . implode(',', Lookups::KINDS), 'name' => 'required|min:1|max:120',
            'group' => 'max:60', 'seq' => 'int']);
        if (Db::value('SELECT 1 FROM lookups WHERE kind = ? AND name = ?', [$d['kind'], $d['name']])) {
            throw HttpError::validation(['name' => 'This item is already in the list.']);
        }
        $seq = $d['seq'] ?? ((int) Db::value('SELECT COALESCE(MAX(seq), 0) FROM lookups WHERE kind = ?', [$d['kind']]) + 1);
        $id = Db::insert('lookups', ['kind' => $d['kind'], 'name' => $d['name'], 'grp' => $d['group'] ?? null, 'seq' => $seq]);
        Audit::log($r->user, 'lookup.create', 'lookup', $id, ['kind' => $d['kind'], 'name' => $d['name']]);
        return self::one($id);
    }

    /** PATCH /admin/lookups/{id} {name?, group?, seq?, is_active?} */
    public static function update(Request $r): array
    {
        $l = self::find($r->int('id'));
        $d = V::check($r->body(), ['name' => 'min:1|max:120', 'group' => 'max:60', 'seq' => 'int', 'is_active' => 'bool']);
        if (isset($d['name']) && Db::value('SELECT 1 FROM lookups WHERE kind = ? AND name = ? AND id <> ?', [$l['kind'], $d['name'], $l['id']])) {
            throw HttpError::validation(['name' => 'This item is already in the list.']);
        }
        $upd = array_filter(['name' => $d['name'] ?? null, 'seq' => $d['seq'] ?? null, 'is_active' => $d['is_active'] ?? null], static fn ($v) => $v !== null);
        if (array_key_exists('group', $d)) $upd['grp'] = $d['group'];
        if ($upd) Db::update('lookups', (int) $l['id'], $upd);
        Audit::log($r->user, 'lookup.update', 'lookup', (int) $l['id'], ['from' => $l['name'], 'changes' => $d]);
        return self::one((int) $l['id']);
    }

    /** DELETE /admin/lookups/{id} — deleted when unused, otherwise switched off so courses keep their type. */
    public static function delete(Request $r): array
    {
        $l = self::find($r->int('id'));
        if (Lookups::inUse($l)) {
            Db::update('lookups', (int) $l['id'], ['is_active' => 0]);
            Audit::log($r->user, 'lookup.deactivate', 'lookup', (int) $l['id'], ['name' => $l['name']]);
            return ['deleted' => false, 'deactivated' => true, 'message' => 'Courses still use this item, so it was switched off instead of deleted.'];
        }
        Db::exec('DELETE FROM lookups WHERE id = ?', [$l['id']]);
        Audit::log($r->user, 'lookup.delete', 'lookup', (int) $l['id'], ['kind' => $l['kind'], 'name' => $l['name']]);
        return ['deleted' => true, 'deactivated' => false];
    }

    private static function find(int $id): array
    {
        return Db::one('SELECT * FROM lookups WHERE id = ?', [$id]) ?? throw HttpError::notFound('List item');
    }

    private static function one(int $id): array
    {
        return Lookups::map(self::find($id));
    }

    /** {class_level: [...], subject: [...], ...} with every known kind present. */
    private static function grouped(array $items): array
    {
        $out = array_fill_keys(Lookups::KINDS, []);
        foreach ($items as $i) $out[$i['kind']][] = $i;
        return $out;
    }
}
