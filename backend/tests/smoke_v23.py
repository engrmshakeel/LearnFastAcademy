"""v2.3 API checks: delete all approved / rejected Education updates (typed DELETE), deleted headlines are not collected
again, "keep approved updates for … days" setting, collection schedule info. Serves its own RSS feed on 127.0.0.1:8092.
Run ONLY against a local/staging database, after the other suites.
Usage: LFA_API=http://127.0.0.1:8088/api LFA_ADMIN_PASSWORD=... python3 backend/tests/smoke_v23.py
"""
import os, sys, time, datetime, tempfile, threading, functools, http.server, requests
from email.utils import format_datetime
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

stamp = str(int(time.time()))[-7:]
now = datetime.datetime.now(datetime.timezone.utc)
d = lambda days: format_datetime(now - datetime.timedelta(days=days))
root = tempfile.mkdtemp()
items = "".join(f"<item><title>Board exam result {k} announced {stamp}</title><link>https://example.org/v23-{k}-{stamp}</link><pubDate>{d(0)}</pubDate></item>" for k in range(6))
open(os.path.join(root, "feed.xml"), "w").write(f'<?xml version="1.0"?><rss version="2.0"><channel><title>T</title>{items}</channel></rss>')
class Quiet(http.server.SimpleHTTPRequestHandler):
    def log_message(self, *a): pass
srv = http.server.ThreadingHTTPServer(("127.0.0.1", 8092), functools.partial(Quiet, directory=root))
threading.Thread(target=srv.serve_forever, daemon=True).start()

tok = lambda x: x.get("access_token")
A = tok(call("POST", "/auth/login", json={"identifier": "03184097608", "password": os.environ.get("LFA_ADMIN_PASSWORD", "")}))
if not A: print("admin login failed"); sys.exit(1)
call("PUT", "/admin/settings", A, json={"student_signup_enabled": True})
S = tok(call("POST", "/auth/register", json={"name": "V23 Student " + stamp, "phone": "0347" + stamp, "password": "secret123", "role": "student",
                                             "subjects": "Maths", "preferred_timing": "Any", "class_level": "Class 10", "guardian_phone": "03331230009"}))

# ---- schedule + keep-period info
src = call("GET", "/admin/edu-sources", A)
check(src.get("auto_check_minutes") == 30 and src.get("keep_approved_days") == 120 and 0 in src.get("keep_choices", []), "sources show every-30-minutes schedule and keep period (default 120)")
for x in src.get("sources", []):
    if x["is_active"]: call("PATCH", f"/admin/edu-sources/{x['id']}", A, json={"is_active": False})
s = call("POST", "/admin/edu-sources", A, json={"name": "V23 feed " + stamp, "url": "http://127.0.0.1:8092/feed.xml", "lang": "en"})
check(s.get("new") == 6, "6 test headlines collected")
q = call("GET", "/admin/edu-news?status=pending&q=" + stamp, A)
ids = [i["id"] for i in q.get("items", []) if stamp in i["title"]]
check(len(ids) == 6 and "last_check_at" in q and q.get("keep_approved_days") == 120, "queue lists them with schedule info")
call("POST", "/admin/edu-news/decide", A, json={"approve": ids[:4], "reject": ids[4:]})
call("PATCH", f"/admin/edu-news/{ids[0]}", A, json={"is_pinned": True})
q = call("GET", "/admin/edu-news?status=approved", A)
check(q["counts"]["approved_pinned"] >= 1, "pinned count reported")

# ---- delete all rejected / approved (typed DELETE, server-side permission)
call("POST", "/admin/edu-news/clear", S, json={"status": "rejected", "confirm": "DELETE"}, expect=403)
call("POST", "/admin/edu-news/clear", A, json={"status": "rejected", "confirm": "delete"}, expect=409)
call("POST", "/admin/edu-news/clear", A, json={"status": "pending", "confirm": "DELETE"}, expect=422)
r = call("POST", "/admin/edu-news/clear", A, json={"status": "rejected", "confirm": "DELETE"})
check(r.get("deleted", 0) >= 2, "all rejected deleted")
r = call("POST", "/admin/edu-news/clear", A, json={"status": "approved", "confirm": "DELETE"})
check(r.get("deleted", 0) >= 3, "all approved deleted except pinned")
q = call("GET", "/admin/edu-news?status=approved", A)
check(q["counts"]["approved"] == q["counts"]["approved_pinned"] >= 1 and q["counts"]["rejected"] == 0, "only pinned items are left")
pub = [i["id"] for i in call("GET", "/edu-news", S).get("items", [])]
check(ids[0] in pub and not set(ids[1:]) & set(pub), "students see our pinned item and none of the deleted ones")

# ---- deleted headlines are not collected again
f = call("POST", "/admin/edu-fetch", A, json={})
check(f.get("new") == 0, "deleted headlines are not collected again")
r = call("POST", "/admin/edu-news/clear", A, json={"status": "approved", "confirm": "DELETE", "include_pinned": True})
check(r.get("deleted", 0) >= 1 and call("GET", "/admin/edu-news?status=approved", A)["counts"]["approved"] == 0, "pinned deleted when asked")
check(call("POST", "/admin/edu-fetch", A, json={}).get("new") == 0, "still not collected again")
audit = str(call("GET", "/admin/audit?limit=20", A))
check("edu_news.clear" in audit, "delete-all is in the audit log")

# ---- keep period
call("PUT", "/admin/edu-settings", A, json={"keep_approved_days": 10}, expect=422)
call("PUT", "/admin/edu-settings", S, json={"keep_approved_days": 7}, expect=403)
r = call("PUT", "/admin/edu-settings", A, json={"keep_approved_days": 7})
check(r.get("keep_approved_days") == 7 and "removed" in r, "keep period saved (7 days)")
check(call("GET", "/admin/edu-sources", A).get("blocked_words") is not None, "blocked words untouched by keep save")
r = call("PUT", "/admin/edu-settings", A, json={"keep_approved_days": 0})
check(r.get("keep_approved_days") == 0, "keep forever allowed")
call("PUT", "/admin/edu-settings", A, json={"keep_approved_days": 120})
call("PUT", "/admin/edu-settings", A, json={}, expect=422)
call("DELETE", f"/admin/edu-sources/{s['source']['id']}", A)
for x in src.get("sources", []):
    if x["is_active"]: call("PATCH", f"/admin/edu-sources/{x['id']}", A, json={"is_active": True})

v = call("GET", "/app/version")
check(v.get("latest_version_code", 0) >= 13, "version endpoint offers 2.3 or later")
print("\nFAILURES:", fails if fails else "none")
sys.exit(1 if fails else 0)
