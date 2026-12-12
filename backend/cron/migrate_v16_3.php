<?php
/**
 * Learn Fast Academy v1.6 stage 3 upgrade — CLI only, safe to run more than once, additive only.
 *  - fee_records becomes the invoice ledger: invoice_no, paid_amount (partial payments), issued_at, last_payment_at.
 *    Existing records keep their amount and status; every record gets an invoice number, and records already marked
 *    paid get paid_amount = amount so balances stay correct.
 *  - payments: fee payments students submit with a screenshot (Pending Verification until the admin decides).
 */
declare(strict_types=1);

if (PHP_SAPI !== 'cli') { http_response_code(404); exit; }
require dirname(__DIR__) . '/src/bootstrap.php';

use LFA\Db;

$log = [];
$col = static fn (string $t, string $c) => (bool) Db::value(
    'SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?', [$t, $c]);
foreach ([
    'invoice_no' => 'VARCHAR(30) NULL', 'paid_amount' => 'DECIMAL(10,2) NOT NULL DEFAULT 0',
    'issued_at' => 'DATETIME NULL', 'last_payment_at' => 'DATETIME NULL',
] as $c => $def) {
    if (!$col('fee_records', $c)) { Db::exec("ALTER TABLE fee_records ADD COLUMN $c $def"); $log[] = "fee_records.$c"; }
}
if (!Db::value("SELECT 1 FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'fee_records' AND INDEX_NAME = 'uq_fee_invoice'")) {
    Db::exec('ALTER TABLE fee_records ADD UNIQUE KEY uq_fee_invoice (invoice_no)');
    $log[] = 'uq_fee_invoice';
}
$n = Db::exec("UPDATE fee_records SET invoice_no = CONCAT('INV-', REPLACE(period, '-', ''), '-', LPAD(id, 5, '0')) WHERE invoice_no IS NULL");
if ($n) $log[] = "$n invoice number(s)";
$n = Db::exec("UPDATE fee_records SET paid_amount = amount, last_payment_at = COALESCE(last_payment_at, paid_at) WHERE status = 'paid' AND paid_amount = 0");
if ($n) $log[] = "$n paid record(s) balanced";

Db::exec("CREATE TABLE IF NOT EXISTS payments (
  id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  ref VARCHAR(30) NOT NULL UNIQUE,
  student_id BIGINT UNSIGNED NOT NULL, fee_id BIGINT UNSIGNED NULL, batch_id BIGINT UNSIGNED NULL,
  amount DECIMAL(10,2) NOT NULL, method VARCHAR(20) NOT NULL, txn_ref VARCHAR(80) NOT NULL, paid_on DATE NOT NULL,
  proof_file_id BIGINT UNSIGNED NULL, ocr_json TEXT NULL, note VARCHAR(500) NULL,
  status ENUM('pending','approved','rejected') NOT NULL DEFAULT 'pending',
  admin_note VARCHAR(500) NULL, decided_by BIGINT UNSIGNED NULL, decided_at DATETIME NULL, receipt_no VARCHAR(30) NULL UNIQUE,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_pay_status (status, created_at), INDEX idx_pay_student (student_id, created_at), INDEX idx_pay_txn (txn_ref),
  FOREIGN KEY (student_id) REFERENCES users(id) ON DELETE CASCADE,
  FOREIGN KEY (fee_id) REFERENCES fee_records(id) ON DELETE SET NULL,
  FOREIGN KEY (batch_id) REFERENCES batches(id) ON DELETE SET NULL,
  FOREIGN KEY (proof_file_id) REFERENCES files(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");

echo '[' . date('Y-m-d H:i:s') . '] migrate_v16_3 ok: ' . ($log ? implode(', ', $log) : 'tables checked') . PHP_EOL;
