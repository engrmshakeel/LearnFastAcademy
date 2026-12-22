"""Fills a FRESH local database with believable demo content for store screenshots. Local only."""
import requests, os, sys, hashlib, json
B = os.environ.get("LFA_API", "http://127.0.0.1:8088/api")

def call(m, path, tok=None, **kw):
    h = kw.pop("headers", {})
    if tok: h["Authorization"] = "Bearer " + tok
    r = requests.request(m, B + path, headers=h, **kw)
    if r.status_code >= 400:
        print("FAIL", m, path, r.status_code, r.text[:300]); sys.exit(1)
    try: return r.json()
    except Exception: return r

def tok(x): return x["tokens"]["access_token"] if "tokens" in x else x.get("access_token")

A = tok(call("POST", "/auth/login", json={"identifier": "03184097608", "password": os.environ["LFA_ADMIN_PASSWORD"]}))

def pdf(title):
    body = f"BT /F1 24 Tf 72 720 Td ({title}) Tj ET".encode()
    objs = [b"<< /Type /Catalog /Pages 2 0 R >>", b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
            b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>",
            b"<< /Length %d >>\nstream\n" % len(body) + body + b"\nendstream", b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>"]
    out, offs = b"%PDF-1.4\n", []
    for i, o in enumerate(objs, 1):
        offs.append(len(out)); out += b"%d 0 obj\n" % i + o + b"\nendobj\n"
    x = len(out)
    out += b"xref\n0 %d\n0000000000 65535 f \n" % (len(objs) + 1) + b"".join(b"%010d 00000 n \n" % o for o in offs)
    out += b"%" + os.urandom(1) * 0 + b" " * (700_000 + len(title) * 9173) + b"\n"
    return out + b"trailer\n<< /Size %d /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF\n" % (len(objs) + 1, x)

b = call("POST", "/batches", A, json={"name": "Class 10 Science", "grade": "10", "monthly_fee": 3500})
bid = b["id"]
subs = {n: call("POST", f"/batches/{bid}/subjects", A, json={"name": n}) for n in ("Physics", "Chemistry", "Mathematics", "English")}
ch = {
    "Physics": call("POST", f"/subjects/{subs['Physics']['id']}/chapters", A, json={"title": "Forces and Motion"}),
    "Chemistry": call("POST", f"/subjects/{subs['Chemistry']['id']}/chapters", A, json={"title": "Chemical Bonding"}),
    "Mathematics": call("POST", f"/subjects/{subs['Mathematics']['id']}/chapters", A, json={"title": "Quadratic Equations"}),
    "English": call("POST", f"/subjects/{subs['English']['id']}/chapters", A, json={"title": "Essay Writing"}),
}
for n, t in (("Physics", "Work and Energy"), ("Chemistry", "Acids and Bases"), ("Mathematics", "Matrices and Determinants")):
    call("POST", f"/subjects/{subs[n]['id']}/chapters", A, json={"title": t})

names = [("Ayesha Khan", "10-01"), ("Hamza Ali", "10-02"), ("Fatima Noor", "10-03"), ("Usman Tariq", "10-04"), ("Zainab Raza", "10-05"), ("Bilal Ahmed", "10-06")]
studs = []
for i, (n, roll) in enumerate(names):
    s = call("POST", "/students", A, json={"name": n, "phone": "0345%07d" % (1200000 + i), "roll_no": roll, "batch_ids": [bid],
                                         "username": n.split()[0].lower() + ".demo", "class_level": "Class 10"})
    studs.append(s)
call("POST", f"/batches/{bid}/students", A, json={"student_ids": [s["id"] for s in studs]})

tokens = []
for s, (n, roll) in zip(studs, names):
    t = tok(call("POST", "/auth/login", json={"identifier": roll, "password": s["temporary_password"]}))
    call("POST", "/me/password", t, json={"new_password": "DemoPass2026"})
    tokens.append(t)

for kind, title, author, sub in (("book", "Physics 10 Textbook", "Sindh Textbook Board", "Physics"),
                                 ("note", "Chemical Bonding: Short Notes", "Sir Kamran", "Chemistry"),
                                 ("book", "Mathematics 10 Textbook", "Sindh Textbook Board", "Mathematics"),
                                 ("note", "Quadratic Formula Practice Sheet", "Miss Hina", "Mathematics"),
                                 ("note", "Essay Writing Guide", "Miss Sana", "English")):
    f = call("POST", "/files", A, data={"purpose": "material"}, files={"file": (title + ".pdf", pdf(title), "application/pdf")})
    call("POST", "/materials", A, json={"batch_id": bid, "subject_id": subs[sub]["id"], "chapter_id": ch[sub]["id"], "kind": kind, "title": title, "author": author, "file_id": f["id"]})

def video(title, sub, secs):
    mp4 = b"\x00\x00\x00\x18ftypmp42" + os.urandom(200000)
    up = call("POST", "/uploads", A, json={"purpose": "video", "file_name": "lesson.mp4", "mime": "video/mp4", "total_bytes": len(mp4), "sha256": hashlib.sha256(mp4).hexdigest()})
    cb = up["chunk_bytes"]
    for i in range(0, (len(mp4) + cb - 1) // cb):
        call("PUT", f"/uploads/{up['upload_id']}/chunks/{i}", A, data=mp4[i*cb:(i+1)*cb], headers={"Content-Type": "application/octet-stream"})
    vf = call("POST", f"/uploads/{up['upload_id']}/complete", A)
    return call("POST", "/videos", A, json={"batch_id": bid, "subject_id": subs[sub]["id"], "chapter_id": ch[sub]["id"], "title": title, "file_id": vf["id"], "duration_sec": secs})
v1 = video("Newton's Second Law Explained", "Physics", 754)
video("Ionic and Covalent Bonds", "Chemistry", 912)
video("Solving Quadratics by Factorisation", "Mathematics", 1088)
call("PUT", f"/videos/{v1['id']}/progress", tokens[0], json={"position_sec": 400, "completed": False})

call("POST", "/assignments", A, json={"batch_id": bid, "subject_id": subs["Physics"]["id"], "title": "Exercise 3.1: Numericals on Force", "due_at": "2026-12-30 20:00:00", "max_marks": 10,
                                     "instructions": "Solve questions 1 to 8. Show all working and units."})
call("POST", "/assignments", A, json={"batch_id": bid, "subject_id": subs["English"]["id"], "title": "Essay: My Favourite Book", "due_at": "2027-01-04 20:00:00", "max_marks": 20})

def test(title, sub, qs, attempt_scores):
    t = call("POST", "/tests", A, json={"batch_id": bid, "subject_id": subs[sub]["id"], "chapter_id": ch[sub]["id"], "title": title, "duration_min": 15})
    for body, opts, ci in qs:
        call("POST", f"/tests/{t['id']}/questions", A, json={"qtype": "mcq", "body": body, "options": opts, "correct_index": ci, "marks": 1})
    call("PATCH", f"/tests/{t['id']}", A, json={"is_published": True})
    for k, tk in enumerate(tokens[1:], 1):
        if k > attempt_scores: break
        at = call("POST", f"/tests/{t['id']}/attempts", tk)
        ans = [{"question_id": q["id"], "selected_index": (i + k) % 3} for i, q in enumerate(at["questions"])]
        call("POST", f"/attempts/{at['attempt_id']}/submit", tk, json={"answers": ans})
    return t
PHY = [("What is the SI unit of force?", ["Joule", "Newton", "Watt", "Pascal"], 1),
       ("F = m × a is Newton's ...", ["First law", "Second law", "Third law", "Law of gravitation"], 1),
       ("A body at rest stays at rest unless ...", ["it is heavy", "a force acts on it", "it is in water", "it is cold"], 1),
       ("Mass of a 98 N body on Earth (g = 9.8 m/s²)?", ["10 kg", "9.8 kg", "98 kg", "1 kg"], 0)]
CHEM = [("Which bond forms by sharing electrons?", ["Ionic", "Covalent", "Metallic", "Hydrogen"], 1),
        ("NaCl is held together by a ... bond", ["covalent", "ionic", "metallic", "coordinate"], 1),
        ("Number of valence electrons in oxygen?", ["2", "4", "6", "8"], 2)]
MATH = [("Roots of x² − 5x + 6 = 0 are", ["2 and 3", "1 and 6", "−2 and −3", "5 and 1"], 0),
        ("The discriminant of ax² + bx + c is", ["b² − 4ac", "b² + 4ac", "4ac − b²", "2a"], 0)]
t1 = test("Forces and Motion: Quick Quiz", "Physics", PHY, 5)
test("Chemical Bonding MCQs", "Chemistry", CHEM, 4)
test("Quadratic Equations Practice Test", "Mathematics", MATH, 3)
# demo student does the physics quiz well
at = call("POST", f"/tests/{t1['id']}/attempts", tokens[0])
key = {"What is the SI unit of force?": 1, "F = m × a is Newton's ...": 1, "A body at rest stays at rest unless ...": 1, "Mass of a 98 N body on Earth (g = 9.8 m/s²)?": 0}
call("POST", f"/attempts/{at['attempt_id']}/submit", tokens[0], json={"answers": [{"question_id": q["id"], "selected_index": key.get(q["body"], 0)} for q in at["questions"]]})

for d, topic, sub in (("2026-12-15", "Newton's laws", "Physics"), ("2026-12-17", "Covalent bonds", "Chemistry"), ("2026-12-19", "Quadratic formula", "Mathematics")):
    ses = call("POST", f"/batches/{bid}/sessions", A, json={"session_date": d, "start_time": "17:00", "topic": topic})
    call("PUT", f"/sessions/{ses['id']}/attendance", A, json={"records": [{"student_id": s["id"], "status": "present" if (i + int(d[-1])) % 5 else "late"} for i, s in enumerate(studs)]})

call("POST", "/notices", A, json={"batch_id": bid, "category": "test", "title": "Mid-term tests start 5 January", "body": "Physics on Monday, Chemistry on Wednesday, Maths on Friday. Revise chapters 1 to 4.", "is_pinned": True})
call("POST", "/notices", A, json={"batch_id": bid, "category": "holiday", "title": "No class on 25 December", "body": "The academy is closed for the Quaid-e-Azam Day holiday.", "event_at": "2026-12-25 00:00:00"})
call("POST", "/news", A, json={"title": "Free Quran classes for our students", "body": "From January every student can join online Nazra and Tajweed classes at no extra cost. Ask your teacher to add you.", "is_published": True})
call("POST", "/news", A, json={"title": "Matric results: 9 students scored A-1", "body": "Congratulations to last year's Class 10 for excellent board results.", "is_published": True})
call("POST", "/live-classes", A, json={"batch_id": bid, "title": "Physics doubt clinic", "starts_at": "2026-12-28 18:00:00", "duration_min": 60})

for i, s in enumerate(studs):
    call("PUT", "/fees", A, json={"batch_id": bid, "student_id": s["id"], "period": "2026-11", "amount": 3500, "status": "paid"})
    call("PUT", "/fees", A, json={"batch_id": bid, "student_id": s["id"], "period": "2026-12", "amount": 3500, "status": "paid" if i % 2 else "due"})

print(json.dumps({"login": "10-01 / ayesha.demo", "password": "DemoPass2026", "batch": bid}))
