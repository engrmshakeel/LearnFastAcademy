"""End-to-end API smoke test. Run ONLY against a fresh local/staging database: it creates data.
Usage: LFA_API=http://127.0.0.1:8088/api LFA_TEACHER_CODE=TEACH1 python3 backend/tests/smoke_test.py
"""
import requests, json, sys, os, hashlib, io
B = os.environ.get("LFA_API", "http://127.0.0.1:8088/api")
fails = []
def call(m, path, tok=None, expect=None, **kw):
    h = kw.pop("headers", {})
    if tok: h["Authorization"] = "Bearer " + tok
    r = requests.request(m, B + path, headers=h, **kw)
    ok = (r.status_code == expect) if expect else r.status_code < 400
    tag = "OK " if ok else "FAIL"
    print(f"{tag} {m:6} {path:45} {r.status_code}")
    if not ok:
        print("     ", r.text[:400]); fails.append(path)
    try: return r.json()
    except Exception: return r
def atok(x): return x["tokens"]["access_token"] if "tokens" in x else x.get("access_token")
def tok(x): return x["tokens"]["access_token"] if "tokens" in x else x.get("access_token")
import zlib, struct
def payment_png(seed):
    """A tiny valid PNG; different seeds give different bytes (and sha256)."""
    raw = b"".join(b"\x00" + bytes([(seed * 7 + i) % 256, seed % 256, 99]) * 4 for i in range(4))
    def chunk(t, d): return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 4, 4, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b"")
def proof(token, seed, expect=None):
    return call("POST", "/files", token, expect=expect, data={"purpose": "payment"}, files={"file": (f"pay{seed}.png", payment_png(seed), "image/png")})
RECEIPT = "JazzCash\nTransaction Successful\nAmount Rs. 2,500.00\nTo: Learn Fast Academy 0300-0000000\nFrom: Ali Khan\nTID: {tid}\n12/12/2026 10:15 PM"
# v1.3: teacher sign-up needs admin approval by default.
TREG = {"name": "Teacher T", "email": "t@example.test", "phone": "03111111111", "password": "secret123", "role": "teacher",
        "subjects": "Physics, Maths", "preferred_timing": "Evening", "qualification": "MSc Physics", "experience_years": 5}
t = call("POST", "/auth/register", json=TREG)
if not t.get("pending"): print("expected pending teacher", t); fails.append("pending")
# v2.6: a waiting teacher may sign in, but teacher tools stay locked until approval
_pt = tok(call("POST", "/auth/login", json={"identifier": "03111111111", "password": "secret123"}))
call("GET", "/teacher/student-directory", _pt, expect=403)
A = tok(call("POST", "/auth/login", json={"identifier": "03184097608", "password": os.environ.get("LFA_ADMIN_PASSWORD", "")}))
if not A: print("admin login failed (set LFA_ADMIN_PASSWORD)"); sys.exit(1)
me = call("GET", "/me", A)
if not (me.get("user", me).get("is_admin")): print("admin flag missing", json.dumps(me)[:300]); fails.append("is_admin")
ap = call("GET", "/approvals", A)
tid = [u for u in (ap if isinstance(ap, list) else ap["items"]) if u["role"] == "teacher"][0]["id"]
call("POST", f"/approvals/{tid}/approve", A)
T = tok(call("POST", "/auth/login", json={"identifier": "t@example.test", "password": "secret123"}))
if not T: sys.exit(1)
call("POST", "/auth/register", json={"name": "Bad", "email": "x@example.test", "password": "short"}, expect=422)
call("POST", "/auth/register", json=TREG, expect=422)  # duplicate phone
call("GET", "/admin/summary", T, expect=403)
b = call("POST", "/batches", T, json={"name": "Class 9 Evening", "grade": "9", "monthly_fee": 3000})
bid = b["id"]
s1 = call("POST", "/students", T, json={"name": "Ali Khan", "phone": "03001234567", "roll_no": "9-01", "batch_ids": [bid]})
s2 = call("POST", "/students", T, json={"name": "Sara Ahmed", "email": "sara@example.test", "roll_no": "9-02", "batch_ids": [bid]})
call("POST", f"/batches/{bid}/students", T, json={"student_ids": [s1["id"], s2["id"]]})
# v1.5: a teacher's additions wait for the admin
roster0 = call("GET", f"/batches/{bid}/students", T)
if any(x["id"] in (s1["id"], s2["id"]) for x in (roster0 if isinstance(roster0, list) else roster0.get("items", []))):
    print("students added without approval"); fails.append("add_needs_approval")
treqs = call("GET", "/teacher-requests?status=pending&kind=add_student", A)
mine = [q for q in treqs if q["batch_id"] == bid and q["student_id"] in (s1["id"], s2["id"])]
if len(mine) != 2: print("expected 2 add requests (deduped)", treqs); fails.append("add_requests")
for q in mine: call("POST", f"/admin/teacher-requests/{q['id']}/approve", A)
call("POST", f"/admin/teacher-requests/{mine[0]['id']}/approve", A, expect=409)
sub = call("POST", f"/batches/{bid}/subjects", T, json={"name": "Physics"})
ch = call("POST", f"/subjects/{sub['id']}/chapters", T, json={"title": "Forces", "tags": ["newton", "units"]})
S1 = call("POST", "/auth/login", json={"identifier": "9-01", "password": s1["temporary_password"]})
S1 = S1["tokens"]["access_token"] if "tokens" in S1 else S1["access_token"]
S2 = call("POST", "/auth/login", json={"identifier": "sara@example.test", "password": s2["temporary_password"]})
S2 = S2["tokens"]["access_token"] if "tokens" in S2 else S2["access_token"]
# v2.1: a student made by the teacher/admin chooses their own password at first sign-in
call("GET", "/batches", S1, expect=403)                                         # blocked until then
call("POST", "/me/password", S1, json={"new_password": "student-own-1"})
call("POST", "/me/password", S2, json={"new_password": "student-own-2"})
call("GET", "/me", S1); call("GET", "/batches", S1)
call("POST", "/batches", S1, json={"name": "x"}, expect=403)
call("GET", "/me", "garbage", expect=401)
# sessions + attendance
ses = call("POST", f"/batches/{bid}/sessions", T, json={"session_date": "2026-12-10", "start_time": "17:00", "topic": "Newton's laws", "chapter_id": ch["id"]})
roster = call("GET", f"/sessions/{ses['id']}/attendance", T)
call("PUT", f"/sessions/{ses['id']}/attendance", T, json={"records": [{"student_id": s1["id"], "status": "present"}, {"student_id": s2["id"], "status": "late"}]})
call("GET", "/me/attendance", S1)
# files: small pdf upload + chunked upload
pdf = b"%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF\n" + b" " * 2000
f = call("POST", "/files", T, data={"purpose": "material"}, files={"file": ("book.pdf", pdf, "application/pdf")})
m = call("POST", "/materials", T, json={"batch_id": bid, "subject_id": sub["id"], "chapter_id": ch["id"], "kind": "book", "title": "Physics 9", "author": "PTB", "file_id": f["id"],
         "citations": [{"book_title": "Physics 9", "page": 45, "chapter_label": "Ch 3"}]})
call("GET", "/materials?batch_id=%d" % bid, S1)
r = requests.get(B + f"/files/{f['id']}/content", headers={"Authorization": "Bearer " + S1, "Range": "bytes=0-9"}); print("Range", r.status_code, r.content)
su = call("GET", f"/files/{f['id']}/url", S1)
r = requests.get(su["url"].replace("https://learnfastacademy.site/api", B)); print("signed", r.status_code, len(r.content))
data = os.urandom(9 * 1024 * 1024)  # needs 2 chunks
mp4 = b"\x00\x00\x00\x18ftypmp42" + data
up = call("POST", "/uploads", T, json={"purpose": "video", "file_name": "lesson.mp4", "mime": "video/mp4", "total_bytes": len(mp4), "sha256": hashlib.sha256(mp4).hexdigest()})
cb = up["chunk_bytes"]
for i in range(0, (len(mp4) + cb - 1) // cb):
    call("PUT", f"/uploads/{up['upload_id']}/chunks/{i}", T, data=mp4[i*cb:(i+1)*cb], headers={"Content-Type": "application/octet-stream"})
call("GET", f"/uploads/{up['upload_id']}", T)
vf = call("POST", f"/uploads/{up['upload_id']}/complete", T)
v = call("POST", "/videos", T, json={"batch_id": bid, "subject_id": sub["id"], "chapter_id": ch["id"], "title": "Newton's 2nd law", "file_id": vf["id"], "duration_sec": 600,
         "markers": [{"position_sec": 60, "title": "F = ma"}]})
call("GET", f"/videos/{v['id']}", S1)
call("PUT", f"/videos/{v['id']}/progress", S1, json={"position_sec": 120, "completed": False})
# assignment
a = call("POST", "/assignments", T, json={"batch_id": bid, "subject_id": sub["id"], "title": "Exercise 3.1", "due_at": "2026-12-31 20:00:00", "max_marks": 10})
png = b"\x89PNG\r\n\x1a\n" + b"\x00" * 100
import struct, zlib
def mkpng():
    raw = b"\x00\xff\x00\x00"
    def chunk(t, d): return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 1, 1, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b"")
sf = call("POST", "/files", S1, data={"purpose": "submission"}, files={"file": ("p1.png", mkpng(), "image/png")})
sb = call("PUT", f"/assignments/{a['id']}/submission", S1, json={"file_ids": [sf["id"]], "note": "done"})
subs = call("GET", f"/assignments/{a['id']}/submissions", T)
call("POST", f"/submissions/{sb['id']}/review", T, json={"marks": 8, "feedback": "Good"})
call("GET", f"/assignments/{a['id']}", S1)
call("GET", f"/files/{sf['id']}/content", S2, expect=403)
# tests
tt = call("POST", "/tests", T, json={"batch_id": bid, "subject_id": sub["id"], "chapter_id": ch["id"], "title": "Forces quiz", "duration_min": 10, "negative_marking": True, "negative_marks": 0.25})
q1 = call("POST", f"/tests/{tt['id']}/questions", T, json={"qtype": "mcq", "body": "Unit of force?", "options": ["Joule", "Newton", "Watt"], "correct_index": 1, "marks": 1, "topic_tag": "units",
          "citations": [{"book_title": "Physics 9", "material_id": m["id"], "page": 45}]})
call("PATCH", f"/questions/{q1['id']}", T, json={"explanation": "N = kg·m/s²"})
csv = "type,question,option_a,option_b,option_c,option_d,option_e,correct,marks,explanation,topic,book_title,page\nmcq,F = ?,ma,mv,m/a,,,A,2,Newton 2nd law,newton,Physics 9,46\nshort,Symbol of force?,,,,,,F|f,1,,units,,\nmcq,broken,only one,,,,,A,1,,,,\n"
rep = call("POST", f"/tests/{tt['id']}/import", T, json={"format": "csv", "content": csv, "mode": "append", "dry_run": True})
print("   dry run:", {k: rep.get(k) for k in ("valid_count", "error_count", "errors")})
csv_ok = "\n".join(csv.strip().split("\n")[:3]) + "\n"
rep = call("POST", f"/tests/{tt['id']}/import", T, json={"format": "csv", "content": csv_ok, "mode": "append", "dry_run": False})
print("   imported:", rep.get("imported"))
qs = call("GET", f"/tests/{tt['id']}/questions", T); print("   questions:", len(qs), [q["seq"] for q in qs])
call("PATCH", f"/tests/{tt['id']}", T, json={"is_published": True})
call("GET", f"/tests?batch_id={bid}", S1)
call("GET", f"/tests/{tt['id']}/questions", S1, expect=403)
for tok, picks in ((S1, {0: 1, 1: 0, 2: "f"}), (S2, {0: 0, 1: 1, 2: "x"})):
    at = call("POST", f"/tests/{tt['id']}/attempts", tok)
    assert "correct_index" not in json.dumps(at["questions"]), "answer key leaked!"
    ans = []
    for i, q in enumerate(at["questions"]):
        p = picks[i if q["qtype"] == "mcq" else 2] if q["qtype"] == "mcq" else picks[2]
        ans.append({"question_id": q["id"], "selected_index": p} if q["qtype"] == "mcq" else {"question_id": q["id"], "answer_text": p})
    call("PUT", f"/attempts/{at['attempt_id']}/answers", tok, json={"answers": ans})
    res = call("POST", f"/attempts/{at['attempt_id']}/submit", tok, json={"answers": ans})
    print("   result:", {k: res.get(k) for k in ("score", "max_score", "percent", "correct", "wrong", "xp", "rank_in_test")})
    call("POST", f"/attempts/{at['attempt_id']}/submit", tok, json={"answers": ans}, expect=201)  # idempotent re-submit
    call("GET", f"/attempts/{at['attempt_id']}", tok)
rs = call("GET", f"/tests/{tt['id']}/results", T)
print("   ranks:", [(x["name"], x["rank_in_test"], x["percent"]) for x in rs["attempts"]])
r = requests.get(B + f"/tests/{tt['id']}/results/export", headers={"Authorization": "Bearer " + T}); print("results csv", r.status_code, r.text[:120].replace("\n", " | "))
r = requests.get(B + f"/tests/{tt['id']}/export?format=json&answers=1", headers={"Authorization": "Bearer " + T}); print("export json", r.status_code, r.text[:100])
call("GET", f"/students/{s1['id']}/scoreboard", S1)
call("GET", f"/students/{s2['id']}/scoreboard", S1, expect=403)
call("GET", f"/students/{s1['id']}/history", S1)
imp = call("GET", f"/students/{s2['id']}/improvement", S2); print("   weak:", json.dumps(imp.get("weak_topics"))[:300])
call("PATCH", "/me", S2, json={"show_full_name": False, "handle": "StarS"})
lb = call("GET", f"/leaderboard?scope=batch&batch_id={bid}&metric=points", S1); print("   lb:", [(e["display_name"], e["rank"], e["points"], e["is_me"]) for e in lb["entries"]])
call("GET", f"/leaderboard?scope=test&batch_id={bid}&test_id={tt['id']}", S1)
call("GET", f"/leaderboard?scope=subject&batch_id={bid}&subject_id={sub['id']}&metric=accuracy", S1)
ins = call("GET", f"/batches/{bid}/insights", T); print("   insights overview:", ins.get("overview"))
# notices, fees, doubts
call("POST", "/notices", T, json={"batch_id": bid, "category": "holiday", "title": "Closed Friday", "body": "No class", "event_at": "2026-12-25 00:00:00", "is_pinned": True})
call("GET", "/notices", S1)
# v1.6: teachers see fees read-only; only the admin changes them
call("PUT", "/fees", T, expect=403, json={"batch_id": bid, "student_id": s1["id"], "period": "2026-12", "amount": 3000, "status": "paid"})
call("PUT", "/fees", A, json={"batch_id": bid, "student_id": s1["id"], "period": "2026-12", "amount": 3000, "status": "paid"})
print("   fees:", call("GET", f"/fees?batch_id={bid}&period=2026-12", T))
print("   myfees:", call("GET", "/fees", S1))
d = call("POST", f"/chapters/{ch['id']}/doubts", S1, json={"title": "F=ma?", "body": "Why mass?"})
call("POST", f"/doubts/{d['id']}/replies", T, json={"body": "Inertia."})
print("   doubts:", call("GET", f"/chapters/{ch['id']}/doubts", S1))
call("PATCH", f"/doubts/{d['id']}", S1, json={"is_resolved": True})
call("GET", f"/chapters/{ch['id']}/content", S1)
# ---- v1.3: discussion room, access rules, student approval, admin users ----
m1 = call("POST", "/discussions", S1, json={"batch_id": bid, "body": "Hello class!"})
m2 = call("POST", "/discussions", T, json={"batch_id": bid, "body": "Welcome", "reply_to": m1["id"]})
call("POST", f"/discussions/{m2['id']}/pin", T)
dl = call("GET", f"/discussions?batch_id={bid}", S2)
if len(dl["messages"]) != 2 or not dl["can_post"]: fails.append("discussion list")
if call("GET", f"/discussions?batch_id={bid}&after_id={m1['id']}", S1)["messages"][0]["id"] != m2["id"]: fails.append("after_id")
call("DELETE", f"/discussions/{m2['id']}", S1, expect=403)
call("DELETE", f"/discussions/{m1['id']}", S1)
call("PUT", "/admin/settings", A, json={"discussion_students_can_post": False, "student_approval_required": True})
call("POST", "/discussions", S1, json={"batch_id": bid, "body": "x"}, expect=403)
st = call("POST", "/auth/register", json={"name": "New Kid", "phone": "03222222222", "password": "secret123", "subjects": "Maths",
          "preferred_timing": "Morning", "class_level": "9", "guardian_phone": "03333333333", "parent_name": "Mr Kid"})
# v1.4: students always go straight to their panel (the old approval switch is ignored); classes need approval instead
if st.get("pending") or not atok(st): fails.append("student signs in at once")
NK = atok(call("POST", "/auth/login", json={"identifier": "03222222222", "password": "secret123"}))
nkid = call("GET", "/me", NK)["id"]
if call("GET", "/batches", NK): fails.append("new student has no classes yet")
call("GET", f"/materials?batch_id={bid}", NK, expect=403)
call("PUT", "/admin/settings", A, json={"students_access_enabled": False})
call("GET", "/me", S1, expect=403)
call("POST", "/auth/login", json={"identifier": "9-01", "password": "student-own-1"}, expect=403)
call("PUT", "/admin/settings", A, json={"students_access_enabled": True, "student_signup_enabled": False, "discussion_students_can_post": True})
call("POST", "/auth/register", json={"name": "Z", "phone": "03444444444", "password": "secret123", "subjects": "x", "preferred_timing": "x",
     "class_level": "9", "guardian_phone": "03333333333"}, expect=403)
print("   summary:", call("GET", "/admin/summary", A))
us = call("GET", "/admin/users?role=student", A)
uid = (us if isinstance(us, list) else us["items"])[0]["id"]
call("PATCH", f"/admin/users/{uid}", A, json={"is_active": False})
call("PATCH", f"/admin/users/{uid}", A, json={"is_active": True})
rp = call("POST", f"/admin/users/{uid}/reset-password", A)
# v2.1: after a reset the student chooses a new password before using the app again
tok_of = {st["user"]["id"]: NK, s1["id"]: S1, s2["id"]: S2}
check_reset = rp.get("temporary_password") and rp.get("username")
if not check_reset: fails.append("reset gives username + temporary password")
if uid in tok_of: call("POST", "/me/password", tok_of[uid], json={"new_password": "after-reset-1"})
call("GET", f"/admin/users/{tid}", A)
# ---- v1.4: co-admin, teacher contacts, live classes, ad leads ----
T2REG = dict(TREG, name="Teacher Two", email="t2@example.test", phone="03121212121")
call("POST", "/auth/register", json=T2REG)
t2id = [u for u in call("GET", "/approvals", A) if u["role"] == "teacher"][0]["id"]
call("POST", f"/approvals/{t2id}/approve", A)
T2 = atok(call("POST", "/auth/login", json={"identifier": "t2@example.test", "password": "secret123"}))
call("GET", "/admin/summary", T2, expect=403)
call("PATCH", f"/admin/users/{t2id}", A, json={"extended_access": True})
if not call("GET", "/me", T2).get("is_admin"): fails.append("co-admin flag")
call("GET", "/admin/summary", T2)
call("PATCH", f"/admin/users/{tid}", T2, json={"extended_access": True}, expect=403)   # only the main admin grants access
call("PATCH", f"/admin/users/{me['id']}", T2, json={"name": "Hacked"}, expect=403)   # cannot touch the main admin
call("PATCH", f"/admin/users/{t2id}", T2, json={"extended_access": False}, expect=403)
call("PATCH", f"/admin/users/{s2['id']}", A, json={"extended_access": True}, expect=422)  # students never
call("PATCH", f"/admin/users/{t2id}", A, json={"extended_access": False})
call("GET", "/admin/summary", T2, expect=403)
tc = call("GET", "/me/teachers", S1)
if not (tc["contact_visible"] and tc["teachers"] and tc["teachers"][0]["phone"]): fails.append("teacher contacts")
call("PUT", "/admin/settings", A, json={"teacher_contact_visible": False})
tc = call("GET", "/me/teachers", S1)
if tc["contact_visible"] or tc["teachers"][0]["phone"] or tc["teachers"][0]["whatsapp"]: fails.append("teacher contacts hidden")
call("PUT", "/admin/settings", A, json={"teacher_contact_visible": True})
import datetime
later = (datetime.datetime.now() + datetime.timedelta(days=2)).strftime("%Y-%m-%d %H:%M:%S")
lc1 = call("POST", "/live-classes", T, json={"batch_id": bid, "title": "Forces revision", "starts_at": later, "duration_min": 45})
call("POST", f"/live-classes/{lc1['id']}/join", S1, expect=409)
call("POST", f"/live-classes/{lc1['id']}/join", T, expect=409)  # too early
call("POST", "/live-classes", S1, json={"batch_id": bid, "title": "x", "start_now": True}, expect=403)
call("POST", "/live-classes", T, json={"batch_id": bid, "title": "No time"}, expect=422)
lc2 = call("POST", "/live-classes", T, json={"batch_id": bid, "title": "Doubt clinic", "start_now": True})
up = call("GET", f"/live-classes?batch_id={bid}", S1)
if not (up and up[0]["status"] == "live" and up[0]["can_join"] and len(up) == 2): fails.append("live list")
j = call("POST", f"/live-classes/{lc2['id']}/join", S1)
if not ("meet.jit.si/LearnFastAcademy-" in j.get("url", "") or (j.get("embed") and "8x8.vc/" in j["url"])) or "Ali" not in j.get("display_name", ""): fails.append("join url")
sh = call("GET", f"/live-classes/{lc2['id']}", T)
if [a["name"] for a in sh["attendees"]] != ["Ali Khan"] or [a["name"] for a in sh["absent"]] != ["Sara Ahmed"]: fails.append("live attendance")
call("PATCH", f"/live-classes/{lc1['id']}", T, json={"title": "Forces revision 2", "duration_min": 500})
call("POST", f"/live-classes/{lc2['id']}/end", T)
call("POST", f"/live-classes/{lc2['id']}/join", S1, expect=409)
if len(call("GET", f"/live-classes?scope=past&batch_id={bid}", S1)) != 1: fails.append("live past")
if not any("Doubt clinic" in n["title"] for n in call("GET", "/notices", S1)): fails.append("live notice")
call("PUT", "/admin/settings", A, json={"live_classes_enabled": False})
call("GET", "/live-classes", S1, expect=403)
call("GET", "/live-classes", T)
call("PUT", "/admin/settings", A, json={"live_classes_enabled": True})
call("DELETE", f"/live-classes/{lc1['id']}", T)
sc = call("GET", "/site/config")
if sc.get("tiktok_pixel_id") is not None or not sc.get("lead_forms_enabled"): fails.append("site config")
FT = {"kind": "find_tutor", "name": "Parent P", "phone": "0300-5555555", "city": "Lahore", "class_level": "8", "subjects": "Maths, English",
      "mode": "home", "utm_source": "tiktok", "utm_campaign": "dec", "ttclid": "abc123"}
call("POST", "/leads", json=FT)
call("POST", "/leads", json=dict(FT, city=""), expect=422)
call("POST", "/leads", json=dict(FT, name="Bot", phone="03009999999", website="http://spam"))  # honeypot: accepted, not stored
call("POST", "/leads", json={"kind": "become_tutor", "name": "Tutor Q", "phone": "03017777777", "city": "Karachi",
     "subjects": "Physics", "qualification": "BS Physics", "experience_years": 2, "mode": "online"})
call("GET", "/admin/leads", S1, expect=403)
ls = call("GET", "/admin/leads", A)
if len(ls) != 2 or ls[0]["status"] != "new": fails.append("leads list")
call("GET", "/admin/leads?kind=become_tutor&q=Karachi", A)
call("PATCH", f"/admin/leads/{ls[0]['id']}", A, json={"status": "contacted", "admin_note": "Called"})
csv = call("GET", "/admin/leads/export", A)
if "ttclid" not in getattr(csv, "text", ""): fails.append("leads csv")
call("PUT", "/admin/site-settings", A, json={"tiktok_pixel_id": "bad id!"}, expect=422)
call("PUT", "/admin/site-settings", A, json={"tiktok_pixel_id": "cq1a2b3c4d5e6f7g"})
if call("GET", "/site/config").get("tiktok_pixel_id") != "CQ1A2B3C4D5E6F7G": fails.append("pixel id")
call("PUT", "/admin/settings", A, json={"lead_forms_enabled": False})
call("POST", "/leads", json=dict(FT, phone="03004444444"), expect=403)
call("PUT", "/admin/settings", A, json={"lead_forms_enabled": True})
if call("GET", "/app/version").get("latest_version_code", 0) < 7: fails.append("version")  # v1.7+
# ---- v1.4: paid courses ----
call("POST", "/courses", T, json={"name": "x"}, expect=403)                      # teachers cannot create courses
call("POST", "/courses", A, json={"name": "Bad", "price": -5}, expect=422)
crs = call("POST", "/courses", A, json={"name": "Matric Physics Crash Course", "grade": "10", "price": 2500, "access_days": 30,
     "description": "All chapters with video lessons and notes."})
cid = crs["id"]
if crs["is_published"] or crs["price"] != 2500: fails.append("course create")
call("POST", f"/batches/{cid}/subjects", T, json={"name": "Physics"}, expect=403)  # a teacher only works in classes given to them
csub = call("POST", f"/batches/{cid}/subjects", A, json={"name": "Physics", "teacher_id": tid})
if not any(x["id"] == cid and x["is_course"] for x in call("GET", "/batches", T)): fails.append("course batch for its subject teacher")
cch = call("POST", f"/subjects/{csub['id']}/chapters", T, json={"title": "Waves"})
cvid = call("POST", "/videos", T, json={"batch_id": cid, "subject_id": csub["id"], "chapter_id": cch["id"], "title": "Waves lesson 1", "file_id": vf["id"], "duration_sec": 300})
cmat = call("POST", "/materials", T, json={"batch_id": cid, "subject_id": csub["id"], "chapter_id": cch["id"], "kind": "note", "title": "Waves notes", "file_id": f["id"]})
if call("GET", "/courses", S1): fails.append("unpublished course visible")
call("GET", f"/courses/{cid}", S1, expect=404)
call("PATCH", f"/courses/{cid}", A, json={"is_published": True})
cl = call("GET", "/courses", S1)
if len(cl) != 1 or cl[0]["my_status"] != "none" or cl[0]["has_access"] or cl[0]["video_count"] != 1: fails.append("course catalog")
cd = call("GET", f"/courses/{cid}", S1)
if cd["outline"][0]["chapters"][0]["videos"] != ["Waves lesson 1"] or "file_id" in json.dumps(cd["outline"]): fails.append("course outline")
call("GET", f"/videos/{cvid['id']}", S1, expect=403)                              # locked before paying
call("GET", f"/materials?batch_id={cid}", S1, expect=403)
call("GET", f"/files/{f['id']}/url", S1)                                          # (file also used by the open batch)
call("POST", f"/courses/{cid}/enroll", S1, json={"method": "jazzcash", "txn_ref": "TX111"}, expect=422)  # v1.5: screenshot required
call("POST", f"/courses/{cid}/enroll", S1, json={"method": "jazzcash", "txn_ref": "TX111", "proof_file_id": f["id"]}, expect=422)  # not a payment upload
call("POST", f"/courses/{cid}/enroll", S1, json={"method": "jazzcash", "txn_ref": "TX111", "proof_file_id": proof(S1, 1)["id"]})
pf1 = proof(S1, 2)
cd = call("POST", f"/courses/{cid}/enroll", S1, json={"method": "jazzcash", "proof_file_id": pf1["id"],
          "ocr_text": RECEIPT.format(tid="TX112")})  # updates the waiting request; the ID is read from the screenshot
if cd["my_status"] != "pending" or cd["my_request"]["txn_ref"] != "TX112": fails.append("enrol pending")
call("GET", f"/videos/{cvid['id']}", S1, expect=403)                              # still locked while pending
call("POST", f"/courses/{cid}/enroll", T, json={"free_request": True}, expect=409)  # T teaches this course
call("GET", "/admin/enrollments", T, expect=403)
call("PUT", "/admin/site-settings", A, json={"course_payment_instructions": "JazzCash 0300-0000000 (Learn Fast Academy). Send the transaction ID."})
if "JazzCash" not in (call("GET", f"/courses/{cid}", S1).get("payment_instructions") or ""): fails.append("payment instructions")
if call("GET", "/admin/summary", A).get("enrollments_pending") != 1: fails.append("summary enrolments")
en = call("GET", "/admin/enrollments?status=pending", A)
if len(en) != 1 or en[0]["student_name"] != "Ali Khan" or en[0]["amount"] != 2500: fails.append("enrolment list")
ck = en[0].get("checks") or {}
if not (ck.get("amount_matches") and ck.get("account_matches") and ck.get("ref_on_receipt") and not ck.get("duplicate_ref")
        and en[0]["proof_file_id"] == pf1["id"] and en[0]["requester_role"] == "student"): fails.append("payment checks"); print("    ", en[0])
call("GET", f"/files/{pf1['id']}/url", A)                                           # admin opens the screenshot
call("GET", f"/files/{pf1['id']}/url", S1)                                          # the payer too
call("GET", f"/files/{pf1['id']}/url", T, expect=403)                               # teachers do not
call("GET", f"/files/{pf1['id']}/url", S2, expect=403)
ap1 = call("POST", f"/admin/enrollments/{en[0]['id']}/approve", A, json={})
if ap1["status"] != "active" or not ap1["expires_at"]: fails.append("approve")
call("POST", f"/admin/enrollments/{en[0]['id']}/approve", A, json={}, expect=409)
call("GET", f"/videos/{cvid['id']}", S1)                                         # unlocked
call("GET", f"/materials?batch_id={cid}", S1)
if not any(x["id"] == cid for x in call("GET", "/batches", S1)): fails.append("course in student batches")
c1 = call("GET", f"/courses/{cid}", S1)
if c1["my_status"] != "active" or not c1["has_access"] or not c1["my_expires_at"]: fails.append("course active")
call("POST", f"/courses/{cid}/enroll", S1, json={"method": "jazzcash", "txn_ref": "TX113"}, expect=409)  # already enrolled
# expiry: push access into the past, the lessons lock again
import subprocess
def sql(q): subprocess.run(["mysql", "-uroot", os.environ.get("LFA_DB", "lfa"), "-e", q], check=False)
if os.environ.get("LFA_LOCAL_DB"):
    sql(f"UPDATE batch_students SET access_until = NOW() - INTERVAL 1 MINUTE WHERE batch_id = {cid}")
    call("GET", f"/videos/{cvid['id']}", S1, expect=403)
    if call("GET", f"/courses/{cid}", S1)["my_status"] != "expired": fails.append("course expired")
    rn = call("POST", f"/courses/{cid}/enroll", S1, json={"method": "easypaisa", "txn_ref": "EP9", "proof_file_id": proof(S1, 3)["id"]})  # renew
    rid = call("GET", "/admin/enrollments?status=pending", A)[0]["id"]
    call("POST", f"/admin/enrollments/{rid}/approve", A, json={"days": 7})
    call("GET", f"/videos/{cvid['id']}", S1)
# reject / revoke / direct enrol for the second student
call("POST", f"/courses/{cid}/enroll", S2, json={"method": "bank", "txn_ref": "TX112", "proof_file_id": proof(S2, 2)["id"]})  # same ID + same picture
dup = call("GET", "/admin/enrollments?status=pending", A)[0]["checks"]
if not (dup["duplicate_ref"] and dup["duplicate_image"]): fails.append("duplicate payment"); print("    ", dup)
rj = call("GET", "/admin/enrollments?status=pending", A)[0]
call("POST", f"/admin/enrollments/{rj['id']}/reject", A, json={"admin_note": "Payment not received"})
if call("GET", f"/courses/{cid}", S2)["my_status"] != "rejected": fails.append("reject")
de = call("POST", f"/courses/{cid}/students", A, json={"student_id": s2["id"]})
if de["status"] != "active" or de["method"] != "admin": fails.append("direct enrol")
call("GET", f"/videos/{cvid['id']}", S2)
call("POST", f"/admin/enrollments/{de['id']}/revoke", A)
call("GET", f"/videos/{cvid['id']}", S2, expect=403)
call("DELETE", f"/courses/{cid}", A, expect=409)                                    # has enrolments → archive instead
call("PUT", "/admin/settings", A, json={"courses_enabled": False})
call("GET", "/courses", S1, expect=403)
call("PUT", "/admin/settings", A, json={"courses_enabled": True})
free = call("POST", "/courses", A, json={"name": "Free intro", "price": 0, "is_published": True})
fc = call("POST", f"/courses/{free['id']}/enroll", S2, json={})
if fc["my_status"] != "active" or fc["my_expires_at"] is not None: fails.append("free course")
call("PATCH", f"/courses/{free['id']}", A, json={"is_archived": True})
call("DELETE", f"/courses/{free['id']}", A, expect=409)
# ---- v1.4: class catalog, join requests, per-student subject teachers, teacher scoping ----
c10 = call("POST", "/batches", A, json={"name": "Class 10 Morning", "grade": "10", "monthly_fee": 4000, "time_slot": "9-11 AM", "location_note": "House 5"})["id"]
mth = call("POST", f"/batches/{c10}/subjects", A, json={"name": "Maths", "teacher_id": tid})
chm = call("POST", f"/batches/{c10}/subjects", A, json={"name": "Chemistry", "teacher_id": t2id})
if mth["teacher_name"] != "Teacher T": fails.append("subject teacher")
call("POST", f"/batches/{c10}/subjects", A, json={"name": "Bad", "teacher_id": nkid}, expect=422)   # students cannot teach
cat = call("GET", "/classes", NK)
k10 = [c for c in cat if c["id"] == c10]
if not k10 or k10[0]["my_status"] != "none" or k10[0]["has_access"] or k10[0]["location_note"] or [x["teacher_name"] for x in k10[0]["subjects"]] != ["Teacher Two", "Teacher T"]:  # Chemistry, Maths
    fails.append("class catalog")
if any(c["id"] == cid for c in cat): fails.append("courses are not classes")
call("GET", f"/batches/{c10}", NK, expect=403)
call("POST", f"/classes/{c10}/join", NK, json={"method": "jazzcash"}, expect=422)    # v1.5: screenshot required
call("POST", f"/classes/{c10}/join", NK, json={}, expect=422)                        # no "pay later" for a class with a fee
call("POST", f"/classes/{c10}/join", NK, json={"method": "cash", "proof_file_id": proof(NK, 10)["id"]}, expect=422)  # no cash
jr = call("POST", f"/classes/{c10}/join", NK, json={"method": "easypaisa", "txn_ref": "EP-10", "proof_file_id": proof(NK, 11)["id"]})
if jr["my_status"] != "pending": fails.append("join pending")
if jr["my_request"]["amount"] != 4000 or jr["my_request"]["txn_ref"] != "EP-10": fails.append("join with fee")
call("POST", f"/classes/{c10}/join", T, json={}, expect=403)
call("GET", "/admin/enrollments?kind=class", T, expect=403)
if any(u["id"] == nkid for u in call("GET", "/students", T)): fails.append("teacher sees unassigned student")
ce = call("GET", "/admin/enrollments?kind=class&status=pending", A)
if len(ce) != 1 or ce[0]["kind"] != "class" or ce[0]["course_name"] != "Class 10 Morning": fails.append("class request list")
if call("GET", "/admin/enrollments?kind=course&status=pending", A): fails.append("kind filter")
opts = call("GET", f"/classes/{c10}", A)["teacher_options"]
if not {tid, t2id} <= {o["id"] for o in opts}: fails.append("teacher options")
call("POST", f"/admin/enrollments/{ce[0]['id']}/approve", A, json={"teachers": [{"subject_id": chm["id"], "teacher_id": nkid}]}, expect=422)
call("POST", f"/admin/enrollments/{ce[0]['id']}/approve", A, json={"teachers": [{"subject_id": chm["id"], "teacher_id": tid}]})
mine = call("GET", f"/classes/{c10}", NK)
if mine["my_status"] != "active" or not mine["has_access"] or mine["location_note"] != "House 5" or [x["teacher_name"] for x in mine["subjects"]] != ["Teacher T", "Teacher T"]:
    fails.append("class approved"); print("    ", mine)
if not any(b["id"] == c10 for b in call("GET", "/batches", NK)): fails.append("class in student batches")
mt = call("GET", "/me/teachers", NK)["teachers"]
if [t["name"] for t in mt] != ["Teacher T"]: fails.append("my subject teachers"); print("    ", mt)
call("POST", f"/classes/{c10}/join", NK, json={}, expect=409)
# teacher scoping: T teaches both subjects to the new student, Teacher Two none
if not any(b["id"] == c10 for b in call("GET", "/batches", T)): fails.append("teacher sees class")
if [u["id"] for u in call("GET", f"/batches/{c10}/students", T)] != [nkid]: fails.append("teacher roster")
if not any(u["id"] == nkid for u in call("GET", "/students", T)): fails.append("teacher student list")
if call("GET", f"/batches/{c10}/students", T2) != []: fails.append("other teacher roster empty")
call("GET", f"/batches/{bid}/students", T2, expect=403)                              # not their class
call("GET", f"/students/{nkid}/scoreboard", T2, expect=403)
call("GET", f"/students/{nkid}/scoreboard", T)
call("PATCH", f"/subjects/{chm['id']}", T2, json={"teacher_id": t2id}, expect=403)   # only the admin changes classes
call("POST", f"/batches/{c10}/students", T, json={"student_ids": [s1["id"]]})        # v1.5: becomes a request
if not any(q["student_id"] == s1["id"] and q["batch_id"] == c10 for q in call("GET", "/teacher-requests?status=pending", T)): fails.append("add request")
if any(u["id"] == s1["id"] for u in call("GET", f"/batches/{c10}/students", A)): fails.append("added without approval")
st_t = call("PUT", f"/admin/users/{nkid}/teachers", A, json={"batch_id": c10, "teachers": [{"subject_id": chm["id"], "teacher_id": t2id}]})
cls = [c for c in st_t["classes"] if c["id"] == c10][0]
if [(x["name"], x["my_teacher_name"]) for x in cls["subjects"]] != [("Chemistry", "Teacher Two"), ("Maths", "Teacher T")] and \
   [(x["name"], x["my_teacher_name"]) for x in cls["subjects"]] != [("Maths", "Teacher T"), ("Chemistry", "Teacher Two")]: fails.append("change student teacher"); print("    ", cls)
if [u["id"] for u in call("GET", f"/batches/{c10}/students", T2)] != [nkid]: fails.append("teacher two roster")
call("GET", f"/students/{nkid}/scoreboard", T2)
call("PUT", f"/admin/users/{nkid}/teachers", A, json={"batch_id": bid, "teachers": []}, expect=422)  # not in that class
call("GET", f"/admin/users/{nkid}/teachers", T, expect=403)
call("PATCH", f"/admin/users/{t2id}", A, json={"extended_access": True})            # a co-admin sees everything again
call("GET", f"/batches/{bid}/students", T2)
call("PATCH", f"/admin/users/{t2id}", A, json={"extended_access": False})
call("POST", f"/admin/enrollments/{ce[0]['id']}/revoke", A)
if call("GET", f"/classes/{c10}", NK)["my_status"] != "cancelled": fails.append("class revoked")
call("GET", f"/batches/{c10}", NK, expect=403)
# ---- v1.5: payment screenshots, teacher requests, teacher course access ----
rd = call("POST", "/payments/read", S1, json={"text": "Easypaisa\nYou have sent Rs 4,000 to\nReceiver Name: Learn Fast Academy\nAccount: 0345 1234567\nTrx ID: 21754938211\n12-Dec-2026"})
if (rd["method"], rd["amount"], rd["txn_ref"], rd["date"], rd["account"]) != ("easypaisa", 4000.0, "21754938211", "2026-12-12", "03451234567") or not rd["looks_like_receipt"]:
    fails.append("read easypaisa"); print("    ", rd)
rd = call("POST", "/payments/read", S1, json={"text": "Meezan Bank\nFunds Transfer\nTotal Amount PKR 2,500.00\nTransaction Reference No: FT26346ABC12\nDate 2026-12-10"})
if (rd["method"], rd["amount"], rd["txn_ref"], rd["date"]) != ("bank", 2500.0, "FT26346ABC12", "2026-12-10"): fails.append("read bank"); print("    ", rd)
rd = call("POST", "/payments/read", S1, json={"text": "hello world"})
if rd["looks_like_receipt"] or rd["amount"] is not None: fails.append("read nothing")
proof(S1, 50, expect=None)
call("POST", "/files", S1, data={"purpose": "payment"}, files={"file": ("x.pdf", pdf, "application/pdf")}, expect=415)  # images only
# every subject has a teacher
call("PATCH", f"/subjects/{sub['id']}", A, json={"teacher_id": 0}, expect=422)
own = call("POST", f"/batches/{c10}/subjects", A, json={"name": "English"})
if own["teacher_id"] is None: fails.append("subject default teacher")
# a teacher sees every class, asks to teach a subject; the admin approves
cls2 = {c["id"]: c for c in call("GET", "/classes", T2)}
if bid not in cls2 or cls2[bid]["has_access"] or cls2[bid]["student_count"] is not None: fails.append("teacher class catalog"); print("    ", cls2.get(bid))
phys = [x for x in cls2[bid]["subjects"] if x["id"] == sub["id"]][0]
if phys["i_teach"] or phys["my_teach_request"] is not None: fails.append("teach flags")
call("GET", f"/batches/{bid}/students", T2, expect=403)
tq = call("POST", "/teacher-requests", T2, json={"kind": "teach_subject", "subject_id": sub["id"], "note": "I teach Physics"})
if call("POST", "/teacher-requests", T2, json={"kind": "teach_subject", "subject_id": sub["id"]})["id"] != tq["id"]: fails.append("dedupe request")
call("POST", "/teacher-requests", T, json={"kind": "teach_subject", "subject_id": sub["id"]}, expect=409)  # already its teacher
if [x for x in call("GET", f"/classes/{bid}", T2)["subjects"] if x["id"] == sub["id"]][0]["my_teach_request"] != "pending": fails.append("teach pending")
call("POST", f"/admin/teacher-requests/{tq['id']}/approve", T, expect=403)
pend = call("GET", "/teacher-requests?status=pending", A)
if not any(q["id"] == tq["id"] and q["current_teacher_name"] == "Teacher T" and q["teacher_name"] == "Teacher Two" for q in pend): fails.append("admin request list")
if call("GET", "/admin/summary", A).get("teacher_requests_pending", 0) < 2: fails.append("summary teacher requests")
call("POST", f"/admin/teacher-requests/{tq['id']}/approve", A)
if call("GET", f"/batches/{bid}/subjects", T2)[0]["teacher_name"] != "Teacher Two": fails.append("teach approved")
if sorted(u["id"] for u in call("GET", f"/batches/{bid}/students", T2)) != sorted([s1["id"], s2["id"]]): fails.append("new subject teacher roster")
call("POST", f"/subjects/{sub['id']}/chapters", T2, json={"title": "Motion"})           # can now teach it
# withdraw a request
tq2 = call("POST", "/teacher-requests", T2, json={"kind": "teach_subject", "subject_id": mth["id"]})
call("DELETE", f"/teacher-requests/{tq2['id']}", T, expect=403)
if call("DELETE", f"/teacher-requests/{tq2['id']}", T2)["status"] != "cancelled": fails.append("cancel request")
# add / remove students: the teacher picks from the academy list, the admin approves
dirl = call("GET", f"/teacher/student-directory?batch_id={bid}", T)
ids = [x["id"] for x in dirl]
if s1["id"] in ids or nkid not in ids: fails.append("student directory"); print("    ", dirl)
call("GET", f"/teacher/student-directory?batch_id={cid}", T2, expect=403)               # T2 does not teach the course
aq = call("POST", "/teacher-requests", T, json={"kind": "add_student", "batch_id": bid, "student_id": nkid})
if not [x for x in call("GET", f"/teacher/student-directory?batch_id={bid}&q=New", T) if x["id"] == nkid][0]["request_pending"]: fails.append("directory pending")
call("POST", "/teacher-requests", T, json={"kind": "add_student", "batch_id": bid, "student_id": s1["id"]}, expect=409)  # already in it
call("GET", f"/materials?batch_id={bid}", NK, expect=403)
call("POST", f"/admin/teacher-requests/{aq['id']}/approve", A)
call("GET", f"/materials?batch_id={bid}", NK)                                            # joined
rq = call("DELETE", f"/batches/{bid}/students/{s2['id']}", T)
if rq.get("status") != "pending": fails.append("remove request")
call("GET", f"/materials?batch_id={bid}", S2)                                            # still in until approved
rr = [q for q in call("GET", "/teacher-requests?kind=remove_student&status=pending", A) if q["student_id"] == s2["id"]][0]
call("POST", f"/admin/teacher-requests/{rr['id']}/reject", A, json={"admin_note": "Keep her"})
call("GET", f"/materials?batch_id={bid}", S2)
rq = call("POST", "/teacher-requests", T, json={"kind": "remove_student", "batch_id": bid, "student_id": s2["id"]})
call("POST", f"/admin/teacher-requests/{rq['id']}/approve", A)
call("GET", f"/materials?batch_id={bid}", S2, expect=403)                                # removed
call("POST", "/teacher-requests", T2, json={"kind": "add_student", "batch_id": cid, "student_id": s2["id"]}, expect=403)
# a teacher may view a paid course after the admin approves (free or paid), but not change it
cl2 = {c["id"]: c for c in call("GET", "/courses", T2)}
if cid not in cl2 or cl2[cid]["has_access"] or cl2[cid]["can_edit"] or cl2[cid]["my_status"] != "none": fails.append("teacher course catalog"); print("    ", cl2.get(cid))
call("GET", f"/videos/{cvid['id']}", T2, expect=403)
call("POST", f"/courses/{cid}/enroll", T2, json={"method": "jazzcash"}, expect=422)    # paid needs a screenshot
fr = call("POST", f"/courses/{cid}/enroll", T2, json={"free_request": True, "note": "Need it to prepare lessons"})
if fr["my_status"] != "pending" or not fr["my_request"]["free_request"]: fails.append("free request")
call("POST", f"/courses/{cid}/enroll", NK, json={"free_request": True}, expect=422)    # students cannot ask for free access
tr = call("GET", "/admin/enrollments?status=pending&requester=teacher", A)
if len(tr) != 1 or tr[0]["requester_role"] != "teacher" or not tr[0]["free_request"]: fails.append("teacher enrol list"); print("    ", tr)
call("POST", f"/admin/enrollments/{tr[0]['id']}/approve", A, json={})
call("GET", f"/videos/{cvid['id']}", T2)                                                # can view now
c2 = call("GET", f"/courses/{cid}", T2)
if not c2["has_access"] or c2["can_edit"]: fails.append("teacher course access"); print("    ", {k: c2[k] for k in ("has_access", "can_edit", "my_status")})
call("PATCH", f"/videos/{cvid['id']}", T2, json={"title": "hacked"}, expect=403)          # cannot change it
call("POST", f"/subjects/{csub['id']}/chapters", T2, json={"title": "x"}, expect=403)
if call("GET", f"/batches/{cid}/students", T2) != []: fails.append("viewer sees no students")
if any(u["id"] == t2id for u in call("GET", f"/batches/{cid}/students", A)): fails.append("teacher is not a course student")
call("POST", f"/admin/enrollments/{tr[0]['id']}/revoke", A)
call("GET", f"/videos/{cvid['id']}", T2, expect=403)
# a teacher can also pay for a course with a screenshot
call("POST", f"/courses/{cid}/enroll", T2, json={"method": "easypaisa", "proof_file_id": proof(T2, 60)["id"], "ocr_text": RECEIPT.format(tid="T2PAY1")})
tp = call("GET", "/admin/enrollments?status=pending&requester=teacher", A)[0]
if tp["txn_ref"] != "T2PAY1" or tp["free_request"]: fails.append("teacher paid request"); print("    ", tp)
call("POST", f"/admin/enrollments/{tp['id']}/reject", A)
# live class in the app (JaaS) when the server has keys
if os.environ.get("LFA_JAAS_PUB"):
    lc3 = call("POST", "/live-classes", T, json={"batch_id": bid, "title": "JaaS check", "start_now": True})
    jt = call("POST", f"/live-classes/{lc3['id']}/join", T)
    js = call("POST", f"/live-classes/{lc3['id']}/join", S1)
    import base64
    def claims(tkn): return json.loads(base64.urlsafe_b64decode(tkn.split(".")[1] + "=="))
    em, es = jt.get("embed") or {}, js.get("embed") or {}
    if not (em.get("provider") == "jaas" and "/LearnFastAcademy-" in em["room"] and em["room"].startswith("vpaas-magic-cookie-test/") and claims(em["jwt"])["context"]["user"]["moderator"] == "true"
            and claims(es["jwt"])["context"]["user"]["moderator"] == "false" and es["url"].startswith("https://8x8.vc/")):
        fails.append("jaas embed"); print("    ", em, es)
    # verify the RS256 signature with the public key
    h, pl, sg = es["jwt"].split(".")
    open("/tmp/_jaas_in", "wb").write(f"{h}.{pl}".encode()); open("/tmp/_jaas_sig", "wb").write(base64.urlsafe_b64decode(sg + "=="))
    v = subprocess.run(["openssl", "dgst", "-sha256", "-verify", os.environ["LFA_JAAS_PUB"], "-signature", "/tmp/_jaas_sig", "/tmp/_jaas_in"], capture_output=True, text=True)
    print("   jaas signature:", v.stdout.strip())
    if "Verified OK" not in v.stdout: fails.append("jaas signature")
# refresh rotation
lg = call("POST", "/auth/login", json={"identifier": "t@example.test", "password": "secret123"})
rt = (lg.get("tokens") or lg)["refresh_token"]
call("POST", "/auth/refresh", json={"refresh_token": rt})
call("POST", "/auth/refresh", json={"refresh_token": rt}, expect=401)
print("\nFAILURES:", fails if fails else "none")
sys.exit(1 if fails else 0)
