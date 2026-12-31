"""Compatibility baseline. Only the standalone controls change at dispatcher retirement."""
from pathlib import Path
import json
import subprocess
import sys
import tempfile

import remote_fixture as book
from gate_test import call, device, stage
from link_test import Fixture, packet, public
from role_test import assignment, key
from remote_fixture import encode, sha, uid


def standalone(base):
    # Old harness only. These four forms become explicit denials at retirement.
    read = {"version", "capabilities", "status", "hash", "read", "stat", "scan", "list", "event list"}
    write = {"init", "stage", "commit", "event append", "delete", "cleanup"}
    request = encode(dict(protocol="1.0", requestId=uid(), command="capabilities", args={}))
    frame = book.frame(request)
    for prefix in ([], ["--root", str(base)]):
        for suffix in ([], ["--read-only"]):
            result = subprocess.run([sys.argv[1], *prefix, *suffix], input=frame,
                                    capture_output=True, timeout=10, check=True)
            assert len(result.stdout) == 4 + int.from_bytes(result.stdout[:4], "big")
            response = json.loads(result.stdout[4:])
            assert response["ok"] and response["requestId"] == json.loads(request)["requestId"]
            caps = response["result"]
            assert caps["schema"] == 3
            assert set(caps["operations"]) == (read if suffix else read | write)
    print("Standalone only: 4 advertised command sets")


def snapshot(f):
    return (f.managed.read_bytes(), {
        path.relative_to(f.root): (path.stat().st_mode, path.read_bytes() if path.is_file() else None)
        for path in f.root.rglob("*")
    })


def matrix(f):
    actors = {"owner": f.owner}
    for blob, role in zip(f.keys[2:], ("manager", "friend", "guest"), strict=True):
        actors[role] = key(f.admin("assign", **assignment(blob, role)))
    assert len(f.admin("users")["entries"]) == 4
    assert f.admin("inspect")["schema"] == 4

    for role, actor in actors.items():
        writer = role in ("manager", "owner")
        caps = call(f.gate, f.root, actor, "capabilities")
        assert caps["isOwner"] == (role == "owner")
        assert caps["role"] == ("manager" if writer else role)
        for cmd in ("stat", "list", "scan"):
            assert call(f.gate, f.root, actor, cmd)["revision"] == 0
        op = uid()
        if writer:
            stage(f.gate, f.root, actor, op, "content", book.data)
            staged = call(f.gate, f.root, actor, "hash", dict(kind="content", stageId=op))
            assert staged["sha256"] == sha(book.data)
        address = dict(kind="bookshelves")
        if role != "guest":
            call(f.gate, f.root, actor, "read", address)
        denied = [
            ("version", {}, None), ("init", {}, op), ("cleanup", {}, op),
            ("event list", dict(sha256=book.h, generationId=book.generation), None),
            ("event append", {}, op), ("users", {}, None),
            ("enroll", f.claim, None),
            ("read", dict(kind="catalog", slot="current", expectedRevision=0), None),
            ("commit", dict(kind="catalog"), op),
            ("commit", dict(position={}), op),
            ("commit", dict(scope=dict(action="append")), op),
            ("delete", dict(manifestDigest=sha(book.data)), op),
        ]
        if role == "guest":
            denied.append(("read", address, None))
        before = snapshot(f)
        for cmd, args, operation in denied:
            call(f.gate, f.root, actor, cmd, args, operation=operation, deny=True)
            assert snapshot(f) == before, (role, cmd)
        kinds = ["segment", "catalog", "manifest"]
        if not writer:
            kinds.append("content")
        for kind in kinds:
            stage(f.gate, f.root, actor, uid(), kind, book.data, deny=True)
            assert snapshot(f) == before, (role, kind)
        print(role, "denials:", len(denied) + len(kinds))

    out = call(f.gate, f.root, f.owner, "invite", f.approve)
    ticket = dict(f.owner, grantId=f.token, fingerprint=out["temporaryFingerprint"])
    flags = ["--invite" if x == "--grant" else x for x in device(f.root, ticket)]
    before = snapshot(f)
    for cmd in ("stat", "users", "capabilities"):
        f.invoke(flags, packet(cmd, {}), deny=True)
        assert snapshot(f) == before, cmd
    for cmd in ("stat", "enroll"):
        call(f.gate, f.root, None, cmd, f.claim if cmd == "enroll" else {}, deny=True)
        assert snapshot(f) == before, cmd
    f.invoke(flags, packet("enroll", f.claim))
    assert f.status()["state"] == "pending"
    print("Ticket and admin controls passed, 5 denials")


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as directory:
        base = Path(directory)
        standalone(base)
        matrix(Fixture(base, sys.argv[1], [public(base, str(i)) for i in range(5)]))
