"""Claude inbox relay (runs on GitHub Actions).

Claude adds a file inbox/<anything>.json to this repo:
  {"tasks": [{"text": "...", "list": "Business" | "Personal", "today": false, "urgent": false}]}
This script sends each task to Firestore at inbox/<owner email>/items, where the
To Do Manager app and web page pick it up and move it into the right list.
"""
import glob, json, os, sys, time, urllib.request, urllib.error, uuid

PROJECT = "eric-todo-f8143"
API_KEY = "AIzaSyBLrPV1N7nV0R7e3IZdCrTk3ohRzULB2Wk"
INBOX_KEY = os.environ.get("INBOX_KEY", "")   # GitHub secret; must match the key in the Firestore rules

def post(db, email, task_id, fields):
    url = (f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/{db}/documents/"
           f"inbox/{urllib.request.quote(email, safe='')}/items?documentId={task_id}&key={API_KEY}")
    body = json.dumps({"fields": fields}).encode()
    req = urllib.request.Request(url, data=body, method="POST", headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=30) as r:
        return r.status

def main():
    files = sorted(f for f in glob.glob("inbox/*.json"))
    if not files:
        print("nothing to send"); return
    if not INBOX_KEY:
        sys.exit("INBOX_KEY secret is not set in GitHub (Settings > Secrets > Actions)")
    email = open("inbox/owner.txt").read().strip().lower()
    if not email or "@" not in email:
        sys.exit("inbox/owner.txt has no email yet")
    sent, failed = [], False
    for f in files:
        tasks = json.load(open(f)).get("tasks", [])
        ok = True
        for t in tasks:
            text = " ".join(str(t.get("text", "")).split())
            if not text:
                continue
            lst = "Personal" if str(t.get("list", "")).lower() == "personal" else "Business"
            fields = {
                "text": {"stringValue": text},
                "list": {"stringValue": lst},
                "today": {"booleanValue": bool(t.get("today")) or str(t.get("list", "")).lower() == "today"},
                "urgent": {"booleanValue": bool(t.get("urgent"))},
                "from": {"stringValue": "Claude"},
                "sent_at": {"integerValue": str(int(time.time() * 1000))},
                "key": {"stringValue": INBOX_KEY},
            }
            tid = str(uuid.uuid4())
            done = False
            for db in ("(default)", "default"):
                try:
                    post(db, email, tid, fields)
                    print(f"sent to {db}: [{lst}] {text}")
                    done = True
                    break
                except urllib.error.HTTPError as e:
                    msg = e.read().decode(errors="replace")[:300]
                    print(f"{db}: HTTP {e.code} {msg}")
            ok = ok and done
        if ok:
            sent.append(f)
        else:
            failed = True
    for f in sent:
        os.remove(f)
    print(f"delivered files: {sent}")
    if failed:
        sys.exit("Some tasks were not delivered (left in inbox/ to retry).")

main()
