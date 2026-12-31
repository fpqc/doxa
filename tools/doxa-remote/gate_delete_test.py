"""Cloud 3.5 shared deletion. Use real gate processes and disposable libraries only."""
import base64
import hashlib
import json
import os
from pathlib import Path
import subprocess as sp
import sys
import tempfile

from gate_test import call, device, grant, interrupted_replace, stage
from link_test import Fixture, public
import remote_fixture as book
from remote_fixture import encode, sha, uid, v7



def descriptor(raw):
    return dict(sha256=sha(raw), length=len(raw))


def snapshot(root):
    return {p.relative_to(root): (p.stat().st_ino, p.read_bytes() if p.is_file() else None)
            for p in root.rglob("*")}


def publish(f, key, generation, rev, predecessor=None, cover=None):
    op = uid()
    data = dict(json.loads(book.record), generationId=generation, predecessorTombstoneDigest=predecessor)
    if cover is not None:
        data["cover"] = dict(descriptor(cover), mimeType="image/jpeg")
        stage(f.gate, f.root, key, op, "cover", cover)
    record = encode(data)
    stage(f.gate, f.root, key, op, "content", book.data)
    stage(f.gate, f.root, key, op, "record", record)
    scope = dict(book.scope, generationId=generation, recordDigest=sha(record),
                 expectedRevision=rev, predecessorTombstoneDigest=predecessor)
    result = call(f.gate, f.root, key, "commit", dict(scope=scope), operation=op)
    assert result["state"] == "complete"
    return record


def replace(f, key, kind):
    address = dict(kind=kind, bookHash=book.h, generationId=book.generation)
    row = dict(schema=3, libraryId=book.library, bookHash=book.h, generationId=book.generation,
               deviceId=uid(), sequence=1, updatedAtMillis=5)
    if kind == "progress":
        row.update(format="epub", locator=dict(page=17))
    else:
        row.update(kind="metadata", createdAtMillis=5, eventId=v7(), itemId=v7(),
                   payload=dict(origin="user", fields=dict(title="Edited title")))
    envelope = dict(address, schema=4, libraryId=book.library, revision=1, payload=[row],
                    payloadDigest=sha(encode([row])))
    if kind == "progress":
        envelope["profileId"] = key["profileId"]
    raw = encode(envelope)
    args = dict(address, **descriptor(raw), expectedRevision=0, expectedDigest=None)
    assert call(f.gate, f.root, key, "replace", args, body=raw) == descriptor(raw)
    return raw


def setup(base, keys, role, extra=False):
    f = Fixture(base, sys.argv[1], keys)
    f.roles = dict(owner=f.owner)
    for label, blob in zip(("manager", "friend", "guest"), keys):
        fp = base64.b64encode(hashlib.sha256(base64.b64decode(blob)).digest()).decode().rstrip("=")
        key = dict(role=label, grantId=uid(), profileId=uid(), fingerprint="SHA256:" + fp)
        assigned = f.admin("assign", **key, displayName=label, label=label, publicKey=blob, confirmed=True, createProfile=True)
        assert assigned["active"] and key.items() <= assigned.items()
        key.pop("role")
        f.roles[label] = key
    f.writer = f.roles[role]
    f.other = f.roles["manager" if role == "owner" else "owner"]
    # The uploader and the device deleting the last book hold different grants.
    cover = b"synthetic cover" if extra else None
    rec = publish(f, f.other, book.generation, 0, cover=cover)
    parts = {"objects/content": descriptor(book.data), "objects/record.json": descriptor(rec)}
    if extra:
        for who in ("owner", "manager", "friend"):
            replace(f, f.roles[who], "progress")
        parts["objects/cover"] = descriptor(cover)
        parts["sidecars/metadata.json"] = descriptor(replace(f, f.other, "metadata"))
    stat = call(f.gate, f.root, f.writer, "stat")
    f.op = uid()
    tomb = dict(libraryId=book.library, operationId=f.op, sha256=book.h, generationId=book.generation,
                recordDigest=sha(rec), acceptedAtMillis=8, deviceId=uid(), eventId=v7(),
                predecessorTombstoneDigest=None)
    f.scope = dict(rootId=stat["rootId"], libraryId=book.library, operationId=f.op, action="delete",
                   expectedRevision=stat["revision"], sha256=book.h, generationId=book.generation,
                   recordDigest=sha(rec), files=parts, tombstone=tomb, retained=[], localEffects=[])
    f.args = dict(scope=f.scope, confirmation=sha(encode(f.scope)))
    f.bundle = f.root / "objects" / f"{book.h}.{book.generation}"
    f.shared = f.root / "sidecars" / f"{book.h}.{book.generation}.json"
    return f


def delete(f, key, args, **kw):
    return call(f.gate, f.root, key, "delete", args, operation=f.op, **kw)


def reading_history(f):
    """Concurrent edits, subsequent grant revocation and generation isolation."""
    a = f.owner
    b, c = grant(f.profile), grant(f.profile)
    for actor in (b, c):
        assert f.admin("grant", **actor)["active"]
    binding = dict(bookHash=book.h, generationId=book.generation)
    address = dict(binding, kind="notes")
    directory = f.root / "profiles" / f.profile / "books" / book.h / book.generation
    item = v7()
    devices = {actor["grantId"]: uid() for actor in (a, b, c)}

    def note(actor, text, parents=(), sequence=1):
        eid = v7()
        payload = dict(text=text, versionId=eid, supersedes=sorted(parents))
        return dict(binding, schema=3, libraryId=book.library, kind="note", eventId=eid,
                    itemId=item, deviceId=devices[actor["grantId"]], sequence=sequence, createdAtMillis=1,
                    updatedAtMillis=2 if parents else 1, payload=payload)

    def proposed(old, *events):
        rows = sorted(old.get("payload", []) + list(events), key=lambda e: e["eventId"])
        revision = old.get("revision", 0)
        data = dict(address, schema=4, libraryId=book.library, profileId=f.profile,
                    payload=rows, payloadDigest=sha(encode(rows)), revision=revision + 1)
        raw = encode(data)
        args = dict(address, **descriptor(raw), expectedRevision=revision,
                    expectedDigest=old.get("payloadDigest"))
        return data, args, raw

    def write(actor, args, raw):
        result = call(f.gate, f.root, actor, "replace", args, body=raw)
        assert result == descriptor(raw)

    def read(actor, raw):
        assert call(f.gate, f.root, actor, "read", address, raw=raw) == descriptor(raw)

    parent = note(a, "first")
    initial, args, raw = proposed({}, parent)
    write(a, args, raw)
    for actor in (b, c):
        read(actor, raw)
    left = note(b, "left", [parent["eventId"]])
    right = note(c, "right", [parent["eventId"]])
    # Check cross-version references in a complete proposal, including a cycle.
    cyclic = [dict(row, payload=dict(row["payload"], supersedes=[other["eventId"]]))
              for row, other in ((left, right), (right, left))]
    for invalid in (cyclic, [note(b, "missing", [v7()])], [left, left]):
        _, args, bad = proposed(initial, *invalid)
        call(f.gate, f.root, b, "replace", args, body=bad, deny=True)
        read(a, raw)
    _, args, delayed = proposed(initial, left)
    current, winner_args, winner = proposed(initial, right)
    # Both edits are based on revision 1. Publish C while B is still uploading.
    interrupted_replace(f.gate, f.root, b, directory, args, delayed,
                        lambda: write(c, winner_args, winner), "STALE")
    read(b, winner)
    joined, args, merged = proposed(current, left)
    write(b, args, merged)
    for actor in (a, b, c):
        read(actor, merged)

    assert not f.admin("revoke", grantId=c["grantId"], fingerprint=c["fingerprint"])["active"]
    resolved = note(b, "combined", [left["eventId"], right["eventId"]], sequence=2)
    _, args, final = proposed(joined, resolved)
    call(f.gate, f.root, c, "read", address, deny="DENIED")
    call(f.gate, f.root, c, "replace", args, body=final, deny="DENIED")
    read(a, merged)
    write(b, args, final)
    read(a, final)
    assert call(f.gate, f.root, f.other, "read", address) == descriptor(b"")

    # Shared removal cannot clear private notes or attach them to the new generation.
    saved = snapshot(directory)
    assert delete(f, f.writer, f.args)["state"] == "tombstoned"
    newer = v7()
    publish(f, f.writer, newer, f.scope["expectedRevision"] + 2, sha(encode(f.scope["tombstone"])))
    call(f.gate, f.root, a, "read", address, deny="TOMBSTONED")
    call(f.gate, f.root, b, "replace", args, body=final, deny="TOMBSTONED")
    for actor in (a, b):
        assert call(f.gate, f.root, actor, "read", dict(address, generationId=newer)) == descriptor(b"")
    assert snapshot(directory) == saved
    print("Three grants, concurrent notes, revocation and re-add isolation OK")


def parity(f):
    root = f.root
    original = snapshot(root)
    assert call(f.gate, root, f.writer, "status", dict(scope=f.scope), operation=f.op)["state"] == "absent"
    for role in ("guest", "friend"):
        delete(f, f.roles[role], f.args, deny=True)
    denied = [dict(scope=f.scope), dict(f.args, confirmation="0" * 64)]
    parts = f.scope["files"]
    unexpected = f.bundle / "unexpected"
    unexpected.mkdir()
    try:
        delete(f, f.writer, f.args, deny=True)
        assert unexpected.is_dir()
    finally:
        unexpected.rmdir()
    for wrong in (dict(f.scope, expectedRevision=0), dict(f.scope, retained=["generation"]), dict(f.scope, rootId="0-0"),
                  dict(f.scope, files={k: v for k, v in parts.items() if k != "sidecars/metadata.json"}),
                  dict(f.scope, files={**parts, "profiles/progress.json": descriptor(b"")}),
                  dict(f.scope, tombstone=dict(f.scope["tombstone"], generationId=v7()))):
        denied.append(dict(scope=wrong, confirmation=sha(encode(wrong))))
    for invalid in denied:
        delete(f, f.writer, invalid, deny=True)
    call(f.gate, root, f.writer, "commit", dict(scope=f.scope, finalizeOnly=True), operation=f.op, deny=True)
    call(f.gate, root, f.writer, "terminate", deny=True)
    assert snapshot(root) == original

    before = {p: snapshot(root / p) for p in ("profiles", "grants")}
    header = (root / "library.json").read_bytes()
    rev = f.scope["expectedRevision"] + 2
    result = delete(f, f.writer, f.args)
    assert result == dict(operationId=f.op, scopeDigest=f.args["confirmation"], state="tombstoned")
    assert delete(f, f.writer, f.args) == result
    delete(f, f.writer, dict(scope=f.scope), deny=True)
    assert call(f.gate, root, f.writer, "status", dict(scope=f.scope), operation=f.op) == result
    for command, args in (("status", dict(scope=f.scope)), ("delete", f.args)):
        call(f.gate, root, f.other, command, args, operation=f.op, deny=True)
    assert call(f.gate, root, f.other, "stat")["revision"] == rev
    assert not list(f.bundle.iterdir()) and not f.shared.exists()
    assert (root / "library.json").read_bytes() == header
    fence = sha(encode(f.scope["tombstone"]))
    assert call(f.gate, root, f.other, "list")["entries"] == [
        dict(kind="lifecycle", sha256=book.h, digest=fence, head=True)]
    call(f.gate, root, f.writer, "read", book.ref, deny=True)
    progress = dict(kind="progress", bookHash=book.h, generationId=book.generation)
    call(f.gate, root, f.writer, "read", progress, deny=True)

    # Re-adding identical bytes binds a fresh generation. Old receipts are inert.
    new = v7()
    publish(f, f.writer, new, rev, fence)
    assert delete(f, f.writer, f.args) == result
    call(f.gate, root, f.writer, "read", dict(book.ref, generationId=new), raw=book.data)
    empty = call(f.gate, root, f.writer, "read", dict(progress, generationId=new))
    assert empty == descriptor(b"")
    assert all(snapshot(root / p) == saved for p, saved in before.items())

def frame(f):
    body = encode(dict(protocol="1.0", requestId=uid(), libraryId=book.library,
                       command="delete", expectedAccessRevision=1, operationId=f.op, args=f.args))
    return book.frame(body)


def metadata_after_intent(base, keys, dirty):
    for editor in ("manager", "owner"):
        f = setup(base / ("metadata-" + editor), keys, "manager")
        f.invoke(device(f.root, f.writer), frame(f), stop=dirty)
        # The delete has a durable intent but the revision remains clean. Either
        # writer may now add the first shared title override to this generation.
        edited = replace(f, f.roles[editor], "metadata")
        saved = snapshot(f.bundle)
        delete(f, f.writer, f.args, deny="CONFLICT")
        abort = dict(scope=f.scope, finalizeOnly=True)
        # Changes outside metadata still make even the abort indeterminate.
        content = f.bundle / "content"
        original = content.read_bytes()
        content.write_bytes(bytes([original[0] ^ 1]) + original[1:])
        call(f.gate, f.root, f.writer, "commit", abort, operation=f.op, deny="INDETERMINATE")
        content.write_bytes(original)
        receipt = call(f.gate, f.root, f.writer, "commit", abort, operation=f.op)
        assert receipt == dict(operationId=f.op, state="aborted", beforeDirty=True,
                               scopeDigest=f.args["confirmation"])
        assert call(f.gate, f.root, f.writer, "status", dict(scope=f.scope), operation=f.op) == receipt
        assert call(f.gate, f.root, f.writer, "stat")["revision"] == f.scope["expectedRevision"]
        assert snapshot(f.bundle) == saved and f.shared.read_bytes() == edited
        call(f.gate, f.root, f.other, "read", book.ref, raw=book.data)

        # Only a new confirmation covering the edited metadata may retire it.
        op = uid()
        scope = dict(f.scope, operationId=op, tombstone=dict(f.scope["tombstone"], operationId=op, eventId=v7()),
                     files={**f.scope["files"], "sidecars/metadata.json": descriptor(edited)})
        action = dict(scope=scope, confirmation=sha(encode(scope)))
        assert call(f.gate, f.root, f.writer, "delete", action, operation=op)["state"] == "tombstoned"


def interruptions(base, keys):
    f = setup(base / "reference", keys, "manager")
    run = sp.run([f.gate, *device(f.root, f.writer)], input=frame(f), capture_output=True,
                 timeout=10, check=True, env=dict(os.environ, SSH_ORIGINAL_COMMAND="false", DOXA_TRACE="1"))
    stages = {name: int(i) for i, name in (line.split() for line in run.stderr.decode().splitlines())}
    # Before the journal rename, no authoritative intent or revision exists.
    # Even a complete staged copy must not authorize finalization or deletion.
    issuer, intent = [int(i) for i, name in (line.split() for line in run.stderr.decode().splitlines())
                      if name == "write" and int(i) < stages["delete-journal"]]
    for point, at in (("issuer", issuer), ("intent", intent), ("delete-journal", stages["delete-journal"])):
        f = setup(base / point, keys, "manager")
        before = snapshot(f.bundle)
        f.invoke(device(f.root, f.writer), frame(f), stop=at)
        assert not (f.root / "operations" / f.op).exists()
        assert call(f.gate, f.root, f.writer, "status", dict(scope=f.scope), operation=f.op)["state"] == "absent"
        call(f.gate, f.root, f.writer, "commit", dict(scope=f.scope, finalizeOnly=True), operation=f.op, deny=True)
        delete(f, f.writer, dict(scope=f.scope), deny=True)
        assert snapshot(f.bundle) == before and call(f.gate, f.root, f.writer, "stat")["revision"] == 2
        leftover = snapshot(f.root / "staging")
        assert leftover
        assert delete(f, f.writer, f.args)["state"] == "tombstoned"
        assert snapshot(f.root / "staging") == leftover
    for point, state in (("dirty", "aborted"), ("marked-dirty", "aborted"),
                         ("tombstoned", "removalPending"), ("receipt", "tombstoned"),
                         ("receipted", "tombstoned"), ("marked-clean", "tombstoned")):
        f = setup(base / point, keys, "manager")
        f.invoke(device(f.root, f.writer), frame(f), stop=stages[point])
        args = dict(scope=f.scope, finalizeOnly=True)
        saved = snapshot(f.bundle)
        call(f.gate, f.root, f.other, "commit", args, operation=f.op, deny=True)
        receipt = call(f.gate, f.root, f.writer, "commit", args, operation=f.op)
        assert receipt["state"] == state and receipt["scopeDigest"] == f.args["confirmation"], point
        assert call(f.gate, f.root, f.writer, "status", dict(scope=f.scope), operation=f.op) == receipt
        assert call(f.gate, f.root, f.writer, "stat")["revision"] == (2 if point == "dirty" else 4)
        assert snapshot(f.bundle) == saved  # Finalization never unlinks remaining files.
        if state == "aborted":
            call(f.gate, f.root, f.other, "read", book.ref, raw=book.data)
        else:
            call(f.gate, f.root, f.other, "read", book.ref, deny=True)
    # An interrupted unlink keeps the deletion fence and never resumes file removal on retry.
    unlinks = [i for i, name in (line.split() for line in run.stderr.decode().splitlines()) if name == "unlink"]
    assert len(unlinks) == 2
    for i, step in enumerate(unlinks):
        f = setup(base / f"unlink-{i}", keys, "manager")
        result = sp.run([f.gate, *device(f.root, f.writer)], input=frame(f), capture_output=True,
                        timeout=10, check=True, env=dict(os.environ, SSH_ORIGINAL_COMMAND="false", DOXA_FAIL=step))
        proof = json.loads(result.stdout[4:])["result"]
        assert proof["state"] == "removalPending"
        saved = snapshot(f.bundle)
        assert len(saved) == len(unlinks) - i
        assert call(f.gate, f.root, f.writer, "status", dict(scope=f.scope), operation=f.op) == proof
        assert delete(f, f.writer, f.args) == proof and snapshot(f.bundle) == saved
        call(f.gate, f.root, f.other, "read", book.ref, deny=True)
    metadata_after_intent(base, keys, stages["dirty"])
    print("Cloud 3.5 nine deletion boundaries, two failed unlinks and intervening shared metadata edits OK")


if __name__ == "__main__":
    assert len(sys.argv) == 2 and __debug__
    with tempfile.TemporaryDirectory() as tmp:
        base = Path(tmp)
        keys = [public(base, role) for role in ("manager", "friend", "guest")]
        reading_history(setup(base / "reading-history", keys, "owner"))
        for role in ("owner", "manager"):
            parity(setup(base / ("library-" + role), keys, role, extra=True))
        print("Cloud 3.5 owner and manager deletion, profile preservation and re-add OK")
        if os.getenv("DOXA_MATRIX"):
            interruptions(base, keys)
