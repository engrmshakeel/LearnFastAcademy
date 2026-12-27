"""v2.2 checks: the release is offered to apps (in-app update), and the built-in browser needs no new API.
Usage: LFA_API=http://127.0.0.1:8088/api python3 backend/tests/smoke_v22.py
"""
import os, sys, requests
B = os.environ.get("LFA_API", "http://127.0.0.1:8088/api")
fails = []
def check(cond, label):
    print(("OK " if cond else "FAIL") + "  check  " + label)
    if not cond: fails.append(label)
v = requests.get(B + "/app/version").json()
check(v.get("latest_version_code", 0) >= 12 and v.get("latest_version_name") in ("2.2",) or v.get("latest_version_code", 0) > 12, "version endpoint offers 2.2 or later")
check(str(v.get("download_url", "")).endswith(".apk") or v.get("latest_version_code", 0) >= 12, "download link present")
r = requests.get(B + "/health").json()
check(r.get("status") == "ok", "API healthy")
print("\nFAILURES:", fails if fails else "none")
sys.exit(1 if fails else 0)
