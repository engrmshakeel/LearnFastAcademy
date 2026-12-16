"""v2.5 Google Play Billing checks with a local stand-in for Google (port 8093): the server confirms purchases with "Google",
unlocks the course, consumes the purchase, refuses cancelled / other-account / reused tokens, and keeps pending ones waiting.
The API server must run with LFA_PLAY_API=http://127.0.0.1:8093 (never on the live server). Needs the openssl command.
Usage: LFA_API=http://127.0.0.1:8088/api LFA_ADMIN_PASSWORD=... python3 backend/tests/smoke_v25_play.py
"""
import os, sys, json, time, hashlib, threading, subprocess, tempfile, http.server, requests
B = os.environ.get("LFA_API", "http://127.0.0.1:8088/api")
fails = []

def call(m, path, tok=None, expect=None, **kw):
    h = kw.pop("headers", {})
    if tok: h["Authorization"] = "Bearer " + tok
    r = requests.request(m, B + path, headers=h, **kw)
    ok = (r.status_code == expect) if expect else r.status_code < 400
    print(f"{'OK ' if ok else 'FAIL'} {m:6} {path[:60]:60} {r.status_code}")
    if not ok:
        print("     ", r.text[:300]); fails.append(f"{m} {path}")
    try: return r.json()
    except Exception: return {}

def check(cond, label):
    print(("OK " if cond else "FAIL") + "  check  " + label)
    if not cond: fails.append(label)

tag = lambda uid: hashlib.sha256(f"lfa-play:{uid}".encode()).hexdigest()[:64]
stamp = str(int(time.time()))[-7:]

# ---- stand-in for Google: OAuth token + purchases.products get / consume
TOKENS, CONSUMED, AUTH_SEEN = {}, [], []
class G(http.server.BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def _send(self, code, obj):
        b = json.dumps(obj).encode(); self.send_response(code); self.send_header("Content-Type", "application/json"); self.end_headers(); self.wfile.write(b)
    def do_POST(self):
        n = int(self.headers.get("Content-Length") or 0); body = self.rfile.read(n).decode()
        if self.path == "/token":
            ok = "grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Ajwt-bearer" in body and "assertion=" in body
            return self._send(200 if ok else 400, {"access_token": "test-access", "expires_in": 3600} if ok else {"error": "bad"})
        if self.path.endswith(":consume"):
            AUTH_SEEN.append(self.headers.get("Authorization"))
            t = self.path.split("/tokens/")[1].split(":")[0]; CONSUMED.append(t)
            if t in TOKENS: TOKENS[t]["consumptionState"] = 1
            return self._send(200, {})
        self._send(404, {})
    def do_GET(self):
        AUTH_SEEN.append(self.headers.get("Authorization"))
        if "/purchases/products/" in self.path:
            t = self.path.split("/tokens/")[1]
            return self._send(200, TOKENS[t]) if t in TOKENS else self._send(404, {"error": {"code": 404}})
        self._send(404, {})
srv = http.server.ThreadingHTTPServer(("127.0.0.1", 8093), G)
threading.Thread(target=srv.serve_forever, daemon=True).start()

tok = lambda x: x.get("access_token")
A = tok(call("POST", "/auth/login", json={"identifier": "03184097608", "password": os.environ.get("LFA_ADMIN_PASSWORD", "")}))
if not A: print("admin login failed"); sys.exit(1)

# ---- a paid course with a Play product, and a student
course = call("POST", "/courses", A, json={"name": "Play Course " + stamp, "price": 4999, "is_published": True, "play_product_id": f"course_web_{stamp}"})
check(course.get("play_product_id") == f"course_web_{stamp}", "course keeps its Google Play product ID")
call("PATCH", f"/courses/{course['id']}", A, json={"play_product_id": "Bad ID!"}, expect=422)
st = call("POST", "/students", A, json={"name": "Play Student " + stamp, "phone": "0351" + stamp})
S = tok(call("POST", "/auth/login", json={"identifier": st["username"], "password": st["temporary_password"]}))
call("POST", "/me/password", S, json={"new_password": "play-pass-1"})
seen = call("GET", f"/courses/{course['id']}", S)
check(seen.get("play_account_tag") == tag(st["id"]) and seen.get("has_access") is False, "student sees the product and their purchase tag")

# ---- not configured yet → clear message, nothing unlocked
pid = f"course_web_{stamp}"
TOKENS["tok-ok-" + stamp] = {"purchaseState": 0, "consumptionState": 0, "orderId": "GPA.1234-" + stamp, "obfuscatedExternalAccountId": tag(st["id"])}
r = call("POST", "/play/purchases", S, json={"product_id": pid, "purchase_token": "tok-ok-" + stamp}, expect=503)
check("not set up" in r.get("error", {}).get("message", str(r)), "clear message when Google Play is not set up")

# ---- set up the service account (stand-in key and token address)
key = tempfile.mktemp()
subprocess.run(["openssl", "genpkey", "-algorithm", "RSA", "-pkeyopt", "rsa_keygen_bits:2048", "-out", key], check=True, capture_output=True)
sa = {"type": "service_account", "client_email": "play@test.iam.gserviceaccount.com", "private_key": open(key).read(), "token_uri": "http://127.0.0.1:8093/token"}
call("PUT", "/admin/integrations/google_play", A, json={"package_name": "site.learnfastacademy.app", "service_account_json": "{\"type\": \"x\"}"}, expect=422)
call("PUT", "/admin/integrations/google_play", A, json={"package_name": "site.learnfastacademy.app", "service_account_json": json.dumps(sa)})
listed = call("GET", "/admin/integrations", A)
body = sa["private_key"].splitlines()[3]
check(body not in json.dumps(listed) and sa["client_email"] not in json.dumps(listed), "service account key is never shown back")

# ---- happy path
r = call("POST", "/play/purchases", S, json={"product_id": pid, "purchase_token": "tok-ok-" + stamp})
check(r.get("granted") is True and r["course"]["has_access"] is True, "paid purchase unlocks the course")
check(("tok-ok-" + stamp) in CONSUMED and all(a == "Bearer test-access" for a in AUTH_SEEN), "purchase consumed with the service account's token")
again = call("POST", "/play/purchases", S, json={"product_id": pid, "purchase_token": "tok-ok-" + stamp})
check(again.get("granted") is True, "reporting the same purchase again is harmless")
en = call("GET", "/admin/enrollments?status=active", A)
items = en if isinstance(en, list) else en.get("items", [])
check(any(e.get("method") == "google_play" and e.get("student_id") == st["id"] for e in items), "admin sees the enrolment paid with Google Play")

# ---- refusals
other = call("POST", "/students", A, json={"name": "Other " + stamp, "phone": "0352" + stamp})
O = tok(call("POST", "/auth/login", json={"identifier": other["username"], "password": other["temporary_password"]}))
call("POST", "/me/password", O, json={"new_password": "play-pass-2"})
call("POST", "/play/purchases", O, json={"product_id": pid, "purchase_token": "tok-ok-" + stamp}, expect=409)       # someone else's token
TOKENS["tok-tag-" + stamp] = {"purchaseState": 0, "consumptionState": 0, "orderId": "GPA.9-" + stamp, "obfuscatedExternalAccountId": tag(st["id"])}
call("POST", "/play/purchases", O, json={"product_id": pid, "purchase_token": "tok-tag-" + stamp}, expect=409)      # tagged for another account
TOKENS["tok-cancel-" + stamp] = {"purchaseState": 1, "consumptionState": 0, "obfuscatedExternalAccountId": tag(other["id"])}
call("POST", "/play/purchases", O, json={"product_id": pid, "purchase_token": "tok-cancel-" + stamp}, expect=422)
TOKENS["tok-used-" + stamp] = {"purchaseState": 0, "consumptionState": 1, "obfuscatedExternalAccountId": tag(other["id"])}
call("POST", "/play/purchases", O, json={"product_id": pid, "purchase_token": "tok-used-" + stamp}, expect=409)
call("POST", "/play/purchases", O, json={"product_id": pid, "purchase_token": "tok-unknown-" + stamp}, expect=422)
call("POST", "/play/purchases", O, json={"product_id": "no_such_product", "purchase_token": "x"}, expect=404)
TOKENS["tok-pend-" + stamp] = {"purchaseState": 2, "consumptionState": 0, "obfuscatedExternalAccountId": tag(other["id"])}
p = call("POST", "/play/purchases", O, json={"product_id": pid, "purchase_token": "tok-pend-" + stamp})
check(p.get("pending") is True and call("GET", f"/courses/{course['id']}", O).get("has_access") is False, "pending payment waits, course stays locked")
TOKENS["tok-pend-" + stamp]["purchaseState"] = 0
p = call("POST", "/play/purchases", O, json={"product_id": pid, "purchase_token": "tok-pend-" + stamp})
check(p.get("granted") is True, "completed pending payment unlocks the course")
call("POST", "/play/purchases", A, json={"product_id": pid, "purchase_token": "tok-x"}, expect=409)              # admins already have access
audit = str(call("GET", "/admin/audit?limit=30", A))
check("course.play_purchase" in audit, "purchases in the audit log")
call("DELETE", "/admin/integrations/google_play", A)
print("\nFAILURES:", fails if fails else "none")
sys.exit(1 if fails else 0)
