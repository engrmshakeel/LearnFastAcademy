<?php
// Local dev server entry: LFA_CONFIG=/path/to/config.php php -S 127.0.0.1:8088 backend/tests/local_router.php
$_SERVER['SCRIPT_NAME'] = '/api/index.php';
require dirname(__DIR__) . '/public_html/api/index.php';
