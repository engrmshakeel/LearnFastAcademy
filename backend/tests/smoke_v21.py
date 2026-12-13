"""v2.1 API checks: student usernames + temporary passwords, forced password change, full student edit, delete everything,
freelancing-only sign-up, per-person About & Credits, Education updates for the Home carousel.
Run ONLY against a local/staging database, after the other suites.
Usage: LFA_API=http://127.0.0.1:8088/api LFA_ADMIN_PASSWORD=... python3 backend/tests/smoke_v21.py
"""
import os, sys, time, requests
B = os.environ.get("LFA_API", "http://127.0.0.1:8088/api")
fails = []

def call(m, path, tok=None, expect=None, ua=None, **kw):
    h = kw.pop("headers", {})
    if tok: h["Authorization"] = "Bearer " + tok
    if ua: h["User-Agent"] = ua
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
login = lambda ident, pw, **k: call("POST", "/auth/login", json={"identifier": ident, "password": pw}, **k)
A = tok(login("03184097608", os.environ.get("LFA_ADMIN_PASSWORD", "")))
if not A: print("admin login failed"); sys.exit(1)
call("PUT", "/admin/settings", A, json={"student_signup_enabled": True, "teacher_signup_enabled": True})

# ---- 1. new student: username + temporary password, shown once, never in the audit log
s1 = call("POST", "/students", A, json={"name": "Ayesha Khan", "phone": "0311" + stamp, "class_level": "Class 9",
                                        "subjects": "Maths, Physics", "parent_name": "Imran Khan", "guardian_whatsapp": "0322" + stamp})
s2 = call("POST", "/students", A, json={"name": "Ayesha Khan"})
check(s1.get("username", "").startswith("ayesha.khan") and s1.get("temporary_password"), "username made from the name + temporary password")
check(s2.get("username") and s2["username"] != s1["username"], "second student with the same name gets a different username")
check(s1.get("must_change_password") is True, "new student must change the password")
check(s1["username"] in s1.get("login_message", "") and s1["temporary_password"] in s1["login_message"], "login message has username and password")
call("POST", "/students", A, json={"name": "Clash", "username": s1["username"]}, expect=422)
call("POST", "/students", A, json={"name": "Clash", "phone": "0311" + stamp}, expect=422)
audit = call("GET", "/admin/audit?limit=50", A)
txt = str(audit)
check("student.create" in txt and s1["temporary_password"] not in txt and s2["temporary_password"] not in txt, "audit log has student.create but no password")
lst = call("GET", "/students?q=" + s1["username"], A)
rows = lst if isinstance(lst, list) else lst.get("items", lst.get("data", []))
check(any(x.get("id") == s1["id"] for x in rows), "students list searches by username")
detail = call("GET", f"/admin/users/{s1['id']}", A)
check("temporary_password" not in str(detail), "password is not shown again")

# ---- 2. forced password change
S1 = tok(login(s1["username"], s1["temporary_password"]))
check(bool(S1), "student signs in with the username")
me = call("GET", "/me", S1)
check(me.get("user", me).get("must_change_password") is True, "/me says must_change_password")
r = call("GET", "/batches", S1, expect=403)
check(r.get("error", {}).get("code", r.get("code")) == "password_change_required" or "password_change_required" in str(r), "other endpoints blocked with password_change_required")
for p in ["/lookups", "/site/config"]: call("GET", p, S1)
call("GET", "/batches", S1, ua="LearnFastAcademy/2.0 (Android)")   # old app: not blocked
call("GET", "/batches", S1, ua="LearnFastAcademy/1.9 (Android)")
call("GET", "/batches", S1, ua="LearnFastAcademy/2.1 (Android)", expect=403)
call("POST", "/me/password", S1, json={"new_password": s1["temporary_password"]}, expect=422)
call("POST", "/me/password", S1, json={"new_password": "short"}, expect=422)
call("POST", "/me/password", S1, json={"new_password": "ayesha-own-1"})
call("GET", "/batches", S1)   # same device keeps working
me2 = call("GET", "/me", S1); me2 = me2.get("user", me2)
check(me2.get("must_change_password") is False, "must_change_password cleared after the change")
login(s1["username"], s1["temporary_password"], expect=401)
check(bool(tok(login(s1["username"], "ayesha-own-1"))), "new password works")
call("POST", "/me/password", S1, json={"new_password": "ayesha-own-2"}, expect=422)   # normal mode needs the current password
call("POST", "/me/password", S1, json={"current_password": "ayesha-own-1", "new_password": "ayesha-own-2"})

# ---- 3. reset gives a new temporary login and forces a change again
rp = call("POST", f"/students/{s1['id']}/reset-password", A)
check(rp.get("temporary_password") and rp.get("username") == s1["username"] and rp.get("login_message"), "reset returns username + temporary password")
S1 = tok(login(s1["username"], rp["temporary_password"]))
call("GET", "/batches", S1, expect=403)
call("POST", "/me/password", S1, json={"new_password": "ayesha-own-3"})

# ---- 4. full edit
e = call("PATCH", f"/students/{s1['id']}", A, json={"name": "Ayesha K. Khan", "username": "ayesha" + stamp, "class_level": "Class 10",
                                                     "subjects": "Biology", "parent_name": "Imran", "skill_interests": "Graphic Design"})
d = call("GET", f"/admin/users/{s1['id']}", A); du = d.get("user", d); pr = du.get("profile") or d.get("profile") or {}
check(du.get("name") == "Ayesha K. Khan" and du.get("username") == "ayesha" + stamp, "name and username edited")
check(pr.get("class_level") == "Class 10" and pr.get("skill_interests") == "Graphic Design", "profile fields edited")
call("PATCH", f"/students/{s1['id']}", A, json={"username": s2["username"]}, expect=422)
check(bool(tok(login("ayesha" + stamp, "ayesha-own-3"))), "student signs in with the new username")

# ---- 5. freelancing-only sign-up
fr = call("POST", "/auth/register", json={"name": "Skills Only " + stamp, "phone": "0344" + stamp, "password": "secret123", "role": "student",
                                          "preferred_timing": "Any", "guardian_phone": "03331230002", "skill_interests": "Web Development, Video Editing"})
check(bool(fr.get("user")) or bool(tok(fr)), "student signs up with only freelancing courses")
call("POST", "/auth/register", json={"name": "No Class " + stamp, "phone": "0346" + stamp, "password": "secret123", "role": "student",
                                     "preferred_timing": "Any", "guardian_phone": "03331230003"}, expect=422)
lk = call("GET", "/lookups")
check(len(lk.get("freelance_category", [])) > 0, "freelance list available for the sign-up form")

# ---- 6. About & Credits per person (main admin only)
check(me2.get("show_credits") is True, "show_credits on by default")
call("PATCH", f"/admin/users/{s1['id']}", A, json={"show_credits": False})
S1 = tok(login("ayesha" + stamp, "ayesha-own-3"))
m = call("GET", "/me", S1); m = m.get("user", m)
check(m.get("show_credits") is False, "show_credits off in /me")
t = call("POST", "/admin/teacher-accounts", A, json={"name": "Co Admin " + stamp, "phone": "0329" + stamp})
call("PATCH", f"/admin/users/{t['id']}", A, json={"extended_access": True})
C = tok(login("0329" + stamp, t["temporary_password"]))
call("PATCH", f"/admin/users/{s1['id']}", C, json={"show_credits": True}, expect=403)
call("PATCH", f"/admin/users/1", A, json={"show_credits": False}, expect=422)
call("PATCH", f"/admin/users/{s1['id']}", A, json={"show_credits": True})

# ---- 7. delete everything (typed name)
S2 = tok(login(s2["username"], s2["temporary_password"]))
pv = call("GET", f"/admin/students/{s1['id']}/delete-preview", A)
check(pv.get("name") == "Ayesha K. Khan" and "will_delete" in pv, "delete preview lists what will be removed")
call("GET", f"/admin/students/{s1['id']}/delete-preview", S2, expect=403)
call("DELETE", f"/admin/students/{s1['id']}?confirm_name=Wrong", A, expect=409)
call("DELETE", f"/admin/students/{s1['id']}?confirm_name=Ayesha%20K.%20Khan", A)
call("GET", f"/admin/users/{s1['id']}", A, expect=404)
login("ayesha" + stamp, "ayesha-own-3", expect=401)
call("DELETE", f"/admin/students/{t['id']}?confirm_name=Co%20Admin%20{stamp}", A, expect=404)   # only students
audit = call("GET", "/admin/audit?limit=20", A)
check("student.delete" in str(audit), "delete is in the audit log")

# ---- 8. Education updates for the Home carousel
ed = call("GET", "/edu-news?limit=10", A)
check(isinstance(ed.get("items"), list) and len(ed["items"]) <= 10, "edu-news accepts limit for the carousel")

# ---- 9. version
v = call("GET", "/app/version")
check(v.get("latest_version_code", 0) >= 11, "version endpoint offers 2.1 or later")

print("\nFAILURES:", fails if fails else "none")
sys.exit(1 if fails else 0)
