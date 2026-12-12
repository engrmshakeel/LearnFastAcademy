<?php
declare(strict_types=1);

namespace LFA\Controllers;

use LFA\{Db, HttpError, RateLimiter, Request, Response, Scope, Settings, V};

/**
 * v1.4 advertising leads from the public "Find a tutor" and "Become a tutor" pages (TikTok / PPC ads).
 * Anyone may submit; only the admin and co-admins can read them.
 */
final class LeadController
{
    private const STATUSES = ['new', 'contacted', 'converted', 'closed'];
    private const UTM = ['utm_source' => 'max:80', 'utm_medium' => 'max:80', 'utm_campaign' => 'max:120', 'utm_content' => 'max:120',
        'ttclid' => 'max:200', 'landing_path' => 'max:255'];

    /** POST /leads (public) */
    public static function create(Request $r): array
    {
        $body = $r->body();
        // Honeypot: bots fill the hidden "website" field. Pretend success, store nothing.
        if (trim((string) ($body['website'] ?? '')) !== '') return ['ok' => true, 'message' => self::thanks('find_tutor')];
        if (!Settings::on('lead_forms_enabled')) {
            throw HttpError::forbidden('We are not taking new requests online right now. Please try again later.');
        }
        RateLimiter::hit('lead:' . $r->ip(), 6, 600);
        $kind = ($body['kind'] ?? '') === 'become_tutor' ? 'become_tutor' : 'find_tutor';
        $rules = [
            'name' => 'required|min:2|max:120',
            'phone' => 'required|phone',
            'whatsapp' => 'phone',
            'city' => 'required|max:80',
            'area' => 'max:160',
            'subjects' => 'required|max:500',
            'preferred_timing' => 'max:200',
            'mode' => 'in:home,online,either',
            'message' => 'max:1000',
        ] + self::UTM;
        $rules += $kind === 'find_tutor'
            ? ['class_level' => 'required|max:60', 'budget' => 'max:60']
            : ['qualification' => 'required|max:160', 'experience_years' => 'int'];
        $d = V::check($body, $rules);
        if (isset($d['experience_years']) && ($d['experience_years'] < 0 || $d['experience_years'] > 60)) {
            throw HttpError::validation(['experience_years' => 'Enter years between 0 and 60.']);
        }
        $d['phone'] = V::normalizePhone($d['phone']);
        if (!empty($d['whatsapp'])) $d['whatsapp'] = V::normalizePhone($d['whatsapp']);
        // The same number asking twice within a day updates nothing new: keep one row.
        $dupe = Db::value('SELECT id FROM leads WHERE phone = ? AND kind = ? AND created_at > NOW() - INTERVAL 1 DAY', [$d['phone'], $kind]);
        if (!$dupe) Db::insert('leads', ['kind' => $kind] + $d);
        return ['ok' => true, 'message' => self::thanks($kind)];
    }

    private static function thanks(string $kind): string
    {
        return $kind === 'become_tutor'
            ? 'Thank you! Our team will review your details and contact you on WhatsApp within 24 hours.'
            : 'Thank you! We will call or WhatsApp you within 24 hours with a suitable tutor.';
    }

    /** GET /admin/leads?kind=&status=&q= */
    public static function index(Request $r): array
    {
        [$limit, $offset] = Scope::page($r);
        [$where, $args] = self::filters($r);
        return array_map([self::class, 'map'], Db::all(
            "SELECT * FROM leads WHERE $where ORDER BY (status = 'new') DESC, created_at DESC LIMIT $limit OFFSET $offset", $args));
    }

    /** PATCH /admin/leads/{id} {status, admin_note} */
    public static function update(Request $r): array
    {
        $id = $r->int('id');
        Db::one('SELECT id FROM leads WHERE id = ?', [$id]) ?? throw HttpError::notFound('Request');
        $d = V::check($r->body(), ['status' => 'in:' . implode(',', self::STATUSES), 'admin_note' => 'max:1000']);
        if ($d) Db::update('leads', $id, $d);
        return self::map(Db::one('SELECT * FROM leads WHERE id = ?', [$id]));
    }

    public static function delete(Request $r): ?array
    {
        Db::exec('DELETE FROM leads WHERE id = ?', [$r->int('id')]);
        return null;
    }

    /** GET /admin/leads/export — CSV for Excel / Google Sheets. */
    public static function export(Request $r): ?array
    {
        [$where, $args] = self::filters($r);
        $rows = Db::all("SELECT * FROM leads WHERE $where ORDER BY created_at DESC LIMIT 5000", $args);
        $cols = ['id', 'created_at', 'kind', 'status', 'name', 'phone', 'whatsapp', 'city', 'area', 'class_level', 'subjects', 'mode',
            'preferred_timing', 'budget', 'qualification', 'experience_years', 'message', 'admin_note',
            'utm_source', 'utm_medium', 'utm_campaign', 'utm_content', 'ttclid'];
        $safe = static fn ($v) => is_string($v) && preg_match('/^[=+\-@]/', $v) ? "'" . $v : ($v ?? ''); // no spreadsheet formulas
        Response::csv('leads-' . date('Y-m-d') . '.csv', $cols,
            array_map(static fn ($row) => array_map(static fn ($c) => $safe($row[$c] ?? null), $cols), $rows));
        return null;
    }

    private static function filters(Request $r): array
    {
        $where = ['1 = 1'];
        $args = [];
        $kind = $r->query['kind'] ?? '';
        if (in_array($kind, ['find_tutor', 'become_tutor'], true)) { $where[] = 'kind = ?'; $args[] = $kind; }
        $status = $r->query['status'] ?? '';
        if (in_array($status, self::STATUSES, true)) { $where[] = 'status = ?'; $args[] = $status; }
        if (($q = trim((string) ($r->query['q'] ?? ''))) !== '') {
            $where[] = '(name LIKE ? OR phone LIKE ? OR city LIKE ? OR area LIKE ? OR subjects LIKE ?)';
            array_push($args, "%$q%", "%$q%", "%$q%", "%$q%", "%$q%");
        }
        return [implode(' AND ', $where), $args];
    }

    private static function map(array $l): array
    {
        $l['id'] = (int) $l['id'];
        $l['experience_years'] = $l['experience_years'] !== null ? (int) $l['experience_years'] : null;
        return $l;
    }
}
