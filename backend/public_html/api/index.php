<?php
declare(strict_types=1);
// Front controller for https://learnfastacademy.site/api
// Preferred layout: app code OUTSIDE public_html (../../src, ../../config, ../../storage).
// Fallback layout (when files can only be placed inside public_html): public_html/_app/{src,config,storage},
// which is blocked from the web by public_html/.htaccess and _app/.htaccess.
$outside = dirname(__DIR__, 2) . '/src/bootstrap.php';
require is_file($outside) ? $outside : dirname(__DIR__) . '/_app/src/bootstrap.php';
\LFA\App::run();
