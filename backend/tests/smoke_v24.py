"""v2.4 API checks: admin content library (list, filter, edit, archive / restore, delete with typed title), archived study
material hidden from students everywhere, permission checks. Run ONLY against a local/staging database, after the other suites.
Usage: LFA_API=http://127.0.0.1:8088/api LFA_ADMIN_PASSWORD=... python3 backend/tests/smoke_v24.py
"""
import os, sys, time, hashlib, requests
from urllib.parse import quote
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
tok = lambda x: x.get("access_token")
A = tok(call("POST", "/auth/login", json={"identifier": "03184097608", "password": os.environ.get("LFA_ADMIN_PASSWORD", "")}))
if not A: print("admin login failed"); sys.exit(1)

# ---- a class with one student, one book and one video
b = call("POST", "/batches", A, json={"name": "V24 Class " + stamp, "grade": "9"})
bid = b["id"]
sub = call("POST", f"/batches/{bid}/subjects", A, json={"name": "Chemistry"})
ch = call("POST", f"/subjects/{sub['id']}/chapters", A, json={"title": "Atoms " + stamp})
st = call("POST", "/students", A, json={"name": "V24 Student", "phone": "0348" + stamp, "batch_ids": [bid]})
S = tok(call("POST", "/auth/login", json={"identifier": st["username"], "password": st["temporary_password"]}))
call("POST", "/me/password", S, json={"new_password": "v24-own-pass"})
pdf = b"%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF\n" + b" " * 1500
f = call("POST", "/files", A, data={"purpose": "material"}, files={"file": ("atoms.pdf", pdf, "application/pdf")})
m = call("POST", "/materials", A, json={"batch_id": bid, "subject_id": sub["id"], "chapter_id": ch["id"], "kind": "book", "title": "Atoms book " + stamp, "file_id": f["id"]})
mp4 = b"\x00\x00\x00\x18ftypmp42" + os.urandom(4096)
up = call("POST", "/uploads", A, json={"purpose": "video", "file_name": "atoms.mp4", "mime": "video/mp4", "total_bytes": len(mp4), "sha256": hashlib.sha256(mp4).hexdigest()})
call("PUT", f"/uploads/{up['upload_id']}/chunks/0", A, data=mp4, headers={"Content-Type": "application/octet-stream"})
vf = call("POST", f"/uploads/{up['upload_id']}/complete", A)
v = call("POST", "/videos", A, json={"batch_id": bid, "subject_id": sub["id"], "chapter_id": ch["id"], "title": "Atoms video " + stamp, "file_id": vf["id"], "duration_sec": 90})

def student_sees():
    mats = [x["id"] for x in call("GET", f"/materials?batch_id={bid}", S)]
    vids = [x["id"] for x in call("GET", f"/videos?batch_id={bid}", S)]
    cc = call("GET", f"/chapters/{ch['id']}/content", S)
    chs = call("GET", f"/subjects/{sub['id']}/chapters", S)
    cnt = [(c.get("material_count"), c.get("video_count")) for c in chs if c["id"] == ch["id"]]
    return mats, vids, [x["id"] for x in cc.get("materials", [])], [x["id"] for x in cc.get("videos", [])], cnt[0] if cnt else None
check(student_sees()[:2] == ([m["id"]], [v["id"]]), "student sees the book and the video")
call("GET", f"/files/{f['id']}/content", S)

# ---- library list + filters
lib = call("GET", f"/admin/content?batch_id={bid}", A)
check(lib.get("total") == 2 and {i["type"] for i in lib["items"]} == {"material", "video"} and lib["total_bytes"] > 0, "library lists the class's book and video with size")
it = {i["type"]: i for i in lib["items"]}
check(it["video"]["duration_sec"] == 90 and it["material"]["batch_name"].startswith("V24 Class") and it["material"]["chapter_title"].startswith("Atoms"), "items show class, chapter and duration")
check(call("GET", f"/admin/content?batch_id={bid}&type=video", A)["total"] == 1, "filter by type")
check(call("GET", f"/admin/content?q=Atoms%20book%20{stamp}", A)["total"] == 1, "search by title")
check(any(t["name"] for t in lib["teachers"]) and any(x["id"] == bid for x in lib["batches"]), "class and teacher filter lists")

# ---- permissions
t = call("POST", "/admin/teacher-accounts", A, json={"name": "V24 Teacher " + stamp, "phone": "0349" + stamp})
T = tok(call("POST", "/auth/login", json={"identifier": "0349" + stamp, "password": t["temporary_password"]}))
call("GET", "/admin/content", T, expect=403)
call("GET", "/admin/content", S, expect=403)
call("PATCH", f"/admin/content/material/{m['id']}", S, json={"is_archived": True}, expect=403)
call("DELETE", f"/admin/content/material/{m['id']}?confirm_title=x", T, expect=403)
call("PATCH", f"/admin/content/nothing/{m['id']}", A, json={"title": "x"}, expect=404)

# ---- archive: hidden from the student everywhere, kept for staff
call("PATCH", f"/admin/content/material/{m['id']}", A, json={"is_archived": True})
call("PATCH", f"/admin/content/video/{v['id']}", A, json={"is_archived": True})
mats, vids, cm, cv, cnt = student_sees()
check(mats == [] and vids == [] and cm == [] and cv == [] and cnt == (0, 0), "archived items hidden from the student (lists, chapter, counts)")
call("GET", f"/materials/{m['id']}", S, expect=404)
call("GET", f"/videos/{v['id']}", S, expect=404)
call("GET", f"/files/{f['id']}/content", S, expect=403)
staff = call("GET", f"/materials?batch_id={bid}", A)
check(len(staff) == 1 and staff[0]["is_archived"] is True, "staff still see the archived book, marked archived")
check(call("GET", f"/admin/content?batch_id={bid}&status=archived", A)["total"] == 2, "archived filter")
call("PATCH", f"/admin/content/video/{v['id']}", A, json={"is_archived": False})
check(student_sees()[1] == [v["id"]], "restored video visible again")

# ---- edit
e = call("PATCH", f"/admin/content/material/{m['id']}", A, json={"title": "Atoms & molecules " + stamp, "author": "PTB", "description": "Chapter 2"})
check(e.get("title") == "Atoms & molecules " + stamp and e.get("author") == "PTB", "details edited")
call("PATCH", f"/admin/content/material/{m['id']}", A, json={"title": "x"}, expect=422)
call("PATCH", f"/admin/content/video/{v['id']}", A, json={}, expect=422)

# ---- delete (typed title)
call("DELETE", f"/admin/content/material/{m['id']}?confirm_title=wrong", A, expect=409)
call("DELETE", f"/admin/content/material/{m['id']}?confirm_title=" + quote("Atoms & molecules " + stamp), A)
call("DELETE", f"/admin/content/material/{m['id']}?confirm_title=x", A, expect=404)
check(call("GET", f"/admin/content?batch_id={bid}", A)["total"] == 1, "book deleted, video stays")
call("GET", f"/files/{f['id']}/content", A, expect=404)
audit = str(call("GET", "/admin/audit?limit=30", A))
check("content.archive" in audit and "content.restore" in audit and "content.delete" in audit and "content.update" in audit, "library actions in the audit log")

v_ = call("GET", "/app/version")
check(v_.get("latest_version_code", 0) >= 14, "version endpoint offers 2.4 or later")
print("\nFAILURES:", fails if fails else "none")
sys.exit(1 if fails else 0)
