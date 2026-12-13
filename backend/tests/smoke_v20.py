"""v2.0 API checks: Education updates (news feeds in English and Urdu, mandatory admin review, in-app notification only).
Serves its own small RSS feeds on 127.0.0.1:8091, so it does not depend on live news websites.
Run ONLY against a local/staging database, after the other suites.
Usage: LFA_API=http://127.0.0.1:8088/api LFA_ADMIN_PASSWORD=... python3 backend/tests/smoke_v20.py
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

# ---- local feeds
root = tempfile.mkdtemp()
en_feed = f"""<?xml version="1.0" encoding="UTF-8"?><rss version="2.0"><channel><title>Test EN</title>
<item><title>PPSC announces 500 lecturer jobs {stamp}</title><link>https://example.org/jobs-{stamp}</link><description>&lt;p&gt;Apply online by next month.&lt;/p&gt;</description><pubDate>{d(1)}</pubDate></item>
<item><title>MDCAT 2027 test date announced {stamp}</title><link>https://example.org/mdcat-{stamp}</link><description>The entry test will be held in August.</description><pubDate>{d(2)}</pubDate></item>
<item><title>University admissions open for spring {stamp}</title><link>https://example.org/adm-{stamp}</link><pubDate>{d(0)}</pubDate></item>
<item><title>Casino advert about scholarships {stamp}</title><link>https://example.org/spam-{stamp}</link><pubDate>{d(0)}</pubDate></item>
<item><title>Very old scholarship news {stamp}</title><link>https://example.org/old-{stamp}</link><pubDate>{d(45)}</pubDate></item>
<item><title>Cricket team wins the series {stamp}</title><link>https://example.org/cricket-{stamp}</link><pubDate>{d(0)}</pubDate></item>
</channel></rss>"""
ur_feed = f"""<?xml version="1.0" encoding="UTF-8"?><rss version="2.0"><channel><title>Test UR</title>
<item><title>میٹرک کے نتائج کا اعلان {stamp}</title><link>https://example.org/ur-result-{stamp}</link><description>بورڈ نے نتائج جاری کر دیے</description><pubDate>{d(0)}</pubDate></item>
<item><title>یونیورسٹی میں داخلے شروع {stamp}</title><link>https://example.org/ur-adm-{stamp}</link><pubDate>{d(1)}</pubDate></item>
<item><title>بجلی کی قیمت میں اضافہ {stamp}</title><link>https://example.org/ur-power-{stamp}</link><pubDate>{d(0)}</pubDate></item>
</channel></rss>"""
open(os.path.join(root, "en.xml"), "w", encoding="utf-8").write(en_feed)
open(os.path.join(root, "ur.xml"), "w", encoding="utf-8").write(ur_feed)
open(os.path.join(root, "page.html"), "w").write("<html><body>not a feed</body></html>")
class Quiet(http.server.SimpleHTTPRequestHandler):
    def log_message(self, *a): pass
srv = http.server.ThreadingHTTPServer(("127.0.0.1", 8091), functools.partial(Quiet, directory=root))
threading.Thread(target=srv.serve_forever, daemon=True).start()
F = "http://127.0.0.1:8091/"

tok = lambda x: x.get("access_token")
A = tok(call("POST", "/auth/login", json={"identifier": "03184097608", "password": os.environ.get("LFA_ADMIN_PASSWORD", "")}))
if not A: print("admin login failed"); sys.exit(1)
call("PUT", "/admin/settings", A, json={"student_signup_enabled": True, "teacher_signup_enabled": True})
s = call("POST", "/auth/register", json={"name": "Edu Student " + stamp, "phone": "0345" + stamp, "password": "secret123", "role": "student",
                                         "subjects": "Maths", "preferred_timing": "Any", "class_level": "Class 10", "guardian_phone": "03331230001"})
S = tok(s)
t = call("POST", "/admin/teacher-accounts", A, json={"name": "Edu CoAdmin " + stamp, "phone": "0328" + stamp})
call("PATCH", f"/admin/users/{t['id']}", A, json={"extended_access": True})
C = tok(call("POST", "/auth/login", json={"identifier": "0328" + stamp, "password": t["temporary_password"]}))

# ---- sources
src = call("GET", "/admin/edu-sources", A)
check(len(src.get("sources", [])) >= 13 and any(x["lang"] == "ur" for x in src["sources"]) and len(src["categories"]) == 8, "default English + Urdu sources and 8 categories")
call("GET", "/admin/edu-sources", S, expect=403)
for x in src["sources"]:   # keep this test independent of live websites
    call("PATCH", f"/admin/edu-sources/{x['id']}", A, json={"is_active": False})
call("PUT", "/admin/edu-settings", A, json={"blocked_words": "casino, betting"})
call("POST", "/admin/edu-sources", A, expect=422, json={"name": "Bad", "url": "not a link"})
call("POST", "/admin/edu-sources", A, expect=422, json={"name": "Web page", "url": F + "page.html"})
call("POST", "/admin/edu-sources", A, expect=422, json={"name": "Missing", "url": F + "missing.xml"})
call("POST", "/admin/edu-sources", A, expect=422, json={"name": "Bad cat", "url": F + "en.xml", "category": "sports"})
en = call("POST", "/admin/edu-sources", A, json={"name": "Test EN " + stamp, "url": F + "en.xml", "lang": "en", "education_only": True})
check(en.get("new") == 3, f"English feed: 3 queued (blocked word, 45-day-old and non-education items skipped) — got {en.get('new')}")
ur = call("POST", "/admin/edu-sources", A, json={"name": "Test UR " + stamp, "url": F + "ur.xml", "lang": "ur", "education_only": True})
check(ur.get("new") == 2, f"Urdu feed: 2 education items queued — got {ur.get('new')}")
g = call("POST", "/admin/edu-sources", S, expect=403, json={"name": "x", "google_query": "admissions"})

# ---- review is mandatory
check(not [i for i in call("GET", "/edu-news", S)["items"] if stamp in i["title"]], "students see nothing before review")
q = call("GET", "/admin/edu-news?status=pending&q=" + stamp, A)
items = {i["title"].split(" " + stamp)[0]: i for i in q.get("items", [])}
check(q.get("counts", {}).get("pending", 0) >= 5 and len(items) == 5, "5 items waiting for review")
cats = {k: v["category"] for k, v in items.items()}
check(cats.get("PPSC announces 500 lecturer jobs") == "jobs" and cats.get("MDCAT 2027 test date announced") == "tests"
      and cats.get("University admissions open for spring") == "admissions" and cats.get("میٹرک کے نتائج کا اعلان") == "results"
      and cats.get("یونیورسٹی میں داخلے شروع") == "admissions", "categories from English and Urdu keywords: " + str(cats))
check(items["میٹرک کے نتائج کا اعلان"]["lang"] == "ur" and items["PPSC announces 500 lecturer jobs"]["lang"] == "en", "language detected")
check(items["PPSC announces 500 lecturer jobs"]["summary"] == "Apply online by next month.", "summary cleaned of HTML")
call("GET", "/admin/edu-news", C)                                   # co-admin with news.manage
call("PUT", f"/admin/users/{t['id']}/permissions", A, json={"news.manage": False})
call("GET", "/admin/edu-news", C, expect=403)
call("POST", "/admin/edu-news/decide", C, expect=403, json={"approve": [1]})
call("PUT", f"/admin/users/{t['id']}/permissions", A, json={"news.manage": True})
call("POST", "/admin/edu-news/decide", A, expect=422, json={})
ids = lambda *names: [items[n]["id"] for n in names]
r = call("POST", "/admin/edu-news/decide", A, json={"approve": ids("PPSC announces 500 lecturer jobs", "میٹرک کے نتائج کا اعلان", "University admissions open for spring"),
                                                    "reject": ids("MDCAT 2027 test date announced"),
                                                    "categories": {str(items["University admissions open for spring"]["id"]): "scholarships"}})
check(r.get("approved") == 3 and r.get("rejected") == 1, "3 approved, 1 rejected")
pub = [i for i in call("GET", "/edu-news", S)["items"] if stamp in i["title"]]
check(len(pub) == 3 and not any("MDCAT" in i["title"] for i in pub), "students see only approved items")
check(any(i["title"].startswith("University admissions") and i["category"] == "scholarships" for i in pub), "admin changed a category before approving")
check(len([i for i in call("GET", "/edu-news?lang=ur", S)["items"] if stamp in i["title"]]) == 1, "Urdu filter")
check(len([i for i in call("GET", "/edu-news?category=jobs", S)["items"] if stamp in i["title"]]) == 1, "category filter")
check(len(call("GET", "/edu-news?q=" + requests.utils.quote("lecturer jobs " + stamp), S)["items"]) == 1, "search")
pin = call("PATCH", f"/admin/edu-news/{items['میٹرک کے نتائج کا اعلان']['id']}", A, json={"is_pinned": True})
check(pin.get("is_pinned") and call("GET", "/edu-news", S)["items"][0]["id"] == pin["id"], "pinned item first")
call("PATCH", f"/admin/edu-news/{pin['id']}", A, expect=422, json={"category": "sports"})

# ---- in-app notification only (one per approval); apps before 2.0 do not receive it
notes = lambda ua: [n for n in call("GET", "/notifications", S, headers={"User-Agent": ua})["items"] if n["kind"] == "edu_updates"]
web = notes("Mozilla/5.0")
check(len(web) == 1 and web[0]["title"].startswith("🗞 3 new education updates") and web[0]["link"] == "/app/news?tab=edu", "one in-app notification with a count")
check(notes("LearnFastAcademy/1.9 (Android 14; build 9)") == [], "app 1.9 does not get it (it would become a phone notification)")
check(len(notes("LearnFastAcademy/2.0 (Android 14; build 10)")) == 1, "app 2.0 gets it in the in-app inbox")

# ---- reading again adds no duplicates; sources can be switched off and deleted
again = call("POST", "/admin/edu-fetch", A, json={"source_id": en["source"]["id"]})
check(again.get("new") == 0, "no duplicates on the next read")
call("PATCH", f"/admin/edu-sources/{ur['source']['id']}", A, json={"is_active": False})
check(not next(x for x in call("GET", "/admin/edu-sources", A)["sources"] if x["id"] == ur["source"]["id"])["is_active"], "source switched off")
call("POST", "/admin/edu-sources", A, expect=422, json={"name": "Google test", "google_query": "zz-no-such-news-" + stamp})  # no headlines (or offline)
call("DELETE", f"/admin/edu-sources/{en['source']['id']}", A, expect=204)
check(len([i for i in call("GET", "/edu-news", S)["items"] if stamp in i["title"]]) == 3, "approved items stay after deleting the source")
check(any(a["action"] == "edu_news.review" for a in call("GET", "/admin/audit", A)), "review in activity log")
check(call("GET", "/admin/summary", A).get("edu_pending", -1) >= 0, "admin summary shows the review count")

v = call("GET", "/app/version")
check(v.get("latest_version_code", 0) >= 10, "version endpoint offers 2.0 or later")
srv.shutdown()
print(f"\n{len(fails)} failure(s)" if fails else "\nALL v2.0 CHECKS PASSED")
sys.exit(1 if fails else 0)
