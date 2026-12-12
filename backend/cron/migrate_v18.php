<?php
/**
 * Learn Fast Academy v1.8 upgrade — CLI only, safe to run more than once, additive only.
 *  - integration_keys: third-party API keys pasted by the main admin (values encrypted with AES-256-GCM).
 *  - whatsapp_log: invoices, receipts and reports prepared for parents on WhatsApp (who, what, which number, when).
 */
declare(strict_types=1);

if (PHP_SAPI !== 'cli') { http_response_code(404); exit; }
require dirname(__DIR__) . '/src/bootstrap.php';

use LFA\Db;

Db::exec("CREATE TABLE IF NOT EXISTS integration_keys (
  integration VARCHAR(40) NOT NULL,
  field       VARCHAR(40) NOT NULL,
  value_enc   TEXT NOT NULL,
  updated_by  BIGINT UNSIGNED NULL,
  updated_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (integration, field)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");

Db::exec("CREATE TABLE IF NOT EXISTS whatsapp_log (
  id         BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  kind       VARCHAR(20) NOT NULL,
  ref_id     BIGINT UNSIGNED NOT NULL,
  student_id BIGINT UNSIGNED NULL,
  to_phone   VARCHAR(20) NULL,
  sent_by    BIGINT UNSIGNED NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_wa_student (student_id, created_at),
  FOREIGN KEY (student_id) REFERENCES users(id) ON DELETE SET NULL,
  FOREIGN KEY (sent_by) REFERENCES users(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");

echo '[' . date('Y-m-d H:i:s') . '] migrate_v18 ok: integration_keys, whatsapp_log' . PHP_EOL;
