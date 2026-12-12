<?php
declare(strict_types=1);

namespace LFA;

final class Request
{
    public array $params = [];   // route params
    public ?array $user = null;  // authenticated user row
    private ?array $json = null;

    public function __construct(
        public readonly string $method,
        public readonly string $path,
        public readonly array $query,
        public readonly array $headers,
    ) {}

    public static function fromGlobals(): self
    {
        $uri = parse_url($_SERVER['REQUEST_URI'] ?? '/', PHP_URL_PATH) ?: '/';
        // strip the /api prefix so routes are written as /auth/login etc.
        $uri = preg_replace('#^/api#', '', $uri) ?: '/';
        $headers = [];
        foreach ($_SERVER as $k => $v) {
            if (str_starts_with($k, 'HTTP_')) {
                $headers[strtolower(str_replace('_', '-', substr($k, 5)))] = $v;
            }
        }
        if (isset($_SERVER['REDIRECT_HTTP_AUTHORIZATION'])) {
            $headers['authorization'] ??= $_SERVER['REDIRECT_HTTP_AUTHORIZATION'];
        }
        if (isset($_SERVER['CONTENT_TYPE'])) $headers['content-type'] = $_SERVER['CONTENT_TYPE'];
        return new self(strtoupper($_SERVER['REQUEST_METHOD'] ?? 'GET'), rtrim($uri, '/') ?: '/', $_GET, $headers);
    }

    public function header(string $name): ?string
    {
        return $this->headers[strtolower($name)] ?? null;
    }

    /** JSON body (or form fields for multipart requests). */
    public function body(): array
    {
        if ($this->json === null) {
            $ct = $this->header('content-type') ?? '';
            if (str_contains($ct, 'application/json')) {
                $raw = file_get_contents('php://input') ?: '';
                $decoded = $raw === '' ? [] : json_decode($raw, true);
                if (!is_array($decoded)) {
                    throw new HttpError(400, 'bad_json', 'Request body is not valid JSON.');
                }
                $this->json = $decoded;
            } else {
                $this->json = $_POST;
            }
        }
        return $this->json;
    }

    public function input(string $key, mixed $default = null): mixed
    {
        return $this->body()[$key] ?? $default;
    }

    public function int(string $name): int
    {
        return (int) ($this->params[$name] ?? 0);
    }

    public function queryInt(string $name): ?int
    {
        return isset($this->query[$name]) && $this->query[$name] !== '' ? (int) $this->query[$name] : null;
    }

    public function ip(): string
    {
        return $_SERVER['REMOTE_ADDR'] ?? '0.0.0.0';
    }
}
