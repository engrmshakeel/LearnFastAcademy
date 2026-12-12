"""Captures real API responses into android/app/src/test/resources/api for ApiContractTest. Run right after smoke_test.py.
Usage: LFA_API=http://127.0.0.1:8088/api python3 backend/tests/capture_fixtures.py android/app/src/test/resources/api
"""
import requests, json, sys, os
B=os.environ.get("LFA_API","http://127.0.0.1:8088/api"); D=sys.argv[1]
def tok(i,p): r=requests.post(B+"/auth/login",json={"identifier":i,"password":p}).json(); return (r.get("tokens") or r)["access_token"], r
T, login = tok("t@example.test","secret123")
h=lambda t: {"Authorization":"Bearer "+t}
pw=requests.post(B+"/students/2/reset-password",headers=h(T)).json()["temporary_password"]
S, _ = tok("9-01", pw)
json.dump(login, open(f"{D}/login.json","w"), indent=1)
eps = {"teacher": {"me":"/me","batches":"/batches","subjects":"/batches/1/subjects","chapters":"/subjects/1/chapters","sessions":"/batches/1/sessions",
       "roster":"/sessions/1/attendance","students":"/students","materials":"/materials?batch_id=1","videos":"/videos?batch_id=1","video":"/videos/1","improvement":"/students/3/improvement",
       "assignments":"/assignments?batch_id=1","submissions":"/assignments/1/submissions","submission":"/submissions/1","tests":"/tests?batch_id=1",
       "test":"/tests/1","questions":"/tests/1/questions","results":"/tests/1/results","insights":"/batches/1/insights","notices":"/notices",
       "fees_batch":"/fees?batch_id=1&period=2026-12","doubts":"/chapters/1/doubts","doubt":"/doubts/1","content":"/chapters/1/content",
       "file":"/files/1","file_url":"/files/1/url","upload":None,"version":"/app/version","lb":"/leaderboard?scope=batch&batch_id=1"},
       "student": {"s_tests":"/tests?batch_id=1","s_assignments":"/assignments?batch_id=1","s_assignment":"/assignments/1","attempt":"/attempts/1",
       "scoreboard":"/students/2/scoreboard","history":"/students/2/history","my_attendance":"/me/attendance",
       "my_fees":"/fees","s_lb":"/leaderboard?scope=test&batch_id=1&test_id=1","s_material":"/materials/1"}}
for who, m in eps.items():
    t = T if who=="teacher" else S
    for k,p in m.items():
        if not p: continue
        r=requests.get(B+p,headers=h(t)); 
        if r.status_code!=200: print("!!",k,r.status_code,r.text[:200]); continue
        json.dump(r.json(), open(f"{D}/{k}.json","w"), indent=1)
# a fresh attempt session for an exam (new test)
t2=requests.post(B+"/tests",headers=h(T),json={"batch_id":1,"title":"T2","duration_min":5}).json()
requests.post(B+f"/tests/{t2['id']}/questions",headers=h(T),json={"qtype":"mcq","body":"2+2","options":["3","4"],"correct_index":1})
requests.patch(B+f"/tests/{t2['id']}",headers=h(T),json={"is_published":True})
json.dump(requests.post(B+f"/tests/{t2['id']}/attempts",headers=h(S)).json(), open(f"{D}/attempt_session.json","w"), indent=1)
json.dump(requests.post(B+"/uploads",headers=h(T),json={"purpose":"video","file_name":"a.mp4","mime":"video/mp4","total_bytes":100}).json(), open(f"{D}/upload.json","w"), indent=1)
json.dump(requests.post(B+"/tests/1/import",headers=h(T),json={"format":"csv","content":"type,question,option_a,option_b,correct\nmcq,Q,a,b,B\nmcq,bad,a,,A\n","dry_run":True}).json(), open(f"{D}/import.json","w"), indent=1)
print("done")
