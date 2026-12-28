"""Cloud 3.5. Disposable, generated keys only. No server or existing library."""
import base64
import hashlib
from pathlib import Path
import sys
import tempfile

from gate_test import call, profile_files, publication, stage
from link_test import Fixture, packet, public
import test as book
from test import uid


def assignment(blob, role="friend", profile=None):
    digest = hashlib.sha256(base64.b64decode(blob)).digest()
    return dict(role=role, profileId=profile or uid(), grantId=uid(), publicKey=blob,
                fingerprint="SHA256:" + base64.b64encode(digest).decode().rstrip("="),
                label="Reader's tablet", confirmed=True, createProfile=profile is None)


def key(args):
    return {name: args[name] for name in ("role", "profileId", "grantId", "fingerprint")}


def assign(f, args, stop=None):
    s = f.root.stat()
    frame = packet("assign", args, expectedRootId=f"{s.st_dev}-{s.st_ino}", root=str(f.root))
    f.invoke(["--admin"], frame, stop=stop)
    points = f.trace if stop is None else {}
    # Replay the exact approval after an interrupted publication or a lost response.
    answer = f.admin("assign", **args)
    assert answer["active"] and key(answer) == key(args)
    assert f.managed.read_text().count(args["publicKey"]) == 1
    assert call(f.gate, f.root, key(args), "capabilities") == answer
    return points


def permissions(f):
    gate, root = f.gate, f.root
    rid = f.admin("roster")["rootId"]
    args = assignment(f.keys[0])
    before = f.managed.read_bytes()
    for bad in (dict(role="owner"), dict(role="unknown"), dict(profileId=f.profile),
                dict(profileId=book.library), dict(confirmed=False), dict(createProfile=False),
                dict(fingerprint=f.owner["fingerprint"]), dict(role="manager", profileId=f.profile)):
        call(gate, root, None, "assign", {**args, **bad}, deny=True, expectedRootId=rid)
    call(gate, root, None, "assign", args, deny="STALE", expectedRootId="0-0")
    call(gate, root, f.owner, "assign", args, deny="DENIED")
    assert list((root / "profiles").iterdir()) == [root / "profiles" / f.profile]
    assert not list((root / "links").iterdir()) and f.managed.read_bytes() == before
    first = key(f.admin("assign", **args))
    call(gate, root, None, "assign", dict(args, role="manager"), deny=True, expectedRootId=rid)
    second = key(f.admin("assign", **assignment(f.keys[1])))
    third = key(f.admin("assign", **assignment(f.keys[2], "manager", first["profileId"])))
    guest = key(f.admin("assign", **assignment(f.keys[3], "guest")))
    # Additional readers do not exhaust the independent owner-device quota.
    call(gate, root, f.owner, "invite", dict(f.approve, publicKey=f.keys[4]))
    call(gate, root, f.owner, "cancel", dict(invitationId=f.token))
    publication(gate, root, f.owner, third)
    # Run the complete personal-file suite with a Manager and a Friend. Losing
    # the owner profile must not send another reader into that directory.
    profile_files(gate, root, third, first)
    private = root / "profiles" / f.profile / "books"
    offline = f.base / "offline"
    private.rename(offline)
    try:
        for actor in (first, second, guest):
            assert call(gate, root, actor, "stat")["revision"] == 2
        call(gate, root, f.owner, "stat", deny=True)
    finally:
        offline.rename(private)
    # An interrupted upload is diagnostic information for a writer, never a public row.
    op = uid()
    stage(gate, root, third, op, "content", book.data)
    assert len(call(gate, root, third, "list")["entries"]) == 2
    for actor in (first, second, guest):
        for cmd in ("scan", "list"):
            row, = call(gate, root, actor, cmd)["entries"]
            assert row["kind"] == "object"
        call(gate, root, actor, "hash", dict(kind="content", stageId=op), deny="DENIED")
        for kind in ("notes", "progress", "ink", "visibility", "bookshelves"):
            address = dict(kind=kind)
            if kind != "bookshelves":
                address.update(bookHash=book.h, generationId=book.generation)
            if actor != first:
                call(gate, root, actor, "read", address, deny="DENIED" if actor == guest else False)
            call(gate, root, actor, "read", dict(address, profileId=f.profile), deny=True)
    data = (root / "profiles" / first["profileId"] / "books" /
            book.h / book.generation / "progress.json").read_bytes()
    position = dict(kind="progress", bookHash=book.h, generationId=book.generation)
    call(gate, root, second, "read", position)
    call(gate, root, third, "read", position, raw=data)
    call(gate, root, guest, "read", position, deny="DENIED")
    f.admin("revoke", grantId=first["grantId"], fingerprint=first["fingerprint"])
    call(gate, root, None, "assign", args, deny=True, expectedRootId=rid)
    call(gate, root, first, "read", position, deny="DENIED")
    call(gate, root, third, "read", position, raw=data)


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as directory:
        base = Path(directory)
        keys = [public(base, str(i)) for i in range(5)]

        def fresh():
            return Fixture(Path(tempfile.mkdtemp(dir=base)), sys.argv[1], keys)

        permissions(fresh())
        points = assign(fresh(), assignment(keys[0]))
        assert set(points) == {"assign-approved", "assign-profile", "link-approved", "link-key",
                               "link-grant", "link-final"}
        for stop in points.values():
            assign(fresh(), assignment(keys[0]), stop)
        print("Cloud 3.5 role bindings, reader isolation and 6 interrupted assignments OK")
