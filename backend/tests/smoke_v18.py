"""v1.8 API checks: Integrations (API keys), editable academy WhatsApp number, WhatsApp to parents and share links.
Run ONLY against a local/staging database, after the other suites.
Usage: LFA_API=http://127.0.0.1:8088/api LFA_ADMIN_PASSWORD=... python3 backend/tests/smoke_v18.py
"""
import os, sys, time, datetime, zlib, struct, subprocess, tempfile, urllib.parse, requests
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
    raw = b"".join(b"\x00" + bytes([(seed * 7 + i) % 256, (seed * 5) % 256, 99]) * 4 for i in range(4))
    ch = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)
    return b"\x89PNG\r\n\x1a\n" + ch(b"IHDR", struct.pack(">IIBBBBB", 4, 4, 8, 2, 0, 0, 0)) + ch(b"IDAT", zlib.compress(raw)) + ch(b"IEND", b"")

tok = lambda x: x.get("access_token")
A = tok(call("POST", "/auth/login", json={"identifier": "03184097608", "password": os.environ.get("LFA_ADMIN_PASSWORD", "")}))
if not A: print("admin login failed"); sys.exit(1)
call("PUT", "/admin/settings", A, json={"student_signup_enabled": True, "teacher_signup_enabled": True})
stamp = str(int(time.time()))[-7:]
seed = int(stamp) % 150 + 50
today = datetime.date.today().isoformat()
period = datetime.date.today().strftime("%Y-%m")

def teacher(prefix, name):
    call("POST", "/auth/register", json={"name": name, "phone": prefix + stamp, "password": "secret123", "role": "teacher",
                                         "subjects": "Maths", "preferred_timing": "Any", "qualification": "MSc"})
    uid = [u for u in call("GET", "/approvals", A) if u["phone"].endswith(stamp) and u["name"] == name][0]["id"]
    call("POST", f"/approvals/{uid}/approve", A)
    return uid
cid = teacher("0323", "Keys CoAdmin " + stamp)
call("PATCH", f"/admin/users/{cid}", A, json={"extended_access": True})
C = tok(call("POST", "/auth/login", json={"identifier": "0323" + stamp, "password": "secret123"}))
s = call("POST", "/auth/register", json={"name": "WA Student " + stamp, "phone": "0343" + stamp, "password": "secret123", "role": "student",
                                         "subjects": "Maths", "preferred_timing": "Any", "class_level": "Class 10", "guardian_phone": "03331234567",
                                         "parent_name": "Mr Khan"})
sid, S = s["user"]["id"], tok(s)

# ---- Integrations: main admin only, secrets never returned
d = call("GET", "/admin/integrations", A)
names = [x["name"] for x in d.get("integrations", [])]
check({"jaas", "whatsapp_cloud", "zoom", "google", "smtp"} <= set(names), "five original integrations listed (2.5 adds google_play)")
call("GET", "/admin/integrations", C, expect=403)
call("GET", "/admin/integrations", S, expect=403)
call("PUT", "/admin/integrations/jaas", C, expect=403, json={"app_id": "x"})
call("PUT", "/admin/integrations/nope", A, expect=404, json={"x": "1"})
call("PUT", "/admin/integrations/jaas", A, expect=422, json={"app_id": "not-an-app"})
call("PUT", "/admin/integrations/jaas", A, expect=422, json={"private_key": "-----BEGIN PRIVATE KEY-----\nnope\n-----END PRIVATE KEY-----"})
call("PUT", "/admin/integrations/jaas", A, expect=422, json={"unknown": "1"})
app = "vpaas-magic-cookie-" + "ab12" * 8
call("PUT", "/admin/integrations/jaas", A, expect=422, json={"app_id": app, "key_id": "vpaas-magic-cookie-" + "cd34" * 8 + "/k1"})  # other app
with tempfile.TemporaryDirectory() as t:
    subprocess.run(["openssl", "genpkey", "-algorithm", "RSA", "-pkeyopt", "rsa_keygen_bits:2048", "-out", t + "/k.pem"], check=True, capture_output=True)
    pem = open(t + "/k.pem").read()
r = call("PUT", "/admin/integrations/jaas", A, json={"app_id": app, "key_id": app + "/k1abc", "private_key": pem})
check(sorted(r.get("changed", [])) == ["app_id", "key_id", "private_key"], "three JaaS fields saved")
j = [x for x in r.get("integrations", []) if x["name"] == "jaas"][0]
f = {x["key"]: x for x in j["fields"]}
check(j["configured"] and f["app_id"]["value"] == app and f["app_id"]["source"] == "admin", "App ID shown back, from admin")
check(f["private_key"]["value"] is None and "Private key saved" in (f["private_key"]["masked"] or "") and pem.splitlines()[1] not in str(j), "private key never sent back")
r = call("PUT", "/admin/integrations/jaas", A, json={"app_id": "", "key_id": "  "})
check(r.get("changed") == [], "empty fields keep saved values")
t = call("POST", "/admin/integrations/jaas/test", A)
check(t.get("ok") is True, "JaaS key test signs a token")
call("POST", "/admin/integrations/zoom/test", A, expect=422)
w = call("PUT", "/admin/integrations/whatsapp_cloud", A, json={"phone_number_id": "123456789", "access_token": "EAAGsecretTOKEN9876"})
wf = {x["key"]: x for x in [x for x in w["integrations"] if x["name"] == "whatsapp_cloud"][0]["fields"]}
check(wf["access_token"]["masked"] == "••••9876" and wf["access_token"]["value"] is None and "EAAGsecret" not in str(w), "token masked")
call("PUT", "/admin/integrations/smtp", A, expect=422, json={"port": "99999"})
call("PUT", "/admin/integrations/smtp", A, expect=422, json={"from_email": "nope"})
call("PUT", "/admin/integrations/smtp", A, json={"host": "smtp.hostinger.com", "port": "465", "password": "pw-secret-1"})
audit = call("GET", "/admin/audit", A)
ia = [a for a in audit if a["action"] == "integration.update"]
check(len(ia) >= 3 and "pw-secret" not in str(audit) and "EAAG" not in str(audit) and "PRIVATE" not in str(audit), "audit logs field names only")

# a live class now opens with the admin-saved JaaS keys
b = call("POST", "/batches", A, json={"name": "WA class " + stamp, "grade": "10", "monthly_fee": 3000})
call("POST", f"/batches/{b['id']}/students", A, json={"student_ids": [sid]})
lc = call("POST", "/live-classes", A, json={"batch_id": b["id"], "title": "Keys check " + stamp, "start_now": True})
jn = call("POST", f"/live-classes/{lc['id']}/join", S)
e = jn.get("embed") or {}
check(e.get("domain") == "8x8.vc" and e.get("room", "").startswith(app + "/") and e.get("url", "").startswith(f"https://8x8.vc/{app}/"), "live class uses saved JaaS keys")
hdr = e.get("jwt", "").split(".")[0]
import base64, json as _j
check(_j.loads(base64.urlsafe_b64decode(hdr + "==")).get("kid") == app + "/k1abc", "token signed with saved key ID")
call("DELETE", "/admin/integrations/jaas", C, expect=403)
r = call("DELETE", "/admin/integrations/jaas", A)
check(r.get("removed") == 3, "JaaS keys removed")
call("DELETE", "/admin/integrations/whatsapp_cloud", A)
call("DELETE", "/admin/integrations/smtp", A)

# ---- editable academy WhatsApp number
call("PUT", "/admin/site-settings", A, expect=422, json={"academy_whatsapp": "call me"})
call("PUT", "/admin/site-settings", A, expect=422, json={"academy_whatsapp": "12345"})
call("PUT", "/admin/site-settings", C, json={"academy_whatsapp": "0300-1112223"})          # co-admin with settings.manage
sc = call("GET", "/site/config")
check(sc.get("academy_whatsapp") == "0300-1112223" and sc.get("academy_whatsapp_intl") == "923001112223", "new WhatsApp number on the website/app config")

# ---- WhatsApp to parents: invoice
call("POST", "/admin/invoices/generate", A, json={"batch_id": b["id"], "period": period, "due_date": today})
inv = call("GET", "/me/fees", S)["invoices"][0]
call("POST", "/admin/whatsapp/prepare", S, expect=403, json={"kind": "invoice", "id": inv["id"]})
call("POST", "/admin/whatsapp/prepare", A, expect=422, json={"kind": "sms", "id": inv["id"]})
call("POST", "/admin/whatsapp/prepare", A, expect=404, json={"kind": "invoice", "id": 99999999})
p = call("POST", "/admin/whatsapp/prepare", A, json={"kind": "invoice", "id": inv["id"]})
check(p.get("to") == "923331234567" and p.get("to_label") == "Parent's phone", "parent's number from the sign-up form")
check(inv["invoice_no"] in p.get("message", "") and "Mr Khan" in p["message"] and "Rs 3,000" in p["message"] and "0300-1112223" in p["message"]
      and p["link"] in p["message"], "invoice message text")
check(p.get("wa_url", "").startswith("https://wa.me/923331234567?text=") and p.get("app_url", "").startswith("whatsapp://send?phone=923331234567&text="), "WhatsApp links")
q = urllib.parse.parse_qs(urllib.parse.urlparse(p["link"]).query)
check(p["link"].startswith("https://learnfastacademy.site/share/?k=invoice"), "share link on the website")
sh = call("GET", f"/share/invoice/{inv['id']}?e={q['e'][0]}&t={q['t'][0]}")
check(sh.get("invoice", {}).get("invoice_no") == inv["invoice_no"] and sh["student"]["name"].startswith("WA Student") and "phone" not in sh["student"]
      and sh.get("academy", {}).get("whatsapp") == "0300-1112223" and sh["academy"]["payment_accounts"], "shared invoice (no phone numbers)")
call("GET", f"/share/invoice/{inv['id']}?e={q['e'][0]}&t={'0' * 32}", expect=404)                     # wrong signature
call("GET", f"/share/invoice/{inv['id'] + 1}?e={q['e'][0]}&t={q['t'][0]}", expect=404)                # other invoice
call("GET", f"/share/invoice/{inv['id']}?e={int(q['e'][0]) + 1}&t={q['t'][0]}", expect=404)           # changed expiry
call("GET", f"/share/receipt/{inv['id']}?e={q['e'][0]}&t={q['t'][0]}", expect=404)                    # other kind

# parent's WhatsApp number wins over the phone number
call("PATCH", "/me", S, json={"guardian_whatsapp": "0345-1234567"})
p = call("POST", "/admin/whatsapp/prepare", C, json={"kind": "invoice", "id": inv["id"]})
check(p.get("to") == "923451234567" and p.get("to_label") == "Parent's WhatsApp", "parent's WhatsApp number preferred")

# ---- receipt: only after approval
up = requests.post(B + "/files", headers={"Authorization": "Bearer " + S}, data={"purpose": "payment"},
                   files={"file": (f"wa{seed}.png", png(seed), "image/png")}).json()
pay = call("POST", "/payments", S, json={"fee_id": inv["id"], "amount": 3000, "method": "bank", "txn_ref": "WA" + stamp, "paid_on": today, "proof_file_id": up.get("id")})
call("POST", "/admin/whatsapp/prepare", A, expect=422, json={"kind": "receipt", "id": pay["id"]})
ok = call("POST", f"/admin/payments/{pay['id']}/approve", A, json={})
p = call("POST", "/admin/whatsapp/prepare", A, json={"kind": "receipt", "id": pay["id"]})
check(ok.get("receipt_no", "") in p.get("message", "") and "fully paid" in p["message"] and "Rs 3,000" in p["message"], "receipt message")
q = urllib.parse.parse_qs(urllib.parse.urlparse(p["link"]).query)
sh = call("GET", f"/share/receipt/{pay['id']}?e={q['e'][0]}&t={q['t'][0]}")
check(sh.get("payment", {}).get("receipt_no") == ok.get("receipt_no") and sh["payment"]["invoice_balance"] == 0, "shared receipt")
sh = call("GET", f"/share/invoice/{inv['id']}?" + urllib.parse.urlparse(call("POST", "/admin/whatsapp/prepare", A, json={"kind": "invoice", "id": inv["id"]})["link"]).query.split("&", 2)[2])
check(sh.get("invoice", {}).get("status") == "paid" and len(sh.get("payments", [])) == 1, "shared invoice shows the payment")

# ---- progress report
p = call("POST", "/admin/whatsapp/prepare", C, json={"kind": "report", "id": sid})
check("Progress report" in p.get("message", "") and "Attendance" in p["message"] and "nothing due" in p["message"], "report message")
call("POST", "/admin/whatsapp/prepare", A, expect=404, json={"kind": "report", "id": cid})        # a teacher has no report
q = urllib.parse.parse_qs(urllib.parse.urlparse(p["link"]).query)
sh = call("GET", f"/share/report/{sid}?e={q['e'][0]}&t={q['t'][0]}")
check(sh.get("report", {}).get("period") == "Last 30 days" and sh["report"]["fee_balance"] == 0, "shared report")

lg = call("GET", "/admin/whatsapp/log", A)
check(len([x for x in lg if x["student_id"] == sid]) >= 5 and lg[0]["sent_by_name"], "messages logged")
call("GET", "/admin/whatsapp/log", S, expect=403)

call("PUT", "/admin/site-settings", A, json={"academy_whatsapp": "0300-4097608"})
v = call("GET", "/app/version")
check(v.get("latest_version_code", 0) >= 8, "version endpoint offers 1.8 or later")

print(f"\n{len(fails)} failure(s)" if fails else "\nALL v1.8 CHECKS PASSED")
sys.exit(1 if fails else 0)
