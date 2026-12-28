"""Cloud 3.2 subprocess tests. Pass one helper binary. All stores are temporary."""
import base64
import fcntl
import json
import os
from pathlib import Path
import shutil
import struct
import subprocess as sp
import sys
import tempfile

import test as book
from test import encode, sha, uid


def grant(profile):
    fp = base64.b64encode(os.urandom(32)).decode().rstrip("=")
    return dict(profileId=profile, role="owner", grantId=uid(), fingerprint="SHA256:" + fp)


def device(root, key):
    return ["--root", str(root), "--profile", key["profileId"], "--role", key["role"],
            "--grant", key["grantId"], "--fingerprint", key["fingerprint"]]


def call(gate, path, who, command, args=None, *, operation=None, body=b"", raw=b"", deny=False, **extra):
    flags = ["--admin"] if who is None else device(path, who)
    request = dict(protocol="1.0", requestId=uid(), libraryId=book.library,
                   command=command, args=args or {})
    if who is None:
        request["root"] = str(path)
        if command in ("grant", "activate", "revoke", "roster"):
            request["expectedRootId"] = f"{path.stat().st_dev}-{path.stat().st_ino}"
    if operation:
        request["operationId"] = operation
    request.update(extra)
    frame = encode(request)
    env = os.environ.copy()
    if who is not None:
        env["SSH_ORIGINAL_COMMAND"] = "false"
    result = sp.run([gate, *flags], capture_output=True, timeout=10, env=env,
                    input=struct.pack(">I", len(frame)) + frame + body)
    size, = struct.unpack(">I", result.stdout[:4])
    assert 0 < size <= 65536
    reply = json.loads(result.stdout[4:4+size])
    assert reply["ok"] == (result.returncode == 0) == (not deny), (command, reply)
    assert result.stdout[4+size:] == raw, command
    assert b"secret" not in result.stderr
    if deny:
        assert "code" in reply and "result" not in reply and b"secret" not in result.stdout
        return
    assert reply["requestId"] == request["requestId"] and reply["protocol"] == "1.0"
    return reply["result"]


def stage(gate, root, key, op, kind, data, **kw):
    return call(gate, root, key, "stage", dict(kind=kind, length=len(data), sha256=sha(data)),
                body=data, operation=op, **kw)


def access(gate, root):
    profile = uid()
    a, b = grant(profile), grant(profile)
    result = call(gate, root, None, "init", dict(profileId=profile))
    assert result["profileId"] == profile and result["libraryId"] == book.library
    assert result["access"] == "personal" and result["revision"] == 0 and result["schema"] == 4
    assert (root / "profiles" / profile / "books").is_dir()
    call(gate, root, None, "inspect", libraryId=uid(), deny=True)
    for bad in (dict(a, role="manager"), dict(a, profileId=uid()), dict(a, grantId="../id"),
                dict(a, fingerprint="bad")):
        call(gate, root, None, "grant", bad, deny=True)
    call(gate, root, None, "grant", a, expectedRootId="0-0", deny=True)
    pending = call(gate, root, None, "grant", a)
    assert call(gate, root, None, "grant", a) == pending
    call(gate, root, None, "grant", b, deny=True)
    assert not pending["active"] and pending["grantId"] == a["grantId"]
    call(gate, root, a, "stat", deny=True)
    approval = dict(profileId=profile, expectedRevision=0, exclusive=True,
                    grantId=a["grantId"], fingerprint=a["fingerprint"])
    call(gate, root, None, "activate", dict(approval, grantId=uid()), deny=True)
    for bad in (dict(approval, expectedRevision=2), dict(approval, exclusive=False),
                dict(approval, profileId=uid())):
        call(gate, root, None, "activate", bad, deny=True)
    assert call(gate, root, None, "inspect")["access"] == "personal"
    with (root / "lock").open() as held:
        fcntl.flock(held, fcntl.LOCK_EX)
        call(gate, root, None, "activate", approval, deny=True)
    call(gate, root, None, "activate", approval, expectedRootId="0-0", deny=True)
    broken = root / "operations" / uid()
    broken.mkdir()
    for name in ("intent.json", "receipt.json"):
        (broken / name).write_bytes(b"{}")
    call(gate, root, None, "activate", approval, deny=True)
    broken.rename(root.parent / "bad-journal")
    live = call(gate, root, None, "activate", approval)
    assert call(gate, root, None, "activate", approval) == live
    assert live["access"] == "gated" and live["rootId"] == result["rootId"]
    assert call(gate, root, None, "grant", b)["active"]
    for key in (a, b):
        caps = call(gate, root, key, "capabilities")
        assert all(caps[k] == value for k, value in key.items())
        assert caps["protocol"] == "1.0" and caps["schema"] == 4 and caps["active"]
        assert caps["rootId"] == result["rootId"] and caps["revision"] == 0
    for bad in (dict(a, role="friend"), dict(a, profileId=uid()), dict(a, grantId=uid()),
                dict(a, fingerprint=b["fingerprint"])):
        call(gate, root, bad, "stat", deny=True)
    for extra in (dict(libraryId=uid()), dict(root=str(root)), dict(profileId=profile)):
        call(gate, root, a, "stat", deny=True, **extra)
    call(gate, root, a, "grant", grant(profile), deny=True)
    call(gate, root, a, "inspect", deny=True)
    call(gate, root, a, "roster", deny=True)
    listing = call(gate, root, None, "roster")
    assert listing["entries"] == sorted([dict(a, revoked=False), dict(b, revoked=False)], key=lambda g:g["grantId"])
    assert listing["cursor"] is None
    call(gate, root, None, "grant", dict(a, grantId=uid()), deny=True)
    call(gate, root, None, "grant", dict(a, fingerprint=grant(profile)["fingerprint"]), deny=True)
    return a, b


def publication(gate, root, a, b):
    op = uid()
    args = dict(scope=book.scope)
    stage(gate, root, b, op, "content", book.data)
    # Knowing an in-flight ID must not let another owner device finish it.
    stage(gate, root, a, op, "record", book.record, deny=True)
    call(gate, root, a, "hash", dict(stageId=op, kind="content"), deny=True)
    stage(gate, root, b, op, "record", book.record)
    for command in ("commit", "status"):
        call(gate, root, a, command, args, operation=op, deny=True)
    assert call(gate, root, b, "status", args, operation=op)["state"] == "verified"
    assert call(gate, root, b, "stat")["revision"] == 0
    receipt = call(gate, root, b, "commit", args, operation=op)
    assert receipt["state"] == "complete" and receipt["recordDigest"] == sha(book.record)
    assert receipt == call(gate, root, b, "commit", args, operation=op)
    assert receipt == call(gate, root, b, "status", args, operation=op)
    assert call(gate, root, a, "stat")["revision"] == 2
    assert call(gate, root, a, "hash", book.ref)["sha256"] == book.h
    call(gate, root, a, "read", book.ref, raw=book.data)
    scan = call(gate, root, a, "scan", dict(records=True))
    assert scan["revision"] == 2 and scan["final"]
    assert [row["record"] for row in scan["entries"]] == [json.loads(book.record)]
    assert call(gate, root, b, "list")["entries"][0]["sha256"] == book.h

    # Valid v3 staging kinds and cache access must never enter the gated store.
    for kind in ("segment", "catalog", "manifest"):
        stage(gate, root, a, uid(), kind, b"legacy", deny=True)
    cache = root / "catalog"
    cache.mkdir(exist_ok=True)
    (cache / "current").write_bytes(b"secret")
    call(gate, root, a, "read", dict(kind="catalog", slot="current", expectedRevision=2), deny=True)
    call(gate, root, a, "event list", dict(sha256=book.h, generationId=book.generation), deny=True)
    assert call(gate, root, a, "stat")["revision"] == 2


def revoke(gate, root, a, b):
    op = uid()
    data = b"pending " + book.data
    record = encode(dict(json.loads(book.record), sha256=sha(data), length=len(data)))
    scope = dict(book.scope, expectedRevision=2, sha256=sha(data), length=len(data), recordDigest=sha(record))
    stage(gate, root, a, op, "content", data)
    stage(gate, root, a, op, "record", record)
    assert call(gate, root, a, "status", dict(scope=scope), operation=op)["state"] == "verified"
    target = dict(grantId=a["grantId"], fingerprint=a["fingerprint"])
    call(gate, root, None, "revoke", dict(target, fingerprint=b["fingerprint"]), deny=True)
    call(gate, root, a, "stat")
    with (root / "lock").open() as held:
        fcntl.flock(held, fcntl.LOCK_EX)
        call(gate, root, None, "revoke", target, deny=True)
    call(gate, root, a, "stat")
    call(gate, root, None, "revoke", target, expectedRootId="0-0", deny=True)
    assert not call(gate, root, None, "revoke", target)["active"]
    assert not call(gate, root, None, "revoke", target)["active"]
    listing = call(gate, root, None, "roster")
    assert [x["grantId"] for x in listing["entries"] if x["revoked"]] == [a["grantId"]]
    call(gate, root, None, "grant", a, deny=True)
    for cmd in ("stat", "scan", "capabilities"):
        call(gate, root, a, cmd, deny=True)
    call(gate, root, a, "read", book.ref, deny=True)
    stage(gate, root, a, uid(), "content", book.data, deny=True)
    for device_key in (a, b):
        call(gate, root, device_key, "commit", dict(scope=scope), operation=op, deny=True)
    assert (root / "staging" / op / "content").read_bytes() == data
    assert call(gate, root, b, "stat")["revision"] == 2
    call(gate, root, b, "read", book.ref, raw=book.data)

    # Multiple admin pages must describe a single roster, even across revocation.
    extra = [grant(a["profileId"]) for _ in range(63)]
    for key in extra:
        call(gate, root, None, "grant", key)
    page = call(gate, root, None, "roster")
    next_page = dict(cursor=page["cursor"], rosterDigest=page["rosterDigest"])
    assert len(page["entries"]) == 64 and next_page["cursor"] == page["entries"][-1]["grantId"]
    tail = call(gate, root, None, "roster", next_page)
    assert len(tail["entries"]) == 1 and tail["cursor"] is None
    call(gate, root, None, "revoke", {k: extra[0][k] for k in target})
    call(gate, root, None, "roster", next_page, deny=True)

    # A cloned store or copied executable must not revive its old grants.
    clone = root.with_name("clone")
    shutil.copytree(root, clone)
    call(gate, clone, b, "stat", deny=True)
    replacement = gate.with_name("replacement")
    shutil.copy2(gate, replacement)
    replacement.replace(gate)
    call(gate, root, b, "stat", deny=True)


def personal_handoff(gate, root):
    # Reproduce the on-disk SFTP 3.1 layout with one live bundle.
    profile = uid()
    key = grant(profile)
    root.mkdir()
    for folder in ("staging", "objects", "lifecycle", "sidecars", "operations"):
        (root / folder).mkdir()
    bundle = root / "objects" / (book.h + "." + book.generation)
    bundle.mkdir()
    (bundle / "record.json").write_bytes(book.record)
    (bundle / "content").write_bytes(book.data)
    (root / "lock").touch()
    (root / "revision").write_bytes(b"\1\1")
    (root / "profiles" / profile / "books").mkdir(parents=True)
    header = dict(schema=4, libraryId=book.library, layout="bundle1", createdAtMillis=1,
                  encoding=1, ownerProfileId=profile, access="personal")
    (root / "library.json").write_bytes(encode(header))
    assert call(gate, root, None, "inspect")["revision"] == 2
    call(gate, root, None, "grant", key)
    approval = dict(profileId=profile, expectedRevision=2, exclusive=True,
                    grantId=key["grantId"], fingerprint=key["fingerprint"])
    call(gate, root, None, "activate", dict(approval, expectedRevision=0), deny=True)
    call(gate, root, None, "activate", approval)
    call(gate, root, key, "read", book.ref, raw=book.data)
    assert (bundle / "record.json").read_bytes() == book.record


if __name__ == "__main__":
    assert len(sys.argv) == 2 and __debug__
    with tempfile.TemporaryDirectory() as tmp:
        base = Path(tmp)
        gate = base / ".local/lib/doxa-remote/gate"
        gate.parent.mkdir(parents=True)
        shutil.copy2(sys.argv[1], gate)
        root = base / "books"
        root.mkdir()
        a, b = access(gate, root)
        publication(gate, root, a, b)
        personal_handoff(gate, base / "personal")
        revoke(gate, root, a, b)
    print("Cloud 3.2 gate binding, publication, personal handoff and revocation OK")
