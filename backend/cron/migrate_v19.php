<?php
/**
 * Learn Fast Academy v1.9 upgrade — CLI only, safe to run more than once, additive only.
 *  - news_posts + news_media: News articles with pictures and videos.
 *  - files.purpose gains news_image and news_video.
 */
declare(strict_types=1);

if (PHP_SAPI !== 'cli') { http_response_code(404); exit; }
require dirname(__DIR__) . '/src/bootstrap.php';

use LFA\Db;

$log = [];
$type = (string) Db::value("SELECT COLUMN_TYPE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'files' AND COLUMN_NAME = 'purpose'");
if (str_starts_with($type, 'enum(')) {
    preg_match_all("/'([^']+)'/", $type, $m);
    $vals = $m[1];
    $add = array_diff(['news_image', 'news_video'], $vals);
    if ($add) {
        $all = array_merge($vals, array_values($add));
        Db::exec('ALTER TABLE files MODIFY purpose ENUM(' . implode(',', array_map(static fn ($v) => "'" . $v . "'", $all)) . ') NOT NULL');
        $log[] = 'files.purpose + ' . implode(', ', $add);
    }
}

Db::exec("CREATE TABLE IF NOT EXISTS news_posts (
  id           BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  title        VARCHAR(190) NOT NULL,
  body         MEDIUMTEXT NULL,
  video_url    VARCHAR(500) NULL,
  is_published TINYINT(1) NOT NULL DEFAULT 0,
  is_pinned    TINYINT(1) NOT NULL DEFAULT 0,
  published_at DATETIME NULL,
  created_by   BIGINT UNSIGNED NULL,
  created_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  INDEX idx_news_pub (is_published, is_pinned, published_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");

Db::exec("CREATE TABLE IF NOT EXISTS news_media (
  post_id BIGINT UNSIGNED NOT NULL,
  file_id BIGINT UNSIGNED NOT NULL,
  seq     INT NOT NULL DEFAULT 0,
  PRIMARY KEY (post_id, file_id),
  INDEX idx_news_media_file (file_id),
  FOREIGN KEY (post_id) REFERENCES news_posts(id) ON DELETE CASCADE,
  FOREIGN KEY (file_id) REFERENCES files(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");

echo '[' . date('Y-m-d H:i:s') . '] migrate_v19 ok: ' . ($log ? implode(', ', $log) . ', ' : '') . 'news_posts, news_media' . PHP_EOL;
