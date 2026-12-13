<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Audit, Db, EduNews, HttpError, Notify, Perms, Request, Settings, V};

/**
 * v2.0 Education updates (News → "Education updates"): headlines collected from English and Urdu news feeds.
 * Review is mandatory: only items an admin approved are shown. Approving sends ONE in-app notification
 * (kind "edu_updates") — the Android app does not turn it into a phone notification.
 */
final class EduNewsController
{
    // ------------------------------------------------------------------ everyone (signed in)
    /** GET /edu-news?category=&lang=en|ur&q=&page= → {categories, items} (approved only) */
    public static function index(Request $r): array
    {
        [$where, $args] = self::filters($r, ["i.status = 'approved'"]);
        $page = max(1, (int) ($r->query['page'] ?? 1));
        $limit = max(5, min(50, (int) ($r->query['limit'] ?? 30)));
        $off = ($page - 1) * $limit;
        $rows = Db::all(self::SQL . ' WHERE ' . implode(' AND ', $where)
            . " ORDER BY i.is_pinned DESC, COALESCE(i.published_at, i.decided_at) DESC, i.id DESC LIMIT $limit OFFSET $off", $args);
        return ['categories' => self::categoryList(), 'items' => array_map([self::class, 'map'], $rows), 'page' => $page, 'has_more' => count($rows) === $limit];
    }

    // ------------------------------------------------------------------ admin review (news.manage)
    /** GET /admin/edu-news?status=pending|approved|rejected&category=&lang=&q= → {counts, items} */
    public static function queue(Request $r): array
    {
        Perms::require($r->user, 'news.manage');
        $status = in_array($r->query['status'] ?? '', ['pending', 'approved', 'rejected'], true) ? $r->query['status'] : 'pending';
        [$where, $args] = self::filters($r, ['i.status = ?'], [$status]);
        $rows = Db::all(self::SQL . ' WHERE ' . implode(' AND ', $where)
            . ' ORDER BY ' . ($status === 'pending' ? 'COALESCE(i.published_at, i.created_at) DESC' : 'i.is_pinned DESC, i.decided_at DESC') . ', i.id DESC LIMIT 200', $args);
        $counts = ['pending' => 0, 'approved' => 0, 'rejected' => 0];
        foreach (Db::all('SELECT status, COUNT(*) AS n FROM edu_items GROUP BY status') as $c) $counts[$c['status']] = (int) $c['n'];
        $counts['approved_pinned'] = (int) Db::value("SELECT COUNT(*) FROM edu_items WHERE status = 'approved' AND is_pinned = 1"); // v2.3
        return ['categories' => self::categoryList(), 'counts' => $counts, 'items' => array_map([self::class, 'map'], $rows)] + self::autoInfo();
    }

    /**
     * v2.3 POST /admin/edu-news/clear {status: approved|rejected, confirm: "DELETE", include_pinned?} — deletes every approved
     * (or rejected) item at once. Typed confirmation; the links are remembered so the next collection does not bring them back.
     */
    public static function clear(Request $r): array
    {
        Perms::require($r->user, 'news.manage');
        $d = V::check($r->body(), ['status' => 'required|in:approved,rejected', 'confirm' => 'required|max:20', 'include_pinned' => 'bool']);
        if (trim((string) $d['confirm']) !== 'DELETE') throw new HttpError(409, 'confirm_delete', 'Type DELETE in capital letters to confirm.');
        $pinned = $d['status'] === 'approved' && !empty($d['include_pinned']);
        $n = EduNews::remove('status = ?' . ($d['status'] === 'approved' && !$pinned ? ' AND is_pinned = 0' : ''), [$d['status']]);
        Audit::log($r->user, 'edu_news.clear', 'edu_news', null, ['status' => $d['status'], 'deleted' => $n, 'include_pinned' => $pinned]);
        return ['deleted' => $n, 'status' => $d['status']];
    }

    /** Collection schedule and clean-up rule, shown on the admin screens. */
    private static function autoInfo(): array
    {
        return ['auto_check_minutes' => EduNews::AUTO_CHECK_MINUTES, 'last_check_at' => Db::value('SELECT MAX(last_fetched_at) FROM edu_sources WHERE is_active = 1'),
            'keep_approved_days' => EduNews::keepApprovedDays(), 'keep_choices' => EduNews::KEEP_CHOICES];
    }

    /** POST /admin/edu-news/decide {approve:[ids], reject:[ids], categories:{id: category}} */
    public static function decide(Request $r): array
    {
        Perms::require($r->user, 'news.manage');
        $d = V::check($r->body(), ['approve' => 'array', 'reject' => 'array', 'categories' => 'array']);
        $approve = array_values(array_unique(array_map('intval', $d['approve'] ?? [])));
        $reject = array_values(array_diff(array_unique(array_map('intval', $d['reject'] ?? [])), $approve));
        if (!$approve && !$reject) throw HttpError::validation(['approve' => 'Choose at least one item.']);
        if (count($approve) + count($reject) > 500) throw HttpError::validation(['approve' => 'Up to 500 items at a time.']);
        foreach ((array) ($d['categories'] ?? []) as $id => $cat) {
            if (isset(EduNews::CATEGORIES[$cat])) Db::exec('UPDATE edu_items SET category = ? WHERE id = ?', [$cat, (int) $id]);
        }
        $uid = (int) $r->user['id'];
        $set = static function (array $ids, string $status) use ($uid): int {
            if (!$ids) return 0;
            $in = implode(',', array_fill(0, count($ids), '?'));
            return Db::exec("UPDATE edu_items SET status = ?, decided_by = ?, decided_at = NOW() WHERE id IN ($in) AND status <> ?", array_merge([$status, $uid], $ids, [$status]));
        };
        $approved = $set($approve, 'approved');
        $rejected = $set($reject, 'rejected');
        if ($approved) {
            // One in-app notification per approval, with a count per category.
            $in = implode(',', array_fill(0, count($approve), '?'));
            $by = [];
            foreach (Db::all("SELECT category, COUNT(*) AS n FROM edu_items WHERE id IN ($in) GROUP BY category ORDER BY n DESC", $approve) as $c) {
                $by[] = (EduNews::CATEGORIES[$c['category']] ?? $c['category']) . ' ' . $c['n'];
            }
            Notify::everyone('edu_updates', "🗞 $approved new education update" . ($approved === 1 ? '' : 's'), implode(' · ', $by), '/app/news?tab=edu', ['student', 'teacher', 'admin']);
        }
        Audit::log($r->user, 'edu_news.review', 'edu_news', null, ['approved' => $approved, 'rejected' => $rejected]);
        return ['approved' => $approved, 'rejected' => $rejected];
    }

    /** PATCH /admin/edu-news/{id} {category?, is_pinned?, status?} */
    public static function update(Request $r): array
    {
        Perms::require($r->user, 'news.manage');
        $id = $r->int('id');
        Db::one('SELECT id FROM edu_items WHERE id = ?', [$id]) ?? throw HttpError::notFound('Item');
        $d = V::check($r->body(), ['category' => 'max:20', 'is_pinned' => 'bool', 'status' => 'in:pending,approved,rejected']);
        if (isset($d['category']) && !isset(EduNews::CATEGORIES[$d['category']])) throw HttpError::validation(['category' => 'Unknown category.']);
        if (isset($d['is_pinned'])) $d['is_pinned'] = $d['is_pinned'] ? 1 : 0;
        if (isset($d['status'])) { $d['decided_by'] = (int) $r->user['id']; $d['decided_at'] = date('Y-m-d H:i:s'); }
        if ($d) Db::update('edu_items', $id, $d);
        return self::map(Db::one(self::SQL . ' WHERE i.id = ?', [$id]));
    }

    // ------------------------------------------------------------------ sources
    /** GET /admin/edu-sources */
    public static function sources(Request $r): array
    {
        Perms::require($r->user, 'news.manage');
        return self::autoInfo() + ['categories' => self::categoryList(), 'blocked_words' => Settings::text('edu_blocked_words'),
            'sources' => array_map([self::class, 'mapSource'], Db::all('SELECT s.*, (SELECT COUNT(*) FROM edu_items i WHERE i.source_id = s.id AND i.status = \'pending\') AS pending
                FROM edu_sources s ORDER BY s.is_active DESC, s.lang, s.name'))];
    }

    /** POST /admin/edu-sources {name, url | google_query, lang, category?, education_only?} — the feed is read once to check it works. */
    public static function createSource(Request $r): array
    {
        Perms::require($r->user, 'news.manage');
        $d = self::validSource(V::check($r->body(), self::SOURCE_RULES + ['name' => 'required|min:2|max:160']), true);
        $id = Db::insert('edu_sources', $d + ['created_by' => (int) $r->user['id']]);
        Audit::log($r->user, 'edu_source.create', 'edu_source', $id, ['name' => $d['name'], 'url' => $d['url']]);
        $res = EduNews::fetchAll($id, 25);
        return ['source' => self::mapSource(Db::one('SELECT s.*, 0 AS pending FROM edu_sources s WHERE id = ?', [$id])), 'new' => $res['new']];
    }

    /** PATCH /admin/edu-sources/{id} */
    public static function updateSource(Request $r): array
    {
        Perms::require($r->user, 'news.manage');
        $id = $r->int('id');
        Db::one('SELECT id FROM edu_sources WHERE id = ?', [$id]) ?? throw HttpError::notFound('Source');
        $d = self::validSource(V::check($r->body(), self::SOURCE_RULES + ['name' => 'min:2|max:160', 'is_active' => 'bool']), false);
        if (isset($d['is_active'])) $d['is_active'] = $d['is_active'] ? 1 : 0;
        if ($d) Db::update('edu_sources', $id, $d);
        Audit::log($r->user, 'edu_source.update', 'edu_source', $id, array_keys($d));
        return self::mapSource(Db::one('SELECT s.*, (SELECT COUNT(*) FROM edu_items i WHERE i.source_id = s.id AND i.status = \'pending\') AS pending FROM edu_sources s WHERE id = ?', [$id]));
    }

    /** DELETE /admin/edu-sources/{id} — its approved items stay; its waiting items are removed. */
    public static function deleteSource(Request $r): ?array
    {
        Perms::require($r->user, 'news.manage');
        $s = Db::one('SELECT id, name FROM edu_sources WHERE id = ?', [$r->int('id')]) ?? throw HttpError::notFound('Source');
        Db::exec("DELETE FROM edu_items WHERE source_id = ? AND status = 'pending'", [$s['id']]);
        Db::exec('DELETE FROM edu_sources WHERE id = ?', [$s['id']]);
        Audit::log($r->user, 'edu_source.delete', 'edu_source', (int) $s['id'], ['name' => $s['name']]);
        return null;
    }

    /** POST /admin/edu-fetch {source_id?} — read the sources now instead of waiting for the automatic run (every 30 minutes). */
    public static function fetchNow(Request $r): array
    {
        Perms::require($r->user, 'news.manage');
        $sid = (int) ($r->input('source_id') ?? 0);
        @set_time_limit(90);
        return EduNews::fetchAll($sid ?: null, 45);
    }

    /**
     * PUT /admin/edu-settings {blocked_words?, keep_approved_days?} — words never collected (comma or new line), and (v2.3)
     * how many days approved updates are kept (0 = keep). A shorter period is applied straight away.
     */
    public static function saveSettings(Request $r): array
    {
        Perms::require($r->user, 'news.manage');
        $b = $r->body();
        $d = V::check($b, ['blocked_words' => 'max:3000', 'keep_approved_days' => 'int']);
        $set = [];
        if (array_key_exists('blocked_words', $b)) $set['edu_blocked_words'] = (string) ($d['blocked_words'] ?? '');
        if (array_key_exists('keep_approved_days', $b)) $set['edu_keep_approved_days'] = (string) (int) $b['keep_approved_days'];
        if (!$set) throw HttpError::validation(['keep_approved_days' => 'Nothing to save.']);
        Settings::setText($set);
        $removed = isset($set['edu_keep_approved_days']) ? EduNews::housekeep() : 0;
        Audit::log($r->user, 'edu_news.settings', 'settings', null, ['blocked_words' => isset($set['edu_blocked_words']),
            'keep_approved_days' => isset($set['edu_keep_approved_days']) ? (int) $set['edu_keep_approved_days'] : null, 'removed' => $removed]);
        return ['blocked_words' => Settings::text('edu_blocked_words'), 'keep_approved_days' => EduNews::keepApprovedDays(), 'removed' => $removed];
    }

    // ------------------------------------------------------------------ helpers
    private const SQL = 'SELECT i.* FROM edu_items i';
    private const SOURCE_RULES = ['url' => 'max:1000', 'google_query' => 'max:300', 'lang' => 'in:en,ur', 'category' => 'max:20', 'education_only' => 'bool'];

    private static function filters(Request $r, array $where, array $args = []): array
    {
        if (isset(EduNews::CATEGORIES[$r->query['category'] ?? ''])) { $where[] = 'i.category = ?'; $args[] = $r->query['category']; }
        if (in_array($r->query['lang'] ?? '', ['en', 'ur'], true)) { $where[] = 'i.lang = ?'; $args[] = $r->query['lang']; }
        if (($q = trim((string) ($r->query['q'] ?? ''))) !== '') { $where[] = '(i.title LIKE ? OR i.summary LIKE ? OR i.source_name LIKE ?)'; array_push($args, "%$q%", "%$q%", "%$q%"); }
        return [$where, $args];
    }

    private static function validSource(array $d, bool $create): array
    {
        $errors = [];
        if (!empty($d['google_query'])) {
            $q = trim($d['google_query']);
            $ur = (bool) preg_match('/[\x{0600}-\x{06FF}]/u', $q);
            // Google News has no Urdu edition; Urdu words still work in the Pakistan edition.
            $d['url'] = 'https://news.google.com/rss/search?q=' . rawurlencode($q . (str_contains($q, 'when:') ? '' : ' when:7d')) . '&hl=en-PK&gl=PK&ceid=PK:en';
            if (!isset($d['lang'])) $d['lang'] = $ur ? 'ur' : 'en';
        }
        unset($d['google_query']);
        if (isset($d['url'])) {
            $d['url'] = trim($d['url']);
            if (!preg_match('#^https?://[^\s<>"]+$#i', $d['url'])) $errors['url'] = 'Paste the full feed address (https://…/feed or …rss), or type Google News search words.';
            elseif (!$errors) {
                try { if (!EduNews::parse(EduNews::download($d['url']))) $errors['url'] = 'The feed works but has no headlines right now. Try another address.'; }
                catch (\Throwable $e) { $errors['url'] = 'Could not read this feed: ' . $e->getMessage(); }
            }
        } elseif ($create) {
            $errors['url'] = 'Paste a feed address or type Google News search words.';
        }
        if (isset($d['category'])) {
            $d['category'] = $d['category'] === '' || $d['category'] === 'auto' ? null : $d['category'];
            if ($d['category'] !== null && !isset(EduNews::CATEGORIES[$d['category']])) $errors['category'] = 'Unknown category.';
        }
        if (isset($d['education_only'])) $d['education_only'] = $d['education_only'] ? 1 : 0;
        if (isset($d['name'])) $d['name'] = trim($d['name']);
        if ($errors) throw HttpError::validation($errors);
        return $d;
    }

    private static function categoryList(): array
    {
        return array_map(static fn ($k, $v) => ['key' => $k, 'label' => $v], array_keys(EduNews::CATEGORIES), EduNews::CATEGORIES);
    }

    public static function map(array $i): array
    {
        return [
            'id' => (int) $i['id'], 'title' => $i['title'], 'summary' => $i['summary'], 'url' => $i['url'], 'image_url' => $i['image_url'],
            'source_name' => $i['source_name'] !== null ? EduNews::displayName((string) $i['source_name']) : null, 'lang' => $i['lang'], 'category' => $i['category'],
            'category_label' => EduNews::CATEGORIES[$i['category']] ?? $i['category'], 'status' => $i['status'], 'is_pinned' => (bool) $i['is_pinned'],
            'published_at' => $i['published_at'], 'created_at' => $i['created_at'],
        ];
    }

    private static function mapSource(array $s): array
    {
        return [
            'id' => (int) $s['id'], 'name' => $s['name'], 'url' => $s['url'], 'lang' => $s['lang'], 'category' => $s['category'],
            'education_only' => (bool) $s['education_only'], 'is_active' => (bool) $s['is_active'], 'is_google' => str_contains((string) $s['url'], 'news.google.com'),
            'last_fetched_at' => $s['last_fetched_at'], 'last_status' => $s['last_status'], 'last_new' => (int) $s['last_new'], 'pending' => (int) ($s['pending'] ?? 0),
        ];
    }
}
