"""v1.6 stage 3 (invoices and fee payments) API checks. Run ONLY against a local/staging database, after the other suites.
Usage: LFA_API=http://127.0.0.1:8088/api LFA_ADMIN_PASSWORD=... python3 backend/tests/smoke_v16_3.py
"""
import os, sys, time, datetime, zlib, struct, requests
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

def png(seed):
    raw = b"".join(b"\x00" + bytes([(seed * 11 + i) % 256, (seed * 3) % 256, 55]) * 4 for i in range(4))
    ch = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)
    return b"\x89PNG\r\n\x1a\n" + ch(b"IHDR", struct.pack(">IIBBBBB", 4, 4, 8, 2, 0, 0, 0)) + ch(b"IDAT", zlib.compress(raw)) + ch(b"IEND", b"")

def proof(tok, seed):
    r = requests.post(B + "/files", headers={"Authorization": "Bearer " + tok}, data={"purpose": "payment"},
                      files={"file": (f"pay{seed}.png", png(seed), "image/png")}).json()
    check("id" in r, f"screenshot {seed} uploaded")
    return r.get("id")

tok = lambda x: x.get("access_token")
A = tok(call("POST", "/auth/login", json={"identifier": "03184097608", "password": os.environ.get("LFA_ADMIN_PASSWORD", "")}))
if not A: print("admin login failed"); sys.exit(1)
call("PUT", "/admin/settings", A, json={"student_signup_enabled": True, "teacher_signup_enabled": True})
stamp = str(int(time.time()))[-7:]
seed = int(stamp) % 200
today = datetime.date.today().isoformat()
period = datetime.date.today().strftime("%Y-%m")

def student(prefix, name):
    s = call("POST", "/auth/register", json={"name": name, "phone": prefix + stamp, "password": "secret123", "role": "student", "subjects": "Maths",
                                             "preferred_timing": "Any", "class_level": "Class 9", "guardian_phone": "03331234567", "parent_name": "Mr Parent"})
    return s["user"]["id"], tok(s)
s1, S1 = student("0341", "Fee Student " + stamp)
s2, S2 = student("0342", "Other Student " + stamp)
b = call("POST", "/batches", A, json={"name": "Fee class " + stamp, "grade": "9", "monthly_fee": 2500})
call("POST", f"/batches/{b['id']}/students", A, json={"student_ids": [s1, s2]})

# ---- invoices
g = call("POST", "/admin/invoices/generate", A, json={"batch_id": b["id"], "period": period, "due_date": today})
check(g.get("created") == 2, "two invoices generated")
g2 = call("POST", "/admin/invoices/generate", A, json={"batch_id": b["id"], "period": period})
check(g2.get("created") == 0 and g2.get("skipped") == 2, "generating again creates no duplicates")
call("POST", "/admin/invoices/generate", A, expect=422, json={"batch_id": b["id"], "period": "12-2026"})
m = call("GET", "/me/fees", S1)
inv = m["invoices"][0]
check(inv["status"] == "due" and inv["amount"] == 2500 and inv["balance"] == 2500 and inv["invoice_no"].startswith("INV-"), "invoice due with balance")
check(m["outstanding"] == 2500 and m["student"]["student_code"].startswith("LFA-") and m["student"]["parent_name"] == "Mr Parent"
      and m["student"]["batch"].startswith("Fee class"), "student info auto-filled")
check(any(n["kind"] == "invoice" for n in call("GET", "/notifications", S1)["items"]), "student notified of invoice")
inv2 = call("GET", "/me/fees", S2)["invoices"][0]

# ---- submission + validation
p1 = proof(S1, seed)
base = {"fee_id": inv["id"], "amount": 1000, "method": "jazzcash", "txn_ref": "T" + stamp + "A", "paid_on": today, "proof_file_id": p1,
        "ocr_text": f"JazzCash\nAmount Rs. 1,000\nTo 0300 4097608\nTID: T{stamp}A"}
call("POST", "/payments", S1, expect=422, json=dict(base, txn_ref="12"))
call("POST", "/payments", S1, expect=422, json=dict(base, paid_on="2099-01-01"))
call("POST", "/payments", S1, expect=422, json=dict(base, method="easypaisa"))
call("POST", "/payments", S1, expect=422, json=dict(base, fee_id=inv2["id"]))                 # someone else's invoice
call("POST", "/payments", S1, expect=422, json=dict(base, amount=0))
call("POST", "/payments", S2, expect=422, json=dict(base, fee_id=inv2["id"]))                 # someone else's screenshot
call("POST", "/payments", A, expect=403, json=base)
pay = call("POST", "/payments", S1, json=base)
check(pay.get("status") == "pending" and pay.get("status_label") == "Pending Verification" and pay.get("ref", "").startswith("PAY-"), "saved as Pending Verification with a reference")
check(pay.get("student", {}).get("roll_no") is None and pay.get("academy", {}).get("phone") == "0300-4097608", "payment carries student + academy details")
call("POST", "/payments", S1, expect=409, json=dict(base, proof_file_id=proof(S1, seed + 1)))    # same transaction ID
call("POST", "/payments", S1, expect=409, json=dict(base, txn_ref="T" + stamp + "B"))          # same screenshot
check(call("GET", "/me/fees", S1)["invoices"][0]["pending_payment"] is True, "invoice shows a payment waiting")
check(any(n["kind"] == "fee_payment" for n in call("GET", "/notifications", A)["items"]), "admin notified of payment")

# ---- admin review
lst = call("GET", "/payments?status=pending", A)
mine = [x for x in lst if x["id"] == pay["id"]][0]
c = mine["checks"]
check(c["amount_matches"] is False and c["receipt_amount_matches"] is True and c["account_matches"] is True and c["ref_on_receipt"] is True
      and c["duplicate_ref"] is False and c["duplicate_image"] is False, "admin checks computed")
check(mine["invoice_balance"] == 2500, "admin sees invoice balance")
call("GET", "/payments", S2)                                                                    # student: own list only
check(not any(x["id"] == pay["id"] for x in call("GET", "/payments", S2)), "students only see their own payments")
call("GET", f"/payments/{pay['id']}", S2, expect=404)
call("POST", f"/admin/payments/{pay['id']}/approve", S1, expect=403)
call("POST", f"/admin/payments/{pay['id']}/reject", A, expect=422, json={})                     # reason required
rej = call("POST", f"/admin/payments/{pay['id']}/reject", A, json={"admin_note": "Screenshot does not show the amount"})
check(rej.get("status") == "rejected" and rej.get("proof_file_id") == p1, "rejected; screenshot kept")
check(any(n["kind"] == "payment_rejected" and "does not show" in (n["body"] or "") for n in call("GET", "/notifications", S1)["items"]), "student told why")
call("POST", f"/admin/payments/{pay['id']}/approve", A, expect=409)
check(call("GET", "/me/fees", S1)["invoices"][0]["balance"] == 2500, "rejection leaves the invoice unpaid")

# corrected payment with the same transaction ID is allowed after a rejection
pay2 = call("POST", "/payments", S1, json=dict(base, proof_file_id=proof(S1, seed + 2)))
ok2 = call("POST", f"/admin/payments/{pay2['id']}/approve", A, json={"admin_note": "Checked in JazzCash"})
check(ok2.get("status") == "approved" and ok2.get("receipt_no", "").startswith("RCT-"), "approved with receipt number")
i = call("GET", "/me/fees", S1)["invoices"][0]
check(i["paid_amount"] == 1000 and i["balance"] == 1500 and i["status"] == "due", "partial payment recorded")
check(any(n["kind"] == "payment_approved" for n in call("GET", "/notifications", S1)["items"]), "student told payment confirmed")
pay3 = call("POST", "/payments", S1, json=dict(base, amount=1500, method="bank", txn_ref="BAH" + stamp, proof_file_id=proof(S1, seed + 3), ocr_text=None))
call("POST", f"/admin/payments/{pay3['id']}/approve", A)
i = call("GET", "/me/fees", S1)["invoices"][0]
check(i["status"] == "paid" and i["balance"] == 0 and i["paid_amount"] == 2500 and i["paid_at"], "invoice fully paid")
check(call("GET", "/me/fees", S1)["outstanding"] == 0, "nothing outstanding")
call("POST", "/payments", S1, expect=422, json=dict(base, txn_ref="X" + stamp, proof_file_id=proof(S1, seed + 4)))  # paid invoice

# ---- general payment without an invoice, applied by the admin
pay4 = call("POST", "/payments", S2, json={"amount": 2500, "method": "jazzcash", "txn_ref": "G" + stamp, "paid_on": today, "proof_file_id": proof(S2, seed + 5)})
call("POST", f"/admin/payments/{pay4['id']}/approve", A, expect=422, json={"fee_id": inv["id"]})   # not this student's invoice
call("POST", f"/admin/payments/{pay4['id']}/approve", A, json={"fee_id": inv2["id"]})
check(call("GET", "/me/fees", S2)["invoices"][0]["status"] == "paid", "admin applied a general payment to the invoice")

# ---- invoice view, teacher read-only view, receipts
iv = call("GET", f"/invoices/{inv['id']}", S1)
check(len(iv.get("payments", [])) == 3 and iv["academy"]["name"] == "Learn Fast Academy", "invoice with its payments")
call("GET", f"/invoices/{inv['id']}", S2, expect=404)
call("GET", f"/invoices/{inv['id']}", A)
r = call("GET", f"/payments/{pay3['id']}", S1)
check(r.get("receipt_no") and r.get("decided_at") and r.get("method_label") == "Bank Al Habib", "receipt details")
fees = call("GET", f"/fees?batch_id={b['id']}&period={period}", A)
row = [x for x in fees if x["student_id"] == s1][0]
check(row["status"] == "paid" and row["paid_amount"] == 2500 and row["last_payment_at"] and row["invoice_no"], "fee list shows payments")

au = {a["action"] for a in call("GET", "/admin/audit", A)}
check({"payment.approve", "payment.reject", "invoices.generate"} <= au, "activity log entries")

print("\nFAILURES:", fails or "none")
sys.exit(1 if fails else 0)
