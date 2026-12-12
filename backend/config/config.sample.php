<?php
// Copy to config/config.php on the server (never commit the real file).
return [
    'app_name'    => 'Learn Fast Academy',
    'app_version' => '1.5',
    // v1.4 live online classes: Jitsi Meet server for the video rooms (free public server, or your own Jitsi).
    'live_class_server' => 'https://meet.jit.si',
    // v1.5 in-app live classes with JaaS (jaas.8x8.vc → API keys). Leave empty to keep opening meet.jit.si in the browser.
    'jaas_app_id'      => '',   // vpaas-magic-cookie-…
    'jaas_key_id'      => '',   // vpaas-magic-cookie-…/abc123
    'jaas_private_key' => '',   // the whole -----BEGIN PRIVATE KEY----- … block from the downloaded .pk file
    'base_url'    => 'https://learnfastacademy.site/api',
    'db' => [
        'dsn'  => 'mysql:host=localhost;dbname=uXXXX_lfa;charset=utf8mb4',
        'user' => 'uXXXX_lfa',
        'pass' => 'CHANGE_ME',
    ],
    // 64+ random chars: php -r "echo bin2hex(random_bytes(32));"
    'jwt_secret'        => 'CHANGE_ME_TO_A_LONG_RANDOM_SECRET',
    'access_ttl_sec'    => 3600,            // 1 h access token
    'refresh_ttl_days'  => 60,
    'stream_ttl_sec'    => 6 * 3600,        // signed media URL lifetime
    'storage_dir'       => dirname(__DIR__) . '/storage',
    'max_upload_bytes'  => 2 * 1024 * 1024 * 1024, // 2 GB per file (videos)
    'chunk_bytes'       => 8 * 1024 * 1024,         // 8 MB chunks
    'teacher_signup_code' => 'CHANGE_ME',  // required to self-register as teacher
    'cors_origins'      => ['https://learnfastacademy.site'],
];
