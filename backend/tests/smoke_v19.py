"""v1.9 API checks: News, notifications for new content, notifications_required switch, teacher management,
archive / delete classes and courses, CSV test import. Run ONLY against a local/staging database, after the other suites.
Usage: LFA_API=http://127.0.0.1:8088/api LFA_ADMIN_PASSWORD=... python3 backend/tests/smoke_v19.py
"""
import os, sys, time, zlib, struct, requests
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

def png(seed):
    raw = b"".join(b"\x00" + bytes([(seed * 13 + i) % 256, (seed * 7) % 256, 33]) * 4 for i in range(4))
    ch = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)
    return b"\x89PNG\r\n\x1a\n" + ch(b"IHDR", struct.pack(">IIBBBBB", 4, 4, 8, 2, 0, 0, 0)) + ch(b"IDAT", zlib.compress(raw)) + ch(b"IEND", b"")

def upload(tok, purpose, name, data, mime):
    return requests.post(B + "/files", headers={"Authorization": "Bearer " + tok}, data={"purpose": purpose}, files={"file": (name, data, mime)}).json()

tok = lambda x: x.get("access_token")
A = tok(call("POST", "/auth/login", json={"identifier": "03184097608", "password": os.environ.get("LFA_ADMIN_PASSWORD", "")}))
if not A: print("admin login failed"); sys.exit(1)
call("PUT", "/admin/settings", A, json={"student_signup_enabled": True, "teacher_signup_enabled": True})
stamp = str(int(time.time()))[-7:]
seed = int(stamp) % 150 + 20

s = call("POST", "/auth/register", json={"name": "News Student " + stamp, "phone": "0344" + stamp, "password": "secret123", "role": "student",
                                         "subjects": "Maths", "preferred_timing": "Any", "class_level": "Class 8", "guardian_phone": "03331230000"})
sid, S = s["user"]["id"], tok(s)

# ---- notifications_required switch reaches every signed-in user
call("PUT", "/admin/settings", S, expect=403, json={"notifications_required": True})
r = call("PUT", "/admin/settings", A, json={"notifications_required": True})
check(r.get("notifications_required") is True, "admin makes notifications mandatory")
check(call("GET", "/me", S).get("settings", {}).get("notifications_required") is True, "students' app sees the switch")
call("PUT", "/admin/settings", A, json={"notifications_required": False})

# ---- teacher management
t = call("POST", "/admin/teacher-accounts", A, json={"name": "New Teacher " + stamp, "phone": "0325" + stamp, "qualification": "MSc Physics", "subjects": "Physics"})
tid, temp = t.get("id"), t.get("temporary_password")
check(tid and temp and t.get("role") == "teacher", "admin adds a teacher with a temporary password")
call("POST", "/admin/teacher-accounts", A, expect=422, json={"name": "Dup " + stamp, "phone": "0325" + stamp})
call("POST", "/admin/teacher-accounts", A, expect=422, json={"name": "No contact " + stamp})
call("POST", "/admin/teacher-accounts", S, expect=403, json={"name": "x", "phone": "03001112233"})
T = tok(call("POST", "/auth/login", json={"identifier": "0325" + stamp, "password": temp}))
check(bool(T), "new teacher signs in at once (approved)")
lst = call("GET", "/admin/teacher-accounts?q=" + stamp, A)
check(any(x["id"] == tid and x["qualification"] == "MSc Physics" for x in lst), "teacher listed with qualification")
call("GET", "/admin/teacher-accounts", S, expect=403)
# the teacher creates content, then is deleted: content stays with the admin
b = call("POST", "/batches", T, json={"name": "Teacher class " + stamp, "grade": "9"})
n0 = call("POST", "/notices", T, json={"batch_id": b["id"], "title": "Teacher notice " + stamp, "body": "Hello"})
call("DELETE", f"/admin/teacher-accounts/{tid}", A, expect=409)
call("DELETE", f"/admin/teacher-accounts/{tid}?confirm_name=wrong", A, expect=409)
call("DELETE", f"/admin/teacher-accounts/{sid}?confirm_name=" + requests.utils.quote("News Student " + stamp), A, expect=422)  # not a teacher
d = call("DELETE", f"/admin/teacher-accounts/{tid}?confirm_name=" + requests.utils.quote("new teacher " + stamp), A)
check(d.get("deleted") is True and d.get("items_moved", 0) >= 2, "teacher deleted, work moved to admin")
check(call("GET", f"/batches/{b['id']}", A).get("name") == "Teacher class " + stamp, "teacher's class kept")
call("POST", "/auth/login", expect=401, json={"identifier": "0325" + stamp, "password": temp})
check(any(a["action"] == "teacher.delete" for a in call("GET", "/admin/audit", A)), "teacher delete in activity log")

# ---- archive / delete a class
call("PATCH", f"/batches/{b['id']}", A, json={"is_archived": True})
check(call("GET", f"/batches/{b['id']}", A).get("is_archived") is True, "class archived")
call("PATCH", f"/batches/{b['id']}", A, json={"is_archived": False})
call("DELETE", f"/batches/{b['id']}?confirm_name=" + requests.utils.quote("Teacher class " + stamp), A, expect=204)
call("GET", f"/batches/{b['id']}", A, expect=404)

# ---- notifications for new content
cls = call("POST", "/batches", A, json={"name": "Notify class " + stamp, "grade": "8"})
call("POST", f"/batches/{cls['id']}/students", A, json={"student_ids": [sid]})
call("POST", "/notices", A, json={"batch_id": cls["id"], "title": "Holiday " + stamp, "body": "School closed tomorrow"})
call("POST", "/assignments", A, json={"batch_id": cls["id"], "title": "HW " + stamp, "due_at": "2030-01-01 10:00:00"})
c = call("POST", "/courses", A, json={"name": "Course " + stamp, "price": 1000, "is_published": True})
items = call("GET", "/notifications", S)["items"]
kinds = {n["kind"] for n in items}
check({"notice", "homework_new", "course_new"} <= kinds, "student notified of notice, homework and new course: " + ",".join(sorted(kinds)))
# ---- archive / delete a course
call("PATCH", f"/courses/{c['id']}", A, json={"is_archived": True})
check(call("GET", f"/courses/{c['id']}", A).get("is_archived") is True, "course archived")
call("DELETE", f"/courses/{c['id']}", A, expect=204)

# ---- CSV test import (the app uploads the file text)
tst = call("POST", "/tests", A, json={"batch_id": cls["id"], "title": "CSV test " + stamp, "duration_min": 10})
csv = "type,question,option_a,option_b,option_c,option_d,answer,marks\nmcq,2+2=?,3,4,5,6,B,1\nmcq,Capital of Pakistan?,Lahore,Karachi,Islamabad,Quetta,C,1\n"
dry = call("POST", f"/tests/{tst['id']}/import", A, json={"format": "csv", "content": csv, "mode": "append", "dry_run": True})
print("     dry:", str(dry)[:200])
imp = call("POST", f"/tests/{tst['id']}/import", A, json={"format": "csv", "content": csv, "mode": "append"})
check((imp.get("imported") or imp.get("count") or len(imp.get("questions", []))) == 2, "two questions imported from CSV")
call("PATCH", f"/tests/{tst['id']}", A, json={"is_published": True})
check(any(n["kind"] == "test_new" for n in call("GET", "/notifications", S)["items"]), "student notified of published test")

# ---- News
img = upload(A, "news_image", "n.png", png(seed), "image/png")
check("id" in img, "news picture uploaded")
upload_bad = requests.post(B + "/files", headers={"Authorization": "Bearer " + S}, data={"purpose": "news_image"}, files={"file": ("n.png", png(seed + 1), "image/png")})
check(upload_bad.status_code == 403, "students cannot upload news pictures")
call("POST", "/news", A, expect=422, json={"title": "Empty " + stamp})
call("POST", "/news", A, expect=422, json={"title": "Bad video " + stamp, "video_url": "javascript:alert(1)"})
call("POST", "/news", S, expect=403, json={"title": "Student post", "body": "x"})
draft = call("POST", "/news", A, json={"title": "Draft " + stamp, "body": "Not yet", "media_file_ids": [img["id"]]})
check(draft.get("is_published") is False and draft["media"][0]["kind"] == "image", "draft saved with picture")
check(not any(x["id"] == draft["id"] for x in call("GET", "/news", S)), "students do not see drafts")
call("GET", f"/news/{draft['id']}", S, expect=404)
call("GET", f"/files/{img['id']}/content", S, expect=403)                                           # picture hidden while draft
pub = call("PATCH", f"/news/{draft['id']}", A, json={"is_published": True, "is_pinned": True, "title": "Admissions open " + stamp,
                                                          "video_url": "https://youtu.be/dQw4w9WgXcQ"})
check(pub.get("is_published") and pub.get("published_at") and pub.get("youtube_id") == "dQw4w9WgXcQ", "published with YouTube video")
feed = call("GET", "/news", S)
check(feed and feed[0]["id"] == draft["id"] and feed[0]["is_pinned"], "pinned post first in students' feed")
r = requests.get(B + f"/files/{img['id']}/content", headers={"Authorization": "Bearer " + S})
check(r.status_code == 200 and r.content[:4] == b"\x89PNG", "students can open the post's picture")
check(any(n["kind"] == "news" and n["link"] == f"/app/news/{draft['id']}" for n in call("GET", "/notifications", S)["items"]), "everyone notified of news")
cnt = sum(1 for n in call("GET", "/notifications", S)["items"] if n["kind"] == "news")
call("PATCH", f"/news/{draft['id']}", A, json={"body": "Updated text"})
check(sum(1 for n in call("GET", "/notifications", S)["items"] if n["kind"] == "news") == cnt, "editing does not notify again")
call("DELETE", f"/news/{draft['id']}", S, expect=403)
call("DELETE", f"/news/{draft['id']}", A, expect=204)
call("GET", f"/news/{draft['id']}", A, expect=404)

v = call("GET", "/app/version")
check(v.get("latest_version_code", 0) >= 9, "version endpoint offers 1.9 or later")
print(f"\n{len(fails)} failure(s)" if fails else "\nALL v1.9 CHECKS PASSED")
sys.exit(1 if fails else 0)
