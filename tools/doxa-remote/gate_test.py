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

import remote_fixture as book
from remote_fixture import encode, sha, uid


def grant(profile):
    fp = base64.b64encode(os.urandom(32)).decode().rstrip("=")
    return dict(profileId=profile, grantId=uid(), fingerprint="SHA256:" + fp)


def device(root, key):
    return ["--root", str(root), "--profile", key["profileId"], *([ "--role", key["role"]] if "role" in key else []),
            "--grant", key["grantId"], "--fingerprint", key["fingerprint"]]


def call(gate, path, who, command, args=None, *, operation=None, body=b"", raw=b"", deny=False, **extra):
    flags = ["--admin"] if who is None else device(path, who)
    request = dict(protocol="1.0", requestId=uid(), libraryId=book.library,
                   command=command, args=args or {})
    if who is None:
        request["root"] = str(path)
        if command in ("grant", "activate", "revoke", "roster", "users", "change permission", "revoke user"):
            request["expectedRootId"] = f"{path.stat().st_dev}-{path.stat().st_ino}"
    if operation:
        request["operationId"] = operation
    if who is not None and command in ("stage", "commit", "delete", "replace", "invite", "invitation", "confirm", "cancel", "revoke device"):
        request["expectedAccessRevision"] = who.get("accessRevision", 1)
    request.update(extra)
    env = os.environ.copy()
    if who is not None:
        env["SSH_ORIGINAL_COMMAND"] = "false"
    result = sp.run([gate, *flags], capture_output=True, timeout=10, env=env,
                    input=book.frame(encode(request), body))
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
    assert len(listing["entries"]) == 2
    for row, expected in zip(listing["entries"], sorted([a,b], key=lambda g:g["grantId"])):
        assert dict(expected, role="manager", revoked=False, isOwner=True, accessRevision=1).items() <= row.items()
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

    def write(data, old=None, who=a, deny=False, logical=None, **overrides):
        raw = encode(data)
        args = dict(address(data["kind"]), expectedRevision=old["revision"] if old else 0,
                    expectedDigest=old["payloadDigest"] if old else None, length=len(raw), sha256=sha(raw))
        args.update(overrides)
        result = call(gate, root, who, "replace", args, body=raw, deny=deny)
        if not deny:
            published = encode(logical) if logical else raw
            assert result == dict(length=len(published), sha256=sha(published))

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
        # The two devices share the same live role.
        if data["kind"] == "metadata":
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

    def delta(old, additions, deny=False, **overrides):
        revision = old["revision"] + 1
        patch = envelope("notes", additions, revision)
        rows = sorted(old["payload"] + additions, key=lambda e: e["eventId"])
        logical = envelope("notes", rows, revision)
        raw = encode(logical)
        args = dict(delta=True, resultLength=len(raw), resultSha256=sha(raw))
        args.update(overrides)
        write(patch, old, b, deny, logical, **args)
        return logical

    # Seal precisely at the array limit. A preexisting immutable file must
    # match byte for byte even if the last attempt never switched the head.
    parent = event("note", 14, text="", supersedes=[])
    parent["payload"]["versionId"] = parent["eventId"]
    first = updated["payload"] + [parent]
    parent["payload"]["text"] = "x" * (16384 - len(encode(first)))
    raw = encode(first)
    assert len(raw) == 16384
    head = folder / "notes.json"
    chunk = folder / f"notes-{sha(raw)}.json"
    delta(updated, [parent], "HASH_MISMATCH", resultSha256="f" * 64)
    delta(updated, [parent], "HASH_MISMATCH", resultLength=1)
    delta(updated, [parent], "LIMIT", resultLength=8 * 1024 * 1024 + 1)
    delta(updated, [parent], "BAD_JSON", expectedRevision=0, expectedDigest=None)
    delta(updated, [mark], "CONFLICT")
    delta(updated, [parent], "BAD_JSON", sealed=[])
    write(moved, moved, deny="BAD_JSON", delta=True, resultLength=1, resultSha256=sha(raw))
    assert not chunk.exists() and head.read_bytes() == encode(updated)
    chunk.write_bytes(b"x" * len(raw))
    delta(updated, [parent], "HASH_MISMATCH")
    assert head.read_bytes() == encode(updated)
    chunk.write_bytes(raw)
    original = snapshot(chunk)
    sealed = delta(updated, [parent])
    assert json.loads(head.read_bytes()) == dict(sealed, sealed=[sha(raw)], payload=[])
    assert snapshot(chunk) == original
    delta(updated, [parent], "STALE")
    read("notes", sealed, a)

    # Later delivery can sort before a sealed event. Cross-file version
    # references are checked against the complete history including the tail.
    child_id = "018d0000-0000-7000-8000-000000000001"
    child = dict(parent, sequence=15, eventId=child_id, updatedAtMillis=111,
                 payload=dict(versionId=child_id, text="late", supersedes=[parent["eventId"]]))
    bad = dict(child, payload=dict(child["payload"], supersedes=[mark["eventId"]]))
    delta(sealed, [bad], "CONFLICT")
    delta(sealed, [dict(child, createdAtMillis=99)], "CONFLICT")
    latest = delta(sealed, [child])
    read("notes", latest, a)
    assert json.loads(head.read_bytes()) == dict(latest, sealed=[sha(raw)], payload=[child])
    assert snapshot(chunk) == original
    write(envelope("notes", [child, parent], 5), latest, deny="CONFLICT")

    # A damaged reference is never an absent history. Even a fresh full
    # proposal cannot overwrite it, and no supplied pathname is accepted.
    large = event("note", 16, text="y" * 70000, supersedes=[])
    large["payload"]["versionId"] = large["eventId"]
    final = envelope("notes", latest["payload"] + [large], 5)
    good = snapshot(head)
    chunk.write_bytes(raw[:-1] + b"!")
    call(gate, root, a, "read", address("notes"), deny="HASH_MISMATCH")
    delta(latest, [large], "HASH_MISMATCH")
    write(final, latest, deny="HASH_MISMATCH")
    assert snapshot(head) == good
    chunk.write_bytes(raw)
    for refs in ([], [sha(raw)] * 2, ["../notes.json"], ["f" * 64], [sha(raw)] * 513):
        damaged = dict(json.loads(good[1]), sealed=refs)
        head.write_bytes(encode(damaged))
        call(gate, root, b, "read", address("notes"), deny=True)
    head.write_bytes(good[1])
    write(final, latest)
    second = encode([child, large])
    assert (folder / f"notes-{sha(second)}.json").read_bytes() == second
    assert json.loads(head.read_bytes()) == dict(final, sealed=[sha(raw), sha(second)], payload=[])
    assert snapshot(chunk) == original
    read("notes", final)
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


def interrupted_replace(gate, root, a, directory, args, body, during, code):
    # Withhold the final byte until a second operation has completed.
    header = encode(dict(protocol="1.0", requestId=uid(), libraryId=book.library, expectedAccessRevision=1, command="replace", args=args))
    with sp.Popen([gate, *device(root, a)], stdin=sp.PIPE, stdout=sp.PIPE, stderr=sp.PIPE,
                  env={**os.environ, "SSH_ORIGINAL_COMMAND": "false"}) as proc:
        try:
            proc.stdin.write(book.frame(header, body[:-1]))
            proc.stdin.flush()
            deadline = time.monotonic() + 5
            while not any(directory.glob(".pending-*")):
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
            during()
            out, err = proc.communicate(body[-1:], timeout=10)
        finally:
            if proc.poll() is None:
                proc.kill()
    assert proc.returncode == 1 and len(out) == 4 + int.from_bytes(out[:4], "big")
    reply = json.loads(out[4:])
    assert not reply["ok"] and reply["code"] == code and "result" not in reply, reply
    assert b"secret" not in out + err and not any(directory.glob(".pending-*"))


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

    def revoke_grant():
        assert not call(gate, root, None, "revoke", target)["active"]

    interrupted_replace(gate, root, a, path.parent, args, body, revoke_grant, "DENIED")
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


def personal_handoff(gate, root, retire=False):
    # Reproduce the personal SFTP layout, including its committed journal.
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
    def reject(code="INDETERMINATE"):
        before = (root / "library.json").read_bytes()
        call(gate, root, None, "activate", approval, deny=code)
        assert (root / "library.json").read_bytes() == before

    def journal(op, scope, receipt):
        path = root / "operations" / op
        path.mkdir()
        (path / "intent.json").write_bytes(encode(dict(libraryId=book.library, operationId=op, scope=scope)))
        (path / "receipt.json").write_bytes(encode(dict(receipt, operationId=op)))
        return path

    proof = dict(libraryId=book.library, sha256=book.h, generationId=book.generation,
                 length=len(book.data), recordDigest=sha(book.record), predecessorTombstoneDigest=None,
                 scopeDigest=sha(encode(book.scope)), state="complete")
    call(gate, root, None, "activate", dict(approval, expectedRevision=0), deny=True)
    reject()  # A clean, nonzero revision with no journal is not an empty library.
    publication = journal(book.op, book.scope, proof)
    if retire:
        # An aborted intent before dirtying does not cover (or consume) revision 2.
        (root / "revision").write_bytes(bytes([1]) * 4)
        approval["expectedRevision"] = 4
        scope = dict(action="delete", expectedRevision=2, sha256=book.h,
                     generationId=book.generation, manifestDigest=sha(b"unused"))
        journal(uid(), scope, dict(state="aborted", scopeDigest=scope["manifestDigest"], beforeDirty=True))
        reject()
        op = uid()
        tomb = dict(libraryId=book.library, operationId=op, sha256=book.h, generationId=book.generation,
                    recordDigest=sha(book.record), acceptedAtMillis=7, deviceId=uid(), eventId=uid(),
                    predecessorTombstoneDigest=None)
        scope["manifestDigest"] = sha(encode(dict(scope, operationId=op, tombstone=tomb)))
        journal(op, scope, dict(state="complete", scopeDigest=scope["manifestDigest"]))
        reject()  # SFTP retirement still requires its exact lifecycle fence.
        life = root / "lifecycle" / book.h
        life.mkdir()
        (life / (sha(encode(tomb)) + ".json")).write_bytes(encode(tomb))
        bundle.rename(root.parent / "retired-bundle")
        assert call(gate, root, None, "activate", approval)["access"] == "gated"
        call(gate, root, key, "read", book.ref, deny=True)
        roster = call(gate, root, None, "roster")
        plan = dict(profileId=profile, expectedRevision=4, exclusive=True, confirmed=True,
                    handoffId=uid(), rosterDigest=roster["rosterDigest"])
        assert call(gate, root, None, "withdraw", plan, expectedRootId=roster["rootId"])["access"] == "fallback"
        assert call(gate, root, None, "reactivate", plan, expectedRootId=roster["rootId"])["access"] == "gated"
        return

    receipt = publication / "receipt.json"
    saved = receipt.read_bytes()
    receipt.write_bytes(encode(dict(proof, operationId=book.op, scopeDigest="0" * 64)))
    reject()
    receipt.write_bytes(saved)
    duplicate = journal(uid(), book.scope, proof)
    reject()  # Both receipts are well formed but claim the same revision.
    duplicate.rename(root.parent / "duplicate")
    (root / "revision").write_bytes(bytes([1]) * 4)
    approval["expectedRevision"] = 4
    reject()  # The first publication cannot account for a second revision.
    (root / "revision").write_bytes(bytes([1]) * 2)
    approval["expectedRevision"] = 2
    lease = os.open(root, os.O_RDONLY | os.O_DIRECTORY)
    try:
        fcntl.flock(lease, fcntl.LOCK_SH)
        reject("BUSY")
    finally:
        os.close(lease)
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
        personal_handoff(gate, base / "retired", retire=True)
        revoke(gate, root, a, b)
    print("Cloud 3.2/3.3 gate binding, publication, profile CAS, personal handoff and revocation OK")
