"""Gated wire, content and inventory checks on a disposable production or fault build."""
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile

import remote_fixture as book
from gate_publish_test import Upload
from gate_test import call
from link_test import Fixture, packet, public


def book_files(f):
    client = f.gate, f.root, f.owner
    u = Upload(f)
    u.prepare()
    u.send("commit")
    u.check("complete")
    for fields in (dict(extra=True), dict(requestId="../bad"), dict(libraryId=book.uid()),
                   dict(protocol="2"), dict(root=str(f.root)), dict(root="/\n")):
        call(*client, "stat", deny=True, **fields)
    f.invoke(f.issuer, packet("stat", {}) + b"x", deny=True)
    call(*client, "read", dict(book.ref, sha256="../file"), deny=True)
    call(*client, "commit", dict(scope=dict(u.scope, length=0)), operation=u.op, deny=True)
    args = dict(kind="content", length=3, sha256=book.sha(b"abc"))
    for body in (b"a", b"abcd", b"bad"):
        call(*client, "stage", args, operation=book.uid(), body=body, deny=True)

    # Refusing non-regular or multiply-linked content must leave the original intact.
    content = f.root / "objects" / f"{book.h}.{book.generation}" / "content"
    outside = f.base / "outside"
    outside.write_bytes(b"secret")
    saved = f.base / "original"
    content.rename(saved)
    for make in (lambda: content.symlink_to(outside), lambda: content.hardlink_to(outside),
                 lambda: os.mkfifo(content), lambda: content.symlink_to("/dev/zero")):
        make()
        call(*client, "read", book.ref, deny=True)
        content.unlink()
    saved.rename(content)
    assert outside.read_bytes() == b"secret"
    u.check("complete")

    # Never repair a same-sized but damaged original through an upload retry.
    damaged = b"!" + book.data[1:]
    content.write_bytes(damaged)
    assert call(*client, "hash", book.ref)["sha256"] == book.sha(damaged)
    call(*client, "commit", dict(scope=u.scope), operation=u.op, deny=True)
    assert content.read_bytes() == damaged
    content.write_bytes(book.data)
    u.check("complete")


def inventory(f):
    client = f.gate, f.root, f.owner
    stages = f.root / "staging"
    for _ in range(130):
        pending = stages / book.uid()
        pending.mkdir()
        (pending / "content").write_bytes(b"partial")
    first = call(*client, "scan", dict(records=True))
    assert not first["final"] and len(first["entries"]) == 128
    page = dict(cursor=first["cursor"], revision=first["revision"], records=True)
    last = call(*client, "list", page)
    assert last["final"] and last["cursor"] is None
    entries = first["entries"] + last["entries"]
    expected = {book.sha(p.name.encode()) for p in stages.iterdir() if any(p.iterdir())}
    assert len(entries) == 1 + len(expected)
    assert {e["entryDigest"] for e in entries if e["kind"] == "leftover"} == expected
    call(*client, "scan", dict(page, revision=0), deny="STALE")

    request = packet("scan", dict(records=True, stream=True))
    output = subprocess.check_output([f.gate, *f.issuer], input=request, timeout=10,
                                     env=dict(os.environ, SSH_ORIGINAL_COMMAND="false"))
    frames = []
    while output:
        size = int.from_bytes(output[:4], "big")
        assert 0 < size <= 65536 and len(output) >= 4 + size
        result = json.loads(output[4:4 + size])
        assert result["ok"] and result["requestId"] == json.loads(request[4:])["requestId"]
        frames.append(result["result"])
        output = output[4 + size:]
    assert frames == [first, last]
    call(*client, "read", book.ref, raw=book.data)


if __name__ == "__main__":
    assert len(sys.argv) == 2 and __debug__
    with tempfile.TemporaryDirectory() as tmp:
        base = Path(tmp)
        fixture = Fixture(base, sys.argv[1], [public(base, str(i)) for i in range(2)])
        book_files(fixture)
        inventory(fixture)
        print("Gated framing, original integrity and streamed inventory OK")
