"""v1.6 stage 2 (permissions) API checks. Run ONLY against a local/staging database, after smoke_test.py and smoke_v16.py.
Usage: LFA_API=http://127.0.0.1:8088/api LFA_ADMIN_PASSWORD=... python3 backend/tests/smoke_v16_2.py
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
        print("     ", r.text[:300]); fails.append(f"{m} {path}")
    try: return r.json()
    except Exception: return {}

def check(cond, label):
    print(("OK " if cond else "FAIL") + "  check  " + label)
    if not cond: fails.append(label)

tok = lambda x: x.get("access_token")
A = tok(call("POST", "/auth/login", json={"identifier": "03184097608", "password": os.environ.get("LFA_ADMIN_PASSWORD", "")}))
if not A: print("admin login failed"); sys.exit(1)
call("PUT", "/admin/settings", A, json={"student_signup_enabled": True, "teacher_signup_enabled": True})
me = call("GET", "/me", A)
check(me.get("permissions") and all(me["permissions"].values()), "main admin has every permission")

# two new teachers: C becomes a co-admin, T stays a teacher
stamp = str(int(time.time()))[-7:]
def teacher(prefix, name):
    body = {"name": name, "phone": prefix + stamp, "password": "secret123", "role": "teacher", "subjects": "Maths",
            "preferred_timing": "Any", "qualification": "MSc"}
    call("POST", "/auth/register", json=body)
    uid = [u for u in call("GET", "/approvals", A) if u["phone"].endswith(stamp) and u["name"] == name][0]["id"]
    call("POST", f"/approvals/{uid}/approve", A)
    return uid, tok(call("POST", "/auth/login", json={"identifier": prefix + stamp, "password": "secret123"}))
cid, C = teacher("0321", "Co Admin " + stamp)
tid, T = teacher("0322", "Teacher " + stamp)
call("PATCH", f"/admin/users/{cid}", A, json={"extended_access": True})
C = tok(call("POST", "/auth/login", json={"identifier": "0321" + stamp, "password": "secret123"}))

p = call("GET", f"/admin/users/{cid}/permissions", A)
check(p.get("editable") and p.get("is_co_admin") and len(p["permissions"]) == 15 and all(x["allowed"] for x in p["permissions"]), "co-admin: 15 permissions (v1.9 adds news.manage), all on by default")
pt = call("GET", f"/admin/users/{tid}/permissions", A)
check(len(pt.get("permissions", [])) == 3 and all(x["group"] == "teacher" for x in pt["permissions"]), "teacher: only the 3 teacher permissions")
call("GET", f"/admin/users/{tid}/permissions", C, expect=403)        # co-admin cannot see others' permissions
call("PUT", f"/admin/users/{tid}/permissions", C, expect=403, json={"teacher.live_classes": False})
call("GET", f"/admin/users/{cid}/permissions", T, expect=403)        # plain teacher: admin route
call("PUT", f"/admin/users/{cid}/permissions", A, expect=422, json={"nope": False})

# co-admin can do everything before anything is switched off
call("GET", "/admin/leads", C)
call("GET", "/admin/lookups", C)
call("GET", "/admin/audit", C)
cb = call("POST", "/batches", C, json={"name": "Co class " + stamp})
ab = call("POST", "/batches", A, json={"name": "Admin class " + stamp, "monthly_fee": 1000})
call("PATCH", f"/batches/{ab['id']}", C, json={"time_slot": "5 PM"})
stu = call("POST", "/auth/register", json={"name": "Perm Student", "phone": "0333" + stamp, "password": "secret123", "role": "student",
                                         "subjects": "Maths", "preferred_timing": "Any", "class_level": "Class 9", "guardian_phone": "03331234567"})
sid = stu.get("user", {}).get("id")
call("POST", f"/batches/{ab['id']}/students", C, json={"student_ids": [sid]})

# switch off, one by one, and check the server refuses
off = {k: False for k in ["leads.manage", "settings.manage", "audit.view", "fees.manage", "courses.manage", "academics.manage",
                          "assign.students", "users.manage", "teacher_requests.approve", "enrollments.approve", "assign.teachers"]}
r = call("PUT", f"/admin/users/{cid}/permissions", A, json=off)
check(sum(1 for x in r.get("permissions", []) if not x["allowed"]) == 11, "11 co-admin permissions switched off")
check(call("GET", "/me", C)["permissions"]["leads.manage"] is False, "/me reflects the change")
call("GET", "/admin/leads", C, expect=403)
call("GET", "/admin/site-settings", C, expect=403)
call("PUT", "/admin/settings", C, expect=403, json={"discussion_enabled": True})
call("GET", "/admin/lookups", C, expect=403)
call("GET", "/admin/audit", C, expect=403)
call("PUT", "/fees", C, expect=403, json={"batch_id": ab["id"], "student_id": sid, "period": "2026-12", "amount": 1000, "status": "paid"})
call("POST", "/courses", C, expect=403, json={"name": "Nope course", "price": 10})
call("POST", "/batches", C, expect=403, json={"name": "Nope class"})
call("PATCH", f"/batches/{ab['id']}", C, expect=403, json={"time_slot": "6 PM"})
call("PATCH", f"/batches/{cb['id']}", C, json={"time_slot": "7 PM"})        # own class still editable
call("POST", f"/batches/{ab['id']}/subjects", C, expect=403, json={"name": "Physics"})
call("POST", f"/batches/{ab['id']}/students", C, expect=403, json={"student_ids": [sid]})
call("DELETE", f"/batches/{ab['id']}/students/{sid}", C, expect=403)
call("PATCH", f"/admin/users/{sid}", C, expect=403, json={"roll_no": "X-1"})
call("POST", f"/admin/users/{sid}/reset-password", C, expect=403)
call("PATCH", f"/students/{sid}", C, expect=403, json={"roll_no": "X-2"})
call("POST", "/students", C, expect=403, json={"name": "Nope Student"})
call("PUT", f"/admin/users/{sid}/teachers", C, expect=403, json={"batch_id": ab["id"], "teachers": []})
call("GET", "/admin/summary", C)                                              # dashboard still opens
call("GET", "/admin/users", C)
call("PUT", "/fees", A, json={"batch_id": ab["id"], "student_id": sid, "period": "2026-12", "amount": 1000, "status": "paid"})  # main admin unaffected

# teacher permissions
tb = call("POST", "/batches", T, json={"name": "T class " + stamp})
call("POST", "/live-classes", T, json={"batch_id": tb["id"], "title": "Allowed class", "start_now": False, "starts_at": "2030-01-01 10:00:00"})
call("PUT", f"/admin/users/{tid}/permissions", A, json={"teacher.live_classes": False, "teacher.create_classes": False, "teacher.create_students": False})
call("POST", "/live-classes", T, expect=403, json={"batch_id": tb["id"], "title": "Blocked class", "starts_at": "2030-01-01 10:00:00"})
call("POST", "/batches", T, expect=403, json={"name": "Blocked class"})
call("POST", "/students", T, expect=403, json={"name": "Blocked Student"})
call("GET", "/live-classes", T)                                               # can still see / join classes
check(any(i["kind"] == "permissions_changed" for i in call("GET", "/notifications", T)["items"]), "teacher told permissions changed")
check(any(a["action"] == "user.permissions" for a in call("GET", "/admin/audit", A)), "permission change in activity log")

# switching back on restores access
call("PUT", f"/admin/users/{cid}/permissions", A, json={k: True for k in off})
call("GET", "/admin/leads", C)
call("PATCH", f"/batches/{ab['id']}", C, json={"time_slot": "8 PM"})
call("PUT", f"/admin/users/{tid}/permissions", A, json={"teacher.live_classes": True})
call("POST", "/live-classes", T, json={"batch_id": tb["id"], "title": "Allowed again", "starts_at": "2030-01-02 10:00:00"})

# removing co-admin access: admin-panel permissions no longer apply
call("PATCH", f"/admin/users/{cid}", A, json={"extended_access": False})
C2 = tok(call("POST", "/auth/login", json={"identifier": "0321" + stamp, "password": "secret123"}))
call("GET", "/admin/leads", C2, expect=403)
check(call("GET", "/me", C2)["permissions"]["leads.manage"] is False, "ex co-admin has no admin permissions")

print("\nFAILURES:", fails or "none")
sys.exit(1 if fails else 0)
