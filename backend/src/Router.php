<?php
declare(strict_types=1);

namespace LFA;

final class Router
{
    /** @var array<int, array{string, string, callable, ?string}> */
    private array $routes = [];

    /** $auth: null = public, 'any' = signed in, 'teacher' | 'student' | 'admin' = role required; 'admin:perm' / 'teacher:perm' also need a v1.6 permission */
    public function add(string $method, string $pattern, callable $handler, ?string $auth = 'any'): void
    {
        $regex = '#^' . preg_replace('#\{(\w+)\}#', '(?P<$1>[^/]+)', $pattern) . '$#';
        $this->routes[] = [$method, $regex, $handler, $auth];
    }

    public function get(string $p, callable $h, ?string $a = 'any'): void { $this->add('GET', $p, $h, $a); }
    public function post(string $p, callable $h, ?string $a = 'any'): void { $this->add('POST', $p, $h, $a); }
    public function put(string $p, callable $h, ?string $a = 'any'): void { $this->add('PUT', $p, $h, $a); }
    public function patch(string $p, callable $h, ?string $a = 'any'): void { $this->add('PATCH', $p, $h, $a); }
    public function delete(string $p, callable $h, ?string $a = 'any'): void { $this->add('DELETE', $p, $h, $a); }

    public function dispatch(Request $req): void
    {
        $methodMismatch = false;
        $method = $req->method === 'HEAD' ? 'GET' : $req->method;
        foreach ($this->routes as [$m, $regex, $handler, $auth]) {
            if (!preg_match($regex, $req->path, $match)) continue;
            if ($m !== $method) { $methodMismatch = true; continue; }
            $req->params = array_filter($match, 'is_string', ARRAY_FILTER_USE_KEY);
            if ($auth !== null) {
                $req->user = Auth::authenticate($req);
                Auth::require($req, $auth === 'any' ? null : $auth);
                // v2.1: someone who signed in with a temporary password from the admin must choose their own first.
                // (Android apps before 2.1 do not know this screen, so they are not blocked; the update notice reaches them.)
                if (!empty($req->user['must_change_password']) && !in_array($req->path, ['/me', '/me/password', '/auth/logout', '/lookups', '/site/config'], true)
                    && !preg_match('#LearnFastAcademy/(1\.\d+|2\.0)\b#', (string) $req->header('user-agent'))) {
                    throw new HttpError(403, 'password_change_required', 'Please choose your own password first.');
                }
                // v2.6: a teacher waiting for approval may look around and take free courses; teacher and admin tools stay locked
                if (Auth::isPendingTeacher($req->user) && (str_starts_with($auth, 'teacher') || str_starts_with($auth, 'admin'))) {
                    throw new HttpError(403, 'approval_pending', 'Your account is waiting for approval by the academy. This opens once you are approved.');
                }
            }
            Auth::$teachWrite = $auth !== null && str_starts_with($auth, 'teacher') && $method !== 'GET';
            $result = $handler($req);
            if ($result !== null) Response::json($result, $method === 'POST' ? 201 : 200);
            elseif (!Response::$sent && !headers_sent()) http_response_code(204);
            return;
        }
        if ($methodMismatch) throw new HttpError(405, 'method_not_allowed', 'Method not allowed.');
        throw HttpError::notFound('Endpoint');
    }
}
