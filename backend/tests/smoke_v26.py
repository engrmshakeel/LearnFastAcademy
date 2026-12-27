"""v2.6 checks: short sign-up, username suggestion, waiting teachers sign in with tools locked, profile completion,
Freelancing Courses by interest. Run ONLY against a fresh local database (it creates data).
Usage: LFA_API=http://127.0.0.1:8088/api LFA_ADMIN_PASSWORD=… python3 backend/tests/smoke_v26.py
"""
import os, sys, requests, random
B = os.environ.get("LFA_API", "http://127.0.0.1:8088/api")
fails = []
def call(m, path, tok=None, expect=None, **kw):
    h = kw.pop("headers", {})
    if tok: h["Authorization"] = "Bearer " + tok
    r = requests.request(m, B + path, headers=h, **kw)
    ok = (r.status_code == expect) if expect else r.status_code < 400
    print(f"{'OK ' if ok else 'FAIL'} {m:6} {path:50} {r.status_code}")
    if not ok: print("     ", r.text[:400]); fails.append(f"{m} {path}")
    try: return r.json()
    except Exception: return {}
def need(cond, name):
    if not cond: print("FAIL", name); fails.append(name)
n = random.randint(1000, 9999)

A = call("POST", "/auth/login", json={"identifier": "03184097608", "password": os.environ.get("LFA_ADMIN_PASSWORD", "")}).get("access_token")
if not A: print("admin login failed (set LFA_ADMIN_PASSWORD)"); sys.exit(1)
call("PUT", "/admin/settings", A, json={"teacher_approval_required": True, "student_signup_enabled": True, "teacher_signup_enabled": True, "courses_enabled": True})

# ---- username suggestion
u = call("GET", "/auth/username?name=Zara%20Ahmed")
need(u.get("username") == "zara.ahmed", "suggested username from name")
need(call("GET", "/auth/username?want=zara.ahmed").get("available") is True, "free username is available")

# ---- student: short form, no mobile, no parent details, no timing
st = call("POST", "/auth/register", json={"role": "student", "short_form": True, "name": "Zara Ahmed", "password": "secret123",
    "class_level": "Class 8", "subjects": "Mathematics, English", "freelance_interest": False, "quran_interests": "Nazra Quran"})
S = st.get("access_token")
need(S and st["user"]["username"] == "zara.ahmed" and not st["user"]["phone"], "student signs up without mobile, gets username")
need(call("GET", "/auth/username?want=zara.ahmed").get("available") is False, "taken username is not available")
lg = call("POST", "/auth/login", json={"identifier": "zara.ahmed", "password": "secret123"})
need(lg.get("access_token"), "student signs in with the username")
me = call("GET", "/me", S)
pc = me.get("profile_completion") or {}
need(0 < pc.get("percent", 0) < 100 and any(m["field"] == "phone" for m in pc.get("missing", [])), "profile completion lists the missing mobile")
need(me["profile"].get("freelance_interest") is False and me["profile"].get("quran_interests") == "Nazra Quran", "interests saved")
# old (long) rules still apply to older apps
call("POST", "/auth/register", json={"role": "student", "name": "Old App", "password": "secret123", "class_level": "Class 8", "subjects": "Maths"}, expect=422)

# ---- Profile: add the details later; mobile can be added once
call("PATCH", "/me", S, json={"phone": f"0345{n}111", "father_name": "Ahmed", "school": "City School", "area": "Gulshan", "guardian_phone": f"0333{n}222",
    "email": f"zara{n}@example.test", "dob": "2012-04-05", "gender": "female", "preferred_timing": "Evening"})
me = call("GET", "/me", S)
need(me["profile_completion"]["percent"] == 100 and me["phone"], "profile complete after filling details")
call("PATCH", "/me", S, json={"phone": "03009999999"})
need(call("GET", "/me", S)["phone"] != "+923009999999" and call("GET", "/me", S)["phone"] != "03009999999", "existing mobile is not changed by the student")

# ---- Freelancing Courses by interest
fc = call("GET", "/lookups", A).get("freelance_category") or []
cat = fc[0]["id"] if fc else call("POST", "/admin/lookups", A, json={"kind": "freelance_category", "name": f"AI Tools {n}"}).get("id")
pro = call("POST", "/courses", A, json={"name": f"AI Video {n}", "price": 0, "is_published": True, "category_id": cat})
aca = call("POST", "/courses", A, json={"name": f"Maths Crash {n}", "price": 0, "is_published": True})
paid = call("POST", "/courses", A, json={"name": f"Web Pro {n}", "price": 2500, "is_published": True, "category_id": cat})
ids = lambda tok: {c["id"] for c in call("GET", "/courses", tok)}
seen = ids(S)
need(aca["id"] in seen and pro["id"] not in seen, "uninterested student sees academic but not freelancing courses")
old = call("POST", "/auth/register", json={"role": "student", "short_form": True, "name": "Never Asked", "password": "secret123", "class_level": "Class 9", "subjects": "Physics"})
mysql_note = "freelance_interest is NULL for accounts made before 2.6"
# simulate an older account: no freelance_interest saved
call("PATCH", "/me", old["access_token"], json={})
call("PATCH", "/me", S, json={"freelance_interest": True})
need(pro["id"] in ids(S), "switch on shows Freelancing Courses")
call("POST", f"/courses/{pro['id']}/enroll", S)
call("PATCH", "/me", S, json={"freelance_interest": False})
need(pro["id"] in ids(S) and paid["id"] not in ids(S), "a joined freelancing course stays visible when switched off")

# ---- teacher: short form, signs in at once while waiting, tools locked
tp = f"0311{n}333"
t = call("POST", "/auth/register", json={"role": "teacher", "short_form": True, "name": "Bilal Teacher", "phone": tp, "whatsapp": tp, "gender": "male",
    "qualification": "Master's", "experience_years": 6, "subjects": "Physics", "skills": "Web Development", "quran_interests": "Tajweed",
    "preferred_timing": "Evening", "password": "secret123"})
T = t.get("access_token")
need(T and t.get("pending") and t["user"]["approval_status"] == "pending" and t["user"]["username"], "waiting teacher is signed in with a username")
need(call("GET", "/me", T).get("approval_status") == "pending", "/me works while waiting")
call("GET", "/courses", T)
call("POST", f"/courses/{pro['id']}/enroll", T)                                   # free course: allowed
call("POST", f"/courses/{paid['id']}/enroll", T, expect=403)                      # paid: after approval
call("GET", "/teacher/student-directory", T, expect=403)
call("POST", "/live-classes", T, json={"title": "x"}, expect=403)
call("POST", "/batches", T, json={"name": "x"}, expect=403)
need(call("POST", "/auth/login", json={"identifier": tp, "password": "secret123"}).get("access_token"), "waiting teacher signs in")
# approval opens the tools
tid = t["user"]["id"]
call("POST", f"/approvals/{tid}/approve", A)
call("GET", "/approvals", T)
# a rejected teacher still cannot sign in
t2 = call("POST", "/auth/register", json={"role": "teacher", "short_form": True, "name": "Rejected T", "phone": f"0312{n}444", "qualification": "PhD",
    "subjects": "Chemistry", "password": "secret123"})
call("POST", f"/approvals/{t2["user"]["id"]}/reject", A)
call("POST", "/auth/login", json={"identifier": f"0312{n}444", "password": "secret123"}, expect=403)
# older apps still get the old answer (no sign-in) for a waiting teacher
old_t = call("POST", "/auth/register", json={"role": "teacher", "name": "Old App T", "phone": f"0313{n}555", "qualification": "BSc", "subjects": "Maths",
    "preferred_timing": "Evening", "password": "secret123"})
need(old_t.get("pending") and not old_t.get("access_token"), "older apps: waiting teacher is not signed in at sign-up")

v = call("GET", "/app/version")
need(str(v.get("latest_version_name")) >= "2.6" or v.get("latest_version_code", 0) >= 16, "version 2.6 (16)")
print("\n" + ("ALL PASSED" if not fails else f"{len(fails)} FAILED: {fails}"))
sys.exit(1 if fails else 0)
