"""v1.6 stage 1 API checks. Run ONLY against a local/staging database, after smoke_test.py (it reuses its accounts).
Usage: LFA_API=http://127.0.0.1:8088/api LFA_ADMIN_PASSWORD=... python3 backend/tests/smoke_v16.py
"""
import os, sys, time, requests
B = os.environ.get("LFA_API", "http://127.0.0.1:8088/api")
fails = []

def call(m, path, tok=None, expect=None, **kw):
    h = kw.pop("headers", {})
    if tok: h["Authorization"] = "Bearer " + tok
    r = requests.request(m, B + path, headers=h, **kw)
    ok = (r.status_code == expect) if expect else r.status_code < 400
    print(f"{'OK ' if ok else 'FAIL'} {m:6} {path:45} {r.status_code}")
    if not ok:
        print("     ", r.text[:400]); fails.append(f"{m} {path}")
    try: return r.json()
    except Exception: return {}

def check(cond, label):
    print(("OK " if cond else "FAIL") + "  check  " + label)
    if not cond: fails.append(label)

tok = lambda x: x.get("access_token")
A = tok(call("POST", "/auth/login", json={"identifier": "03184097608", "password": os.environ.get("LFA_ADMIN_PASSWORD", "")}))
if not A: print("admin login failed"); sys.exit(1)
call("PUT", "/admin/settings", A, json={"student_signup_enabled": True, "teacher_signup_enabled": True})  # the base suite may leave sign-up closed

# ---- lists (public) and admin list management
lk = call("GET", "/lookups")
check(len(lk.get("class_level", [])) >= 16 and lk["class_level"][0]["name"] == "KG", "class levels seeded in order")
check(any(x["name"] == "Hifz-ul-Quran" and x["group"] == "Arabic and Quran Education" for x in lk.get("subject", [])), "Quran subjects grouped")
check(len(lk.get("course_type", [])) == 7 and len(lk.get("freelance_category", [])) == 16 and len(lk.get("teacher_skill", [])) == 15, "course types / categories / skills seeded")
call("GET", "/lookups?kind=nope", expect=422)
new = call("POST", "/admin/lookups", A, json={"kind": "class_level", "name": "Hifz Class"})
call("POST", "/admin/lookups", A, expect=422, json={"kind": "class_level", "name": "Hifz Class"})   # duplicate
call("PATCH", f"/admin/lookups/{new['id']}", A, json={"is_active": False})
check(not any(x["name"] == "Hifz Class" for x in call("GET", "/lookups?kind=class_level")["class_level"]), "switched-off item hidden from forms")
check(any(x["name"] == "Hifz Class" for x in call("GET", "/admin/lookups", A)["class_level"]), "admin still sees switched-off item")
d = call("DELETE", f"/admin/lookups/{new['id']}", A)
check(d.get("deleted") is True, "unused item deleted")

# ---- student sign-up with the new fields, username login, Student ID
stamp = str(int(time.time()))[-7:]
reg = {"name": "Ayesha Noor", "phone": "0345" + stamp, "password": "secret123", "role": "student",
       "subjects": "Mathematics, Physics", "preferred_timing": "Evening", "class_level": "Class 9",
       "guardian_phone": "03331234567", "parent_name": "Noor Ahmed", "guardian_whatsapp": "03331234567",
       "username": "Ayesha_" + stamp, "father_name": "Noor Ahmed", "dob": "2011-04-05", "gender": "female", "school": "City School"}
s = call("POST", "/auth/register", json=reg)
S = tok(s)
check(s.get("user", {}).get("username") == "ayesha_" + stamp, "username stored lowercase")
check(s.get("user", {}).get("student_code", "").startswith("LFA-"), "student code issued")
call("POST", "/auth/register", expect=422, json=dict(reg, phone="0346" + stamp))                    # username taken
call("POST", "/auth/register", expect=422, json=dict(reg, phone="0347" + stamp, username="9bad"))   # bad username
call("POST", "/auth/register", expect=422, json=dict(reg, phone="0348" + stamp, username=None, dob="05/04/2011"))
same_name = dict(reg, phone="0349" + stamp, username=None, email=None)                                # same name is fine
check(tok(call("POST", "/auth/register", json=same_name)) is not None, "two students may share a name")
check(tok(call("POST", "/auth/login", json={"identifier": "AYESHA_" + stamp, "password": "secret123"})) is not None, "login by username")
check(tok(call("POST", "/auth/login", json={"identifier": "0345" + stamp, "password": "secret123"})) is not None, "login by phone still works")
me = call("GET", "/me", S)
check(me["profile"].get("father_name") == "Noor Ahmed" and me["profile"].get("school") == "City School"
      and me["profile"].get("guardian_whatsapp") == "+923331234567" and me["profile"].get("dob") == "2011-04-05", "profile extras saved")
call("PATCH", "/me", S, json={"school": "Beaconhouse"})
check(call("GET", "/me", S)["profile"]["school"] == "Beaconhouse", "student can update own school")

# teacher sign-up with skills
treg = {"name": "Skill Teacher", "phone": "0312" + stamp, "password": "secret123", "role": "teacher", "subjects": "Web",
        "preferred_timing": "Any", "qualification": "BS CS", "skills": "Web Designing, WordPress Development", "other_skills": "Figma"}
call("POST", "/auth/register", json=treg)

# ---- notifications: admin hears about sign-ups
n = call("GET", "/notifications", A)
check(any(i["kind"] == "new_student" for i in n.get("items", [])) and any(i["kind"] == "new_teacher" for i in n.get("items", [])), "admin notified of sign-ups")
check(n.get("unread", 0) >= 2, "unread count")
r = call("POST", "/notifications/read", A, json={"ids": [n["items"][0]["id"]]})
check(r.get("unread") == n["unread"] - 1, "mark one read")
check(call("POST", "/notifications/read", A, json={}).get("unread") == 0, "mark all read")
check(call("GET", "/notifications", S).get("unread") == 0, "student inbox empty")

# ---- paid course with type, category, duration; payment accounts
ct = [x for x in lk["course_type"] if x["name"] == "Freelancing Courses"][0]["id"]
fc = [x for x in lk["freelance_category"] if x["name"] == "Graphic Designing"][0]["id"]
call("POST", "/courses", A, expect=422, json={"name": "Bad type", "course_type_id": fc})
c = call("POST", "/courses", A, json={"name": "Canva Basics " + stamp, "price": 1500, "is_published": True,
                                       "course_type_id": ct, "category_id": fc, "duration_text": "6 weeks"})
check(c.get("category_name") == "Graphic Designing" and c.get("course_type_name") == "Freelancing Courses" and c.get("is_professional"), "course type + category")
check(c.get("duration_text") == "6 weeks", "course duration")
acc = c.get("payment_accounts", [])
check(any(a["method"] == "jazzcash" and a["number"] == "03004097608" and a["title"] == "Muhammad Shakeel" for a in acc), "JazzCash account")
check(any(a["method"] == "bank" and a["number"] == "10960081001678010" and a["bank"] == "Bank Al Habib" for a in acc), "Bank Al Habib account")
lst = call("GET", "/courses", S)
check(any(x["id"] == c["id"] and x["category_name"] == "Graphic Designing" for x in lst), "student catalog shows category")
call("PUT", "/admin/site-settings", A, expect=422, json={"bank_account": "ABC"})
check(call("GET", "/site/config").get("academy_phone") == "0300-4097608", "public academy phone")

# enrolment request → admin notified; rejection → student notified
import zlib, struct
def png(seed):
    raw = b"".join(b"\x00" + bytes([(seed * 7 + i) % 256, seed % 256, 77]) * 4 for i in range(4))
    ch = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)
    return b"\x89PNG\r\n\x1a\n" + ch(b"IHDR", struct.pack(">IIBBBBB", 4, 4, 8, 2, 0, 0, 0)) + ch(b"IDAT", zlib.compress(raw)) + ch(b"IEND", b"")
pf = requests.post(B + "/files", headers={"Authorization": "Bearer " + S}, data={"purpose": "payment"},
                   files={"file": ("p.png", png(int(stamp) % 251), "image/png")}).json()
check("id" in pf, "payment screenshot uploaded")
if "id" in pf:
    call("POST", f"/courses/{c['id']}/enroll", S, json={"method": "jazzcash", "proof_file_id": pf["id"], "txn_ref": "T" + stamp})
    check(any(i["kind"] == "enrollment_request" for i in call("GET", "/notifications", A)["items"]), "admin notified of enrolment")
    e = [x for x in call("GET", f"/admin/enrollments?course_id={c['id']}", A) if x["status"] == "pending"][0]
    call("POST", f"/admin/enrollments/{e['id']}/reject", A, json={"admin_note": "Amount does not match"})
    check(any(i["kind"] == "enrollment_rejected" and "Amount does not match" in (i["body"] or "") for i in call("GET", "/notifications", S)["items"]), "student told why")

# ---- class delete safeguard
b = call("POST", "/batches", A, json={"name": "Temp Delete " + stamp})
call("DELETE", f"/batches/{b['id']}", A, expect=409)
call("DELETE", f"/batches/{b['id']}?confirm_name=wrong", A, expect=409)
call("DELETE", f"/batches/{b['id']}?confirm_name=temp delete {stamp}", A, expect=204)

# ---- audit log
au = call("GET", "/admin/audit", A)
acts = {a["action"] for a in au}
check({"lookup.create", "lookup.delete", "course.create", "batch.delete", "enrollment.reject"} <= acts, "audit entries: " + ", ".join(sorted(acts))[:120])
call("GET", "/admin/audit", S, expect=403)

print("\nFAILURES:", fails or "none")
sys.exit(1 if fails else 0)
