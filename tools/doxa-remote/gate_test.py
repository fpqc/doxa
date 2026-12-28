"""Cloud 3.2 and 3.3 subprocess tests. Pass one helper binary. All stores are temporary."""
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
import time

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
        if isinstance(deny, str):
            assert reply["code"] == deny, (command, reply, deny)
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


def profile_files(gate, root, a, b):
    sequence = iter(range(1, 1000))

    def v7():
        # Generate monotone fixture IDs so every valid payload has canonical row order.
        return f"018e0000-{next(sequence):04x}-7000-8000-000000000001"

    profile = a["profileId"]
    owner = root / "profiles" / profile
    folder = owner / "books" / book.h / book.generation
    binding = dict(bookHash=book.h, generationId=book.generation)
    device_id, other = sorted([uid(), uid()])
    scope = dict(binding, schema=3, libraryId=book.library, deviceId=device_id)

    def address(kind):
        return dict(kind=kind) if kind == "bookshelves" else dict(binding, kind=kind)

    def envelope(kind, rows, revision=1):
        data = dict(address(kind), schema=4, libraryId=book.library, revision=revision,
                    payload=rows, payloadDigest=sha(encode(rows)))
        if kind != "metadata":
            data["profileId"] = profile
        return data

    def read(kind, expected=None, who=b):
        raw = encode(expected) if expected is not None else b""
        result = call(gate, root, who, "read", address(kind), raw=raw)
        assert result == dict(length=len(raw), sha256=sha(raw))

    def write(data, old=None, who=a, deny=False, **overrides):
        raw = encode(data)
        args = dict(address(data["kind"]), expectedRevision=old["revision"] if old else 0,
                    expectedDigest=old["payloadDigest"] if old else None, length=len(raw), sha256=sha(raw))
        args.update(overrides)
        result = call(gate, root, who, "replace", args, body=raw, deny=deny)
        if not deny:
            assert result == dict(length=len(raw), sha256=sha(raw))

    def event(kind, sequence, **payload):
        return dict(scope, kind=kind, sequence=sequence, itemId=v7(), eventId=v7(),
                    createdAtMillis=100, updatedAtMillis=100, payload=payload)

    def snapshot(path):
        return path.stat().st_ino, path.read_bytes()

    pos = dict(scope, format="epub", locator=dict(page=1), updatedAtMillis=5, sequence=1)
    mark = event("bookmark", 2, action="create", fields=dict(locator=dict(page=7)))
    stroke = event("annotation", 3, action="create", fields=dict(kind="INK", locator=dict(page=9)))
    hide = event("visibility", 4, hidden=True)
    create = dict(eventId=v7(), deviceId=device_id, sequence=5, acceptedAtMillis=6, shelfId=v7(),
                  action="create", name="secret shelf", order=-1)
    add = dict(binding, eventId=v7(), deviceId=device_id, sequence=6, acceptedAtMillis=7,
               shelfId=create["shelfId"], action="add")
    title = event("metadata", 7, origin="user", fields=dict(title="Edited title"))
    progress = envelope("progress", [pos])
    notes = envelope("notes", [mark])
    ink = envelope("ink", [stroke])
    visibility = envelope("visibility", [hide])
    shelves = envelope("bookshelves", [create, add])
    metadata = envelope("metadata", [title])
    assert not call(gate, root, a, "list")["entries"][0]["hasMetadata"]
    for data in (progress, notes, ink, visibility, shelves, metadata):
        read(data["kind"])
        # The peer may hold a Friend key sharing this profile with a Manager.
        if data["kind"] == "metadata":
            if b["role"] == "friend":
                write(data, who=b, deny="DENIED")
            write(data)
        else:
            write(data, who=b)
        read(data["kind"], data)

    # The shared catalog may signal a metadata override. Private content stays out.
    shared = root / "sidecars" / f"{book.h}.{book.generation}.json"
    assert shared.read_bytes() == encode(metadata) and "profileId" not in metadata
    assert (owner / "bookshelves.json").read_bytes() == encode(shelves)
    listing = call(gate, root, b, "scan", dict(records=True))
    entry, = listing["entries"]
    assert entry["hasMetadata"] and not entry["sidecars"] and entry["record"] == json.loads(book.record)
    for private in (profile, "secret shelf", mark["eventId"], stroke["eventId"], hide["eventId"]):
        assert private.encode() not in encode(listing) and private.encode() not in shared.read_bytes()

    # Two devices read revision 1. A lost reply or stale digest must trigger a reread.
    ink_before = snapshot(folder / "ink.json")
    notes_before = snapshot(folder / "notes.json")
    peer = dict(pos, deviceId=other, locator=dict(page=20))
    joined = envelope("progress", [pos, peer], 2)
    write(joined, progress, b)
    write(joined, progress, b, deny="STALE")
    advanced = dict(pos, sequence=8, locator=dict(page=21))
    moved = envelope("progress", [advanced, peer], 3)
    write(moved, joined, deny="STALE", expectedDigest=progress["payloadDigest"])
    write(dict(moved, revision=4), joined, deny="STALE")
    for rows in ([advanced], [dict(pos, locator=dict(page=21)), peer], [pos, pos, peer]):
        write(envelope("progress", rows, 3), joined, deny="CONFLICT")
    read("progress", joined, a)
    write(moved, joined)
    write(envelope("progress", [pos, peer], 4), moved, deny="CONFLICT")
    read("progress", moved)
    assert snapshot(folder / "notes.json") == notes_before
    assert snapshot(folder / "ink.json") == ink_before

    # History is append-only. Even a valid CAS cannot replace old facts or drop a tombstone.
    deleted = dict(mark, eventId=v7(), sequence=9, updatedAtMillis=110,
                   payload=dict(action="delete", deletedAtMillis=110))
    updated = envelope("notes", sorted([mark, deleted], key=lambda e: e["eventId"]), 2)
    write(updated, notes)
    for rows in ([mark], [deleted], [dict(mark, sequence=11), deleted], [mark, deleted, stroke]):
        write(envelope("notes", rows, 3), updated, deny="CONFLICT")
    read("notes", updated)
    assert snapshot(folder / "ink.json") == ink_before
    write(envelope("metadata", [title, hide], 2), metadata, deny="CONFLICT")
    write(dict(metadata, revision=2, profileId=profile), metadata, deny="BAD_JSON")
    read("metadata", metadata)

    # Malformed proposals, mismatched identities and empty payloads never overwrite a good file.
    unhide = event("visibility", 10, hidden=False)
    visible = envelope("visibility", [hide, unhide], 2)
    for bad, code in ((dict(visible, schema=3), "UNSUPPORTED_SCHEMA"),
                      (dict(visible, profileId=uid()), "DENIED"),
                      (dict(visible, libraryId=uid()), "CONFLICT"),
                      (dict(visible, generationId=v7()), "CONFLICT"),
                      (dict(visible, payloadDigest=book.h), "HASH_MISMATCH"),
                      (envelope("visibility", [], 2), "BAD_JSON"),
                      (envelope("visibility", [hide, dict(unhide, generationId=v7())], 2), "CONFLICT")):
        write(bad, visibility, deny=code)
    write(visible, visibility, deny="HASH_MISMATCH", sha256=book.h)
    write(visible, visibility, deny="LIMIT", length=1024 * 1024 + 1)
    call(gate, root, a, "read", dict(address("progress"), profileId=uid()), deny="BAD_JSON")
    call(gate, root, dict(a, profileId=uid()), "read", address("notes"), deny="DENIED")
    call(gate, root, a, "read", dict(address("notes"), generationId=v7()), deny="CONFLICT")
    read("visibility", visibility)
    path = folder / "visibility.json"
    path.write_bytes(b'{"truncated":')
    call(gate, root, a, "read", address("visibility"), deny="BAD_JSON")
    write(visible, visibility, deny="BAD_JSON")
    assert path.read_bytes() == b'{"truncated":'
    read("progress", moved)
    path.write_bytes(encode(visibility))
    write(visible, visibility)
    read("visibility", visible)

    # Retire the fixture generation. Retain prior shelf facts but refuse any new references.
    stale = dict(add, eventId=v7(), sequence=11, generationId=v7())
    write(envelope("bookshelves", [create, add, stale], 2), shelves, deny="CONFLICT")
    tomb = encode(dict(libraryId=book.library, operationId=uid(), sha256=book.h, generationId=book.generation,
                       deviceId=device_id, eventId=v7(), acceptedAtMillis=111,
                       predecessorTombstoneDigest=None, recordDigest=sha(book.record)))
    life = root / "lifecycle" / book.h
    life.mkdir(exist_ok=True)
    fence = life / (sha(tomb) + ".json")
    fence.write_bytes(tomb)
    call(gate, root, a, "read", address("progress"), deny="TOMBSTONED")
    write(moved, joined, deny="TOMBSTONED")
    late = dict(add, eventId=v7(), sequence=12, action="remove")
    write(envelope("bookshelves", [create, add, late], 2), shelves, deny="TOMBSTONED")
    renamed = dict(create, action="rename", name="Travel", sequence=13, eventId=v7())
    del renamed["order"]
    revised = envelope("bookshelves", [create, add, renamed], 2)
    write(revised, shelves)
    read("bookshelves", revised)
    fence.unlink()  # Restore the disposable publication for the independent revocation tests.
    assert call(gate, root, a, "stat")["revision"] == 2
    assert not list(owner.rglob(".pending-*"))


def revoke_during_replace(gate, root, a, b, target):
    # Withhold one byte until the helper has authorized the write and released its lock.
    path = root / "profiles" / a["profileId"] / "bookshelves.json"
    original = path.read_bytes()
    before = json.loads(original)
    event_id = uid()
    last = before["payload"][-1]
    change = dict(last, eventId=event_id[:14] + "7" + event_id[15:],
                  sequence=last["sequence"] + 1, name="secret new shelf")
    rows = sorted(before["payload"] + [change], key=lambda e: e["eventId"])
    body = encode(dict(before, payload=rows, payloadDigest=sha(encode(rows)), revision=before["revision"] + 1))
    args = dict(kind="bookshelves", expectedRevision=before["revision"], expectedDigest=before["payloadDigest"],
                length=len(body), sha256=sha(body))
    frame = encode(dict(protocol="1.0", requestId=uid(), libraryId=book.library, command="replace", args=args))
    with sp.Popen([gate, *device(root, a)], stdin=sp.PIPE, stdout=sp.PIPE, stderr=sp.PIPE,
                  env={**os.environ, "SSH_ORIGINAL_COMMAND": "false"}) as proc:
        try:
            proc.stdin.write(struct.pack(">I", len(frame)) + frame + body[:-1])
            proc.stdin.flush()
            deadline = time.monotonic() + 5
            while not any(path.parent.glob(".pending-*")):
                assert proc.poll() is None and time.monotonic() < deadline, "replace failed to reach staging"
                time.sleep(0.01)
            # The pending file is created immediately before the first lock drops.
            with (root / "lock").open() as held:
                while True:
                    try:
                        fcntl.flock(held, fcntl.LOCK_EX | fcntl.LOCK_NB)
                        break
                    except BlockingIOError:
                        assert time.monotonic() < deadline, "replace held publication lock during transfer"
                        time.sleep(0.01)
            assert not call(gate, root, None, "revoke", target)["active"]
            out, err = proc.communicate(body[-1:], timeout=10)
        finally:
            if proc.poll() is None:
                proc.kill()
    assert proc.returncode and json.loads(out[4:])["code"] == "DENIED"
    assert b"secret" not in out + err and not any(path.parent.glob(".pending-*"))
    call(gate, root, a, "read", dict(kind="bookshelves"), deny="DENIED")
    call(gate, root, a, "replace", args, body=body, deny="DENIED")
    call(gate, root, b, "read", dict(kind="bookshelves"), raw=original)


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
    revoke_during_replace(gate, root, a, b, target)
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
        profile_files(gate, root, a, b)
        personal_handoff(gate, base / "personal")
        revoke(gate, root, a, b)
    print("Cloud 3.2/3.3 gate binding, publication, profile CAS, personal handoff and revocation OK")
