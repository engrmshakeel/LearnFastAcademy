<?php
declare(strict_types=1);

namespace LFA;

define('LFA_ROOT', dirname(__DIR__));

spl_autoload_register(static function (string $class): void {
    if (!str_starts_with($class, 'LFA\\')) return;
    $rel = str_replace('\\', '/', substr($class, 4));
    $file = __DIR__ . '/' . $rel . '.php';
    if (is_file($file)) require $file;
});

date_default_timezone_set('Asia/Karachi');
error_reporting(E_ALL);
ini_set('display_errors', '0');
