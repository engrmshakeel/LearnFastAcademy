"""v2.5 API checks (Google Play readiness): self account deletion (students anonymised with fee records kept; teachers like
the admin's delete), public deletion requests handled by the admin, discussion message reports and blocks.
Run ONLY against a local/staging database, after the other suites. Needs the mysql client for two database checks.
Usage: LFA_API=http://127.0.0.1:8088/api LFA_ADMIN_PASSWORD=... python3 backend/tests/smoke_v25.py
"""
import os, sys, time, subprocess, requests
B = os.environ.get("LFA_API", "http://127.0.0.1:8088/api")
DB = os.environ.get("LFA_DB", "lfa")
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

def sql(q):
    return subprocess.run(["mysql", "-N", DB, "-e", q], capture_output=True, text=True).stdout.strip()

stamp = str(int(time.time()))[-7:]
tok = lambda x: x.get("access_token")
A = tok(call("POST", "/auth/login", json={"identifier": "03184097608", "password": os.environ.get("LFA_ADMIN_PASSWORD", "")}))
if not A: print("admin login failed"); sys.exit(1)

def new_student(n):
    s = call("POST", "/students", A, json={"name": f"V25 {n} {stamp}", "phone": f"03{n}{stamp}"[:11].ljust(11, "1"), "batch_ids": [bid]})
    t = tok(call("POST", "/auth/login", json={"identifier": s["username"], "password": s["temporary_password"]}))
    call("POST", "/me/password", t, json={"new_password": "v25-own-pass"})
    return s, t

b = call("POST", "/batches", A, json={"name": "V25 Class " + stamp, "grade": "8", "monthly_fee": 2500})
bid = b["id"]
call("PUT", "/admin/settings", A, json={"discussion_enabled": True, "discussion_students_can_post": True})
s1, S1 = new_student("45")
s2, S2 = new_student("46")

# ---- discussion: report, review, block
m1 = call("POST", "/discussions", S1, json={"batch_id": bid, "body": "Rude message " + stamp})
m2 = call("POST", "/discussions", S1, json={"batch_id": bid, "body": "Normal message " + stamp})
call("POST", f"/discussions/{m1['id']}/report", S1, json={"reason": "mine"}, expect=422)
r = call("POST", f"/discussions/{m1['id']}/report", S2, json={"reason": "Insulting"})
check(r.get("reported") is True, "student reports a message")
call("POST", f"/discussions/{m1['id']}/report", S2, json={"reason": "again"})  # repeat is harmless
call("GET", "/discussions/reports", S2, expect=403)
rep = call("GET", "/discussions/reports", A)
mine = [x for x in rep.get("items", []) if x["message_id"] == m1["id"]]
check(len(mine) == 1 and mine[0]["reason"] == "Insulting" and mine[0]["reporter_name"].startswith("V25 46") and rep["open"] >= 1, "admin sees the report with reason and reporter")
call("POST", f"/discussions/reports/{mine[0]['id']}", A, json={"action": "remove"})
msgs = call("GET", f"/discussions?batch_id={bid}", S2)["messages"]
check(any(x["id"] == m1["id"] and x["is_deleted"] and x["body"] == "" for x in msgs), "removed message is hidden for everyone")
check(call("GET", "/discussions/reports?status=removed", A)["items"][0]["message_id"] == m1["id"], "report closed as removed")
call("POST", "/discussions/block", S2, json={"user_id": 1}, expect=422)          # the academy cannot be blocked
call("POST", "/discussions/block", S2, json={"user_id": s2["id"]}, expect=422)   # not yourself
call("POST", "/discussions/block", S2, json={"user_id": s1["id"]})
d = call("GET", f"/discussions?batch_id={bid}", S2)
check(not any(x["author_id"] == s1["id"] for x in d["messages"]) and any(x["id"] == s1["id"] for x in d["blocked"]), "blocked student's messages hidden, listed as blocked")
check(any(x["author_id"] == s1["id"] for x in call("GET", f"/discussions?batch_id={bid}", A)["messages"]), "others still see them")
call("DELETE", f"/discussions/block/{s1['id']}", S2)
check(any(x["id"] == m2["id"] for x in call("GET", f"/discussions?batch_id={bid}", S2)["messages"]), "unblock shows them again")

# ---- self delete (student): personal data gone, fees kept anonymised
sql(f"INSERT INTO fee_records (student_id, batch_id, period, amount, status) VALUES ({s1['id']}, {bid}, '2026-12', 2500, 'paid')")
sql(f"INSERT INTO payments (ref, student_id, batch_id, amount, method, txn_ref, paid_on, note, status) VALUES ('PV25{stamp}', {s1['id']}, {bid}, 2500, 'jazzcash', 'T{stamp}', CURDATE(), 'my note', 'approved')")
call("POST", "/me/delete", S1, json={"password": "wrong-pass", "confirm": "DELETE"}, expect=422)
call("POST", "/me/delete", S1, json={"password": "v25-own-pass", "confirm": "delete"}, expect=409)
call("POST", "/me/delete", A, json={"password": "x", "confirm": "DELETE"}, expect=422)
call("POST", "/me/delete", S1, json={"password": "v25-own-pass", "confirm": "DELETE"})
call("POST", "/auth/login", json={"identifier": s1["username"], "password": "v25-own-pass"}, expect=401)
call("GET", "/me", S1, expect=401)
row = sql(f"SELECT name, IFNULL(phone,'-'), IFNULL(username,'-'), is_active, deleted_at IS NOT NULL FROM users WHERE id = {s1['id']}").split("\t")
check(row[0].startswith("Deleted student LFA-") and row[1] == "-" and row[2] == "-" and row[3] == "0" and row[4] == "1", "account anonymised and closed")
check(sql(f"SELECT COUNT(*) FROM fee_records WHERE student_id = {s1['id']}") == "1", "fee record kept")
check(sql(f"SELECT COUNT(*), IFNULL(MAX(note),'-') FROM payments WHERE student_id = {s1['id']}") == "1\t-", "payment kept, note removed")
check(sql(f"SELECT COUNT(*) FROM batch_students WHERE student_id = {s1['id']}") == "0" and sql(f"SELECT COUNT(*) FROM discussion_messages WHERE user_id = {s1['id']}") == "0"
      and sql(f"SELECT COUNT(*) FROM user_profiles WHERE user_id = {s1['id']}") == "0", "classes, messages and profile removed")
audit = str(call("GET", "/admin/audit?limit=30", A))
check("account.self_delete" in audit and "v25-own-pass" not in audit, "self-delete in the audit log (no password)")

# ---- self delete (teacher): their class stays with the admin
t = call("POST", "/admin/teacher-accounts", A, json={"name": "V25 Teacher " + stamp, "phone": "0350" + stamp})
T = tok(call("POST", "/auth/login", json={"identifier": "0350" + stamp, "password": t["temporary_password"]}))
tb = call("POST", "/batches", T, json={"name": "V25 Teacher class " + stamp}, expect=None)
call("POST", "/me/delete", T, json={"password": t["temporary_password"], "confirm": "DELETE"})
check(sql(f"SELECT COUNT(*) FROM users WHERE id = {t['id']}") == "0", "teacher account deleted")
if tb.get("id"): check(sql(f"SELECT created_by FROM batches WHERE id = {tb['id']}") == "1", "teacher's class kept, moved to the admin")

# ---- public deletion request (no sign-in) handled by the admin
req = call("POST", "/account-deletion-requests", json={"name": "V25 46", "phone": f"0346{stamp}"[:11].ljust(11, "1"), "note": "Please delete"})
check(req.get("received") is True and "7 days" in req.get("message", ""), "public request accepted")
call("POST", "/account-deletion-requests", json={"name": "x", "phone": "12"}, expect=422)
call("GET", "/admin/deletion-requests", S2, expect=403)
lst = call("GET", "/admin/deletion-requests", A)
it = [x for x in lst.get("items", []) if x["id"] == req["id"]]
check(it and it[0]["user_id"] == s2["id"] and it[0]["account_name"].startswith("V25 46"), "request matched to the account by phone")
call("PATCH", f"/admin/deletion-requests/{req['id']}", A, json={"action": "delete", "confirm_name": "wrong"}, expect=409)
call("PATCH", f"/admin/deletion-requests/{req['id']}", A, json={"action": "delete", "confirm_name": it[0]["account_name"]})
call("GET", "/me", S2, expect=401)
check(call("GET", "/admin/deletion-requests?status=done", A)["items"][0]["id"] == req["id"], "request closed as done")

v = call("GET", "/app/version")
check(v.get("latest_version_code", 0) >= 15, "version endpoint offers 2.5 or later")
print("\nFAILURES:", fails if fails else "none")
sys.exit(1 if fails else 0)
