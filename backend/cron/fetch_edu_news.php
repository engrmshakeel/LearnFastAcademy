<?php
/**
 * v2.0 Education updates — run every 30 minutes (v2.3; minutes 17 and 47) by a Hostinger cron job (CLI only):
 *   /usr/bin/php /home/u428219400/domains/learnfastacademy.site/public_html/_app/cron/fetch_edu_news.php
 * Reads the active news sources and queues new headlines for admin review. Nothing is published automatically.
 */
declare(strict_types=1);

if (PHP_SAPI !== 'cli') { http_response_code(404); exit; }
require dirname(__DIR__) . '/src/bootstrap.php';

$r = LFA\EduNews::fetchAll(null, 240);
echo '[' . date('Y-m-d H:i:s') . "] edu news: {$r['sources']} source(s) read, {$r['new']} new item(s) waiting for review"
    . ($r['errors'] ? '; problems: ' . implode(' | ', $r['errors']) : '') . PHP_EOL;
