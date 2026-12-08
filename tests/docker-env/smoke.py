#!/usr/bin/env python3
"""Smoke test against the running test env (docker compose up -d; account 1 synced). Verifies results directly on the IMAP server."""
import base64, imaplib, json, subprocess, sys, time, urllib.request

B = "http://localhost:8080/index.php/apps/mail"
AUTH = "Basic " + base64.b64encode(b"admin:admin").decode()
res = []

def api(method, path, body=None):
    req = urllib.request.Request(B + path, method=method, data=json.dumps(body).encode() if body is not None else None,
                                 headers={"Authorization": AUTH, "OCS-APIRequest": "true", "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=300) as r:
            t = r.read()
            return r.status, json.loads(t) if t else None
    except urllib.error.HTTPError as e:
        return e.code, e.read()[:300]

def imap():
    m = imaplib.IMAP4("localhost", 1143); m.login("test", "test"); return m

def count(box, crit="ALL"):
    m = imap(); m.select(box); _, d = m.search(None, crit); m.logout()
    return len(d[0].split()) if d[0] else 0

def check(name, ok, info=""):
    res.append(ok); print(("PASS " if ok else "FAIL ") + name, info)

mbs = {x["name"]: x["databaseId"] for x in api("GET", "/api/mailboxes?accountId=1")[1]["mailboxes"]}
inbox, trash, junk, drafts = mbs["INBOX"], mbs["Trash"], mbs["Junk"], mbs["Drafts"]
for n in ("Trash", "Junk", "Archive"):
    api("POST", f"/api/mailboxes/{mbs[n]}/sync", {"init": True})

# 1 incremental sync: the client knows the first list page; 5 new messages must come back as newMessages
s, r = api("GET", f"/api/messages?mailboxId={inbox}&limit=20")
known = [x["databaseId"] for x in r]
m = imap()
for i in range(5):
    msg = f"From: a@example.org\r\nTo: test@example.org\r\nSubject: incr {i}\r\nMessage-ID: <incr-{i}-{time.time()}@x>\r\nDate: {time.strftime('%a, %d %b %Y %H:%M:%S +0000', time.gmtime())}\r\n\r\nbody\r\n"
    m.append("INBOX", "", None, msg.encode())
m.logout()
s, r = api("POST", f"/api/mailboxes/{inbox}/sync", {"init": False, "ids": known})
check("incremental sync finds 5 new", s == 200 and len(r["newMessages"]) == 5, (s, len(r["newMessages"]) if s == 200 else r))
new = r["newMessages"]

# 2 mark read / unread, verified on IMAP
mid = new[0]["databaseId"]; uid = new[0]["uid"]
api("PUT", f"/api/messages/{mid}/flags", {"flags": {"seen": True}})
m = imap(); m.select("INBOX"); _, d = m.uid("fetch", str(uid), "(FLAGS)"); m.logout()
check("mark as read reaches IMAP", b"\\Seen" in d[0], d[0])
api("PUT", f"/api/messages/{mid}/flags", {"flags": {"seen": False}})
m = imap(); m.select("INBOX"); _, d = m.uid("fetch", str(uid), "(FLAGS)"); m.logout()
check("mark as unread reaches IMAP", b"\\Seen" not in d[0], d[0])

# 3 spam: $junk moves the message to Junk (MoveJunkListener); not-spam sets $NotJunk
mid2 = new[1]["databaseId"]; j0 = count("Junk")
api("PUT", f"/api/messages/{mid2}/flags", {"flags": {"$junk": True, "$notjunk": False}})
check("mark as spam moves to Junk", count("Junk") == j0 + 1, (j0, count("Junk")))
m = imap(); m.select("Junk"); _, d = m.uid("search", None, "KEYWORD", "$Junk"); m.logout()
check("spam keyword on IMAP", len(d[0].split()) >= 1, d)
api("POST", f"/api/mailboxes/{junk}/sync", {"init": False})
juid = int(d[0].split()[-1])
s, r = api("GET", f"/api/messages?mailboxId={junk}&limit=100")
jm = next(x for x in r if x["uid"] == juid)
api("PUT", f"/api/messages/{jm['databaseId']}/flags", {"flags": {"$junk": False, "$notjunk": True}})
j1 = count("Junk"); m = imap(); m.select("INBOX"); _, d = m.uid("search", None, "KEYWORD", "$NotJunk"); m.logout()
check("not-spam moves message out of Junk", j1 == j0, (j0, j1))
print("INFO  $NotJunk keyword on message after move back:", bool(d[0].split()))

# 4 move to trash, then empty trash
t0 = count("Trash")
s, _ = api("POST", f"/api/messages/{new[2]['databaseId']}/move", {"destFolderId": trash})
check("move to trash", s == 200 and count("Trash") == t0 + 1, (s, t0, count("Trash")))
api("POST", f"/api/mailboxes/{trash}/sync", {"init": True})  # clear works on the cached message list
s, _ = api("POST", f"/api/mailboxes/{trash}/clear")
check("empty trash", s in (200, 204) and count("Trash") == 0, (s, count("Trash")))

# 5 drafts: local create/update/delete, then create + push to the IMAP Drafts folder via /drafts/move
body = dict(accountId=1, subject="Draft smoke", bodyPlain="hello", bodyHtml=None, editorBody="hello", isHtml=False, to=[{"label": "x", "email": "x@example.org"}])
s, r = api("POST", "/api/drafts", body)
did = r["data"]["id"] if s in (200, 201) else None
check("draft create", did is not None, s)
s, r = api("PUT", f"/api/drafts/{did}", dict(body, subject="Draft smoke v2"))
check("draft update", s in (200, 201, 202), s)
s, _ = api("DELETE", f"/api/drafts/{did}")
check("draft delete", s in (200, 202, 204), s)
d0 = count("Drafts")
s, r = api("POST", "/api/drafts", body)
s, _ = api("POST", f"/api/drafts/move/{r['data']['id']}")
check("draft stored in IMAP Drafts", s in (200, 202) and count("Drafts") == d0 + 1, (s, d0, count("Drafts")))

print(f"\n{sum(res)}/{len(res)} passed")
sys.exit(0 if all(res) else 1)
