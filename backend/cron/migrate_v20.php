<?php
/**
 * Learn Fast Academy v2.0 upgrade — CLI only, safe to run more than once, additive only.
 *  - edu_sources: news feeds (English + Urdu) read every hour by cron/fetch_edu_news.php.
 *  - edu_items:   collected headlines; every item waits for an admin's approval (review is mandatory).
 *  - adds the default sources the first time.
 */
declare(strict_types=1);

if (PHP_SAPI !== 'cli') { http_response_code(404); exit; }
require dirname(__DIR__) . '/src/bootstrap.php';

use LFA\{Db, EduNews};

Db::exec("CREATE TABLE IF NOT EXISTS edu_sources (
  id              BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  name            VARCHAR(160) NOT NULL,
  url             VARCHAR(1000) NOT NULL,
  lang            ENUM('en','ur') NOT NULL DEFAULT 'en',
  category        VARCHAR(20) NULL,
  education_only  TINYINT(1) NOT NULL DEFAULT 0,
  is_active       TINYINT(1) NOT NULL DEFAULT 1,
  last_fetched_at DATETIME NULL,
  last_status     VARCHAR(220) NULL,
  last_new        INT NOT NULL DEFAULT 0,
  created_by      BIGINT UNSIGNED NULL,
  created_at      DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");

Db::exec("CREATE TABLE IF NOT EXISTS edu_items (
  id           BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  source_id    BIGINT UNSIGNED NULL,
  url_hash     CHAR(40) NOT NULL UNIQUE,
  title        VARCHAR(300) NOT NULL,
  summary      VARCHAR(400) NULL,
  url          VARCHAR(1000) NOT NULL,
  image_url    VARCHAR(600) NULL,
  source_name  VARCHAR(160) NULL,
  lang         ENUM('en','ur') NOT NULL DEFAULT 'en',
  category     VARCHAR(20) NOT NULL DEFAULT 'general',
  status       ENUM('pending','approved','rejected') NOT NULL DEFAULT 'pending',
  is_pinned    TINYINT(1) NOT NULL DEFAULT 0,
  published_at DATETIME NULL,
  decided_by   BIGINT UNSIGNED NULL,
  decided_at   DATETIME NULL,
  created_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_edu_status (status, category, lang, published_at),
  INDEX idx_edu_created (created_at),
  FOREIGN KEY (source_id) REFERENCES edu_sources(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");

$added = 0;
if (!(int) Db::value('SELECT COUNT(*) FROM edu_sources')) {
    foreach (EduNews::DEFAULT_SOURCES as [$name, $url, $lang, $cat, $eduOnly]) {
        Db::exec('INSERT INTO edu_sources (name, url, lang, category, education_only) VALUES (?, ?, ?, ?, ?)', [$name, $url, $lang, $cat, $eduOnly]);
        $added++;
    }
}
echo '[' . date('Y-m-d H:i:s') . "] migrate_v20 ok: edu_sources, edu_items, $added default source(s)" . PHP_EOL;
