<?php
declare(strict_types=1);

namespace LFA;

/**
 * v2.0 Education updates: headlines from news feeds (RSS / Atom, incl. Google News searches) in English and Urdu.
 *
 * Every collected item waits for an admin to approve it (review is mandatory). Only the headline, a short summary,
 * the source, the date and the link are kept — never the full article; tapping opens the original website.
 * Items are sorted into categories by keywords (the admin can change the category before approving).
 */
final class EduNews
{
    public const CATEGORIES = [
        'jobs' => 'Jobs', 'admissions' => 'Admissions', 'tests' => 'Tests', 'scholarships' => 'Scholarships',
        'results' => 'Results', 'policy' => 'Education Policy', 'tech' => 'Tech', 'general' => 'Education',
    ];

    /** Keywords per category, English and Urdu (first match in this order wins). */
    private const KEYWORDS = [
        'jobs' => ['job', 'jobs', 'vacanc', 'recruit', 'hiring', 'appointment of teachers', 'fpsc', 'ppsc', 'kppsc', 'spsc', 'bpsc', 'posts announced',
            'نوکری', 'نوکریاں', 'ملازمت', 'ملازمتیں', 'بھرتی', 'بھرتیاں', 'آسامی', 'آسامیاں', 'اسامیاں', 'پبلک سروس کمیشن'],
        'scholarships' => ['scholarship', 'fellowship', 'stipend', 'laptop scheme', 'اسکالرشپ', 'اسکالر شپ', 'وظیفہ', 'وظائف', 'لیپ ٹاپ اسکیم'],
        'results' => ['result', 'results', 'position holder', 'merit list', 'gazette', 'نتیجہ', 'نتائج', 'پوزیشن', 'میرٹ لسٹ'],
        'tests' => ['test', 'mdcat', 'ecat', 'etea', 'nts', 'css exam', 'exam', 'examination', 'paper', 'date sheet', 'datesheet',
            'امتحان', 'امتحانات', 'ٹیسٹ', 'پرچہ', 'پرچے', 'ڈیٹ شیٹ', 'ایم ڈی کیٹ'],
        'admissions' => ['admission', 'admissions', 'enrol', 'intake', 'apply for', 'داخلے', 'داخلوں', 'داخلہ مہم', 'ایڈمیشن'],
        'tech' => ['edtech', 'online learning', 'e-learning', ' ai ', 'artificial intelligence', 'digital skill', 'coding', 'it training', 'laptop',
            'مصنوعی ذہانت', 'آن لائن تعلیم', 'ڈیجیٹل', 'آئی ٹی'],
        'policy' => ['education policy', 'hec', 'higher education commission', 'syllabus', 'curriculum', 'education department', 'education minister',
            'school', 'schools', 'college', 'university', 'universities', 'teachers', 'students', 'education', 'board',
            'تعلیم', 'تعلیمی', 'ایچ ای سی', 'نصاب', 'اسکول', 'اسکولوں', 'کالج', 'یونیورسٹی', 'جامعہ', 'اساتذہ', 'طلبہ', 'طلبا', 'طالب علم', 'تعلیمی بورڈ'],
    ];

    /** Words that make an item count as education news, for sources marked "education only". */
    private const EDU_WORDS = ['education', 'school', 'college', 'universit', 'student', 'teacher', 'exam', 'admission', 'scholarship', 'hec',
        'mdcat', 'ecat', 'syllabus', 'curriculum', 'board result', 'matric', 'intermediate', 'jobs', 'recruit', 'fpsc', 'ppsc',
        'تعلیم', 'اسکول', 'کالج', 'یونیورسٹی', 'جامعہ', 'طلبہ', 'طلبا', 'طالب علم', 'اساتذہ', 'امتحان', 'داخلے', 'اسکالرشپ', 'وظائف',
        'نتائج', 'میٹرک', 'انٹرمیڈیٹ', 'ایچ ای سی', 'نصاب', 'بھرتی', 'ملازمت', 'نوکری'];

    /** Default sources (checked when 2.0 was built). The admin can add, edit, switch off or delete them. */
    public const DEFAULT_SOURCES = [
        ['Google News — Jobs (Pakistan)', 'https://news.google.com/rss/search?q=(jobs+OR+vacancies+OR+recruitment)+(FPSC+OR+PPSC+OR+KPPSC+OR+SPSC+OR+teachers)+Pakistan+when:7d&hl=en-PK&gl=PK&ceid=PK:en', 'en', 'jobs', 0],
        ['Google News — Admissions', 'https://news.google.com/rss/search?q=admissions+(university+OR+college+OR+MDCAT+OR+ECAT)+Pakistan+when:7d&hl=en-PK&gl=PK&ceid=PK:en', 'en', 'admissions', 0],
        ['Google News — Tests (MDCAT, ECAT, NTS, CSS)', 'https://news.google.com/rss/search?q=(NTS+OR+MDCAT+OR+ECAT+OR+ETEA+OR+CSS+OR+%22entry+test%22)+Pakistan+when:7d&hl=en-PK&gl=PK&ceid=PK:en', 'en', 'tests', 0],
        ['Google News — Scholarships', 'https://news.google.com/rss/search?q=scholarship+(HEC+OR+students)+Pakistan+when:14d&hl=en-PK&gl=PK&ceid=PK:en', 'en', 'scholarships', 0],
        ['Google News — Board results', 'https://news.google.com/rss/search?q=(BISE+OR+FBISE+OR+matric+OR+inter)+result+Pakistan+when:7d&hl=en-PK&gl=PK&ceid=PK:en', 'en', 'results', 1],
        ['Google News — Education policy & HEC', 'https://news.google.com/rss/search?q=(%22education+policy%22+OR+HEC+OR+%22education+department%22+OR+syllabus)+Pakistan+when:7d&hl=en-PK&gl=PK&ceid=PK:en', 'en', 'policy', 0],
        ['Google News — EdTech & digital skills', 'https://news.google.com/rss/search?q=(edtech+OR+%22online+learning%22+OR+%22AI+in+education%22+OR+%22digital+skills%22)+Pakistan+when:14d&hl=en-PK&gl=PK&ceid=PK:en', 'en', 'tech', 0],
        ['Express Tribune — Pakistan (education stories only)', 'https://tribune.com.pk/feed/pakistan', 'en', null, 1],
        ['Dawn (education stories only)', 'https://www.dawn.com/feeds/home', 'en', null, 1],
        ['Express Urdu (education stories only)', 'https://www.express.pk/feed/', 'ur', null, 1],
        ['Daily Jang (education stories only)', 'https://jang.com.pk/rss/1/1', 'ur', null, 1],
        ['Independent Urdu (education stories only)', 'https://www.independenturdu.com/rss.xml', 'ur', null, 1],
        ['BBC Urdu (education stories only)', 'https://feeds.bbci.co.uk/urdu/rss.xml', 'ur', null, 1],
    ];

    /**
     * Reads every active source and queues new items for review.
     * @return array{sources:int, new:int, errors:list<string>}
     */
    public static function fetchAll(?int $onlySourceId = null, int $timeBudgetSec = 50): array
    {
        $start = time();
        $blocked = self::blockedWords();
        $sql = 'SELECT * FROM edu_sources WHERE is_active = 1' . ($onlySourceId ? ' AND id = ' . (int) $onlySourceId : '') . ' ORDER BY last_fetched_at IS NOT NULL, last_fetched_at';
        $done = 0; $new = 0; $errors = [];
        foreach (Db::all($sql) as $src) {
            if (time() - $start > $timeBudgetSec) break;
            $done++;
            try {
                if (str_contains((string) $src['url'], 'news.google.com') && $done > 1) sleep(3); // Google limits quick repeated requests
                $items = self::parse(self::download((string) $src['url']));
                $added = 0;
                foreach ($items as $it) {
                    if (self::store($src, $it, $blocked)) $added++;
                }
                $new += $added;
                Db::exec('UPDATE edu_sources SET last_fetched_at = NOW(), last_status = ?, last_new = ? WHERE id = ?', ['ok · ' . count($items) . ' read', $added, $src['id']]);
            } catch (\Throwable $e) {
                $msg = mb_substr($e->getMessage(), 0, 180);
                $errors[] = $src['name'] . ': ' . $msg;
                Db::exec('UPDATE edu_sources SET last_fetched_at = NOW(), last_status = ?, last_new = 0 WHERE id = ?', ['error · ' . $msg, $src['id']]);
            }
        }
        self::housekeep();
        return ['sources' => $done, 'new' => $new, 'errors' => $errors];
    }

    public static function download(string $url): string
    {
        if (!preg_match('#^https?://#i', $url)) throw new \RuntimeException('Not a web address.');
        $ch = curl_init($url);
        curl_setopt_array($ch, [
            CURLOPT_RETURNTRANSFER => true, CURLOPT_FOLLOWLOCATION => true, CURLOPT_MAXREDIRS => 4,
            CURLOPT_CONNECTTIMEOUT => 8, CURLOPT_TIMEOUT => 15, CURLOPT_MAXFILESIZE => 4_000_000,
            CURLOPT_USERAGENT => 'Mozilla/5.0 (compatible; LearnFastAcademy-News/2.0; +https://learnfastacademy.site)',
            CURLOPT_HTTPHEADER => ['Accept: application/rss+xml, application/atom+xml, application/xml;q=0.9, */*;q=0.5'],
            CURLOPT_PROTOCOLS => CURLPROTO_HTTP | CURLPROTO_HTTPS, CURLOPT_REDIR_PROTOCOLS => CURLPROTO_HTTP | CURLPROTO_HTTPS,
        ]);
        $body = curl_exec($ch);
        $code = (int) curl_getinfo($ch, CURLINFO_RESPONSE_CODE);
        $err = curl_error($ch);
        curl_close($ch);
        if ($body === false || $body === '') throw new \RuntimeException($err ?: 'No answer from the website.');
        if ($code >= 400) throw new \RuntimeException("The website answered $code.");
        return (string) $body;
    }

    /**
     * RSS 2.0 / RSS 1.0 / Atom, forgiving: many news feeds have small XML mistakes, so the parser recovers.
     * @return list<array{guid:string, title:string, summary:string, url:string, image:?string, published:?string}>
     */
    public static function parse(string $xml): array
    {
        $xml = preg_replace('/^\xEF\xBB\xBF|^\s+/', '', $xml) ?? $xml;
        $doc = new \DOMDocument();
        $doc->recover = true; // keep going past small XML mistakes
        $prev = libxml_use_internal_errors(true);
        $ok = $doc->loadXML($xml, LIBXML_NONET | LIBXML_NOCDATA | LIBXML_NOWARNING | LIBXML_NOERROR | LIBXML_COMPACT);
        libxml_clear_errors();
        libxml_use_internal_errors($prev);
        if (!$ok || !$doc->documentElement) throw new \RuntimeException('This is not a news feed (RSS or Atom).');
        $nodes = $doc->getElementsByTagName('item');
        $atom = $nodes->length === 0;
        if ($atom) $nodes = $doc->getElementsByTagName('entry');
        $out = [];
        foreach ($nodes as $n) {
            /** @var \DOMElement $n */
            $get = static function (string $tag) use ($n): ?\DOMElement {
                foreach ($n->childNodes as $c) if ($c instanceof \DOMElement && ($c->localName === $tag || $c->nodeName === $tag)) return $c;
                return null;
            };
            $title = self::clean($get('title')?->textContent ?? '');
            $link = '';
            if ($atom) {
                foreach ($n->getElementsByTagName('link') as $l) {
                    if (!$l->getAttribute('rel') || $l->getAttribute('rel') === 'alternate') { $link = $l->getAttribute('href'); break; }
                }
            } else {
                $link = trim($get('link')?->textContent ?? '');
            }
            if ($title === '' || !preg_match('#^https?://#i', $link)) continue;
            $descNode = $get('description') ?? $get('summary') ?? $get('encoded');
            $rawDesc = $descNode?->textContent ?? '';
            $image = null;
            foreach (['content', 'thumbnail'] as $m) {
                foreach ($n->getElementsByTagNameNS('http://search.yahoo.com/mrss/', $m) as $mc) { $image = $mc->getAttribute('url') ?: null; if ($image) break 2; }
            }
            if (!$image && ($enc = $get('enclosure')) && str_starts_with((string) $enc->getAttribute('type'), 'image/')) $image = $enc->getAttribute('url');
            if (!$image && preg_match('/<img[^>]+src=["\']([^"\']+)["\']/i', $rawDesc, $m2)) $image = html_entity_decode($m2[1]);
            if ($image && !preg_match('#^https://#i', $image)) $image = null; // only secure pictures
            $date = $get('pubDate')?->textContent ?? $get('published')?->textContent ?? $get('updated')?->textContent ?? $get('date')?->textContent;
            $ts = $date ? strtotime(trim($date)) : false;
            $summary = self::clean($rawDesc);
            // Google News puts the headline (again) and source in the description: drop that copy.
            if ($summary !== '' && (str_starts_with($summary, $title) || str_contains($link, 'news.google.com'))) $summary = '';
            $out[] = [
                'guid' => trim($get('guid')?->textContent ?? $get('id')?->textContent ?? '') ?: $link,
                'title' => mb_substr($title, 0, 300), 'summary' => self::shorten($summary, 280), 'url' => mb_substr($link, 0, 1000),
                'image' => $image ? mb_substr($image, 0, 600) : null,
                'published' => $ts && $ts <= time() + 3600 ? date('Y-m-d H:i:s', $ts) : null,
            ];
            if (count($out) >= 60) break;
        }
        return $out;
    }

    /** v2.3: choices for "delete approved updates after … days" (0 = keep them). */
    public const KEEP_CHOICES = [7, 15, 30, 60, 90, 120, 180, 365, 0];
    /** Collection runs every 30 minutes (Hostinger cron job, minutes 17 and 47). Shown to admins. */
    public const AUTO_CHECK_MINUTES = 30;

    public static function keepApprovedDays(): int
    {
        $d = (int) Settings::text('edu_keep_approved_days');
        return in_array($d, self::KEEP_CHOICES, true) ? $d : 120;
    }

    /**
     * v2.3: deletes items and remembers their links (edu_removed), so the next collection does not bring them back.
     * @param string $where SQL condition on edu_items
     */
    public static function remove(string $where, array $args = []): int
    {
        Db::exec("INSERT IGNORE INTO edu_removed (url_hash) SELECT url_hash FROM edu_items WHERE $where", $args);
        return Db::exec("DELETE FROM edu_items WHERE $where", $args);
    }

    /**
     * Housekeeping after every collection: undecided or rejected items go after 30 days; approved ones after the admin's
     * chosen period (default 120 days, pinned stay). Remembered links are forgotten after 60 days, when feeds no longer
     * list them (items older than 30 days are never collected).
     * @return int approved items removed
     */
    public static function housekeep(): int
    {
        self::remove("status IN ('pending','rejected') AND created_at < NOW() - INTERVAL 30 DAY");
        $days = self::keepApprovedDays();
        $n = $days > 0 ? self::remove("status = 'approved' AND is_pinned = 0 AND COALESCE(decided_at, published_at, created_at) < NOW() - INTERVAL $days DAY") : 0;
        Db::exec('DELETE FROM edu_removed WHERE removed_at < NOW() - INTERVAL 60 DAY');
        return $n;
    }

    private static function store(array $src, array $it, array $blocked): bool
    {
        $hash = sha1($it['url']);
        $hay = ' ' . mb_strtolower($it['title'] . ' ' . $it['summary']) . ' ';
        foreach ($blocked as $w) if ($w !== '' && str_contains($hay, $w)) return false;
        if ((int) $src['education_only'] && !self::isEducation($hay)) return false;
        if ($it['published'] && strtotime($it['published']) < strtotime('-30 days')) return false; // old news is not news
        $title = $it['title'];
        $sourceName = null;
        // Google News titles end with " - Source name"
        if (str_contains($it['url'], 'news.google.com') && preg_match('/^(.*\S)\s+-\s+([^-]{2,60})$/u', $title, $m)) { $title = $m[1]; $sourceName = $m[2]; }
        if (Db::value('SELECT 1 FROM edu_items WHERE url_hash = ? OR (title = ? AND created_at > NOW() - INTERVAL 7 DAY) LIMIT 1', [$hash, $title])) return false;
        if (Db::value('SELECT 1 FROM edu_removed WHERE url_hash = ?', [$hash])) return false; // v2.3: deleted by an admin
        Db::exec('INSERT INTO edu_items (source_id, url_hash, title, summary, url, image_url, source_name, lang, category, published_at)
                  VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)', [
            $src['id'], $hash, $title, $it['summary'] ?: null, $it['url'], $it['image'], $sourceName ?? self::displayName((string) $src['name']),
            self::lang($title, (string) $src['lang']), $src['category'] ?: self::categorize($hay), $it['published'],
        ]);
        return true;
    }

    /** "Dawn (education stories only)" → "Dawn"; "Express Urdu — تعلیم" stays. Shown to readers as the source. */
    public static function displayName(string $name): string
    {
        return trim(preg_replace('/\s*\((?:[^)]*stories only|[^)]*only)\)\s*$/iu', '', $name) ?? $name);
    }

    public static function categorize(string $text): string
    {
        $t = ' ' . mb_strtolower($text) . ' ';
        foreach (self::KEYWORDS as $cat => $words) {
            foreach ($words as $w) {
                $w = mb_strtolower($w);
                // English: whole-word match; Urdu: substring match
                if (preg_match('/[a-z]/', $w) ? preg_match('/(?<![a-z])' . preg_quote(trim($w), '/') . '/u', $t) : str_contains($t, $w)) return $cat;
            }
        }
        return 'general';
    }

    public static function isEducation(string $hay): bool
    {
        foreach (self::EDU_WORDS as $w) {
            if (preg_match('/[a-z]/', $w) ? preg_match('/(?<![a-z])' . preg_quote($w, '/') . '/u', $hay) : str_contains($hay, $w)) return true;
        }
        return false;
    }

    public static function lang(string $text, string $fallback): string
    {
        return preg_match('/[\x{0600}-\x{06FF}]/u', $text) ? 'ur' : ($fallback === 'ur' && !preg_match('/[a-z]{3}/i', $text) ? 'ur' : 'en');
    }

    /** @return list<string> lower-case words/phrases the admin never wants to see */
    public static function blockedWords(): array
    {
        $raw = Settings::text('edu_blocked_words');
        return array_values(array_filter(array_map(static fn ($w) => mb_strtolower(trim($w)), preg_split('/[,\n]+/u', $raw) ?: [])));
    }

    private static function clean(string $html): string
    {
        $t = html_entity_decode(strip_tags(preg_replace('/<(script|style)[^>]*>.*?<\/\1>/is', ' ', $html) ?? ''), ENT_QUOTES | ENT_HTML5, 'UTF-8');
        return trim(preg_replace('/\s+/u', ' ', $t) ?? '');
    }

    private static function shorten(string $t, int $max): string
    {
        return mb_strlen($t) > $max ? rtrim(mb_substr($t, 0, $max - 1)) . '…' : $t;
    }
}
