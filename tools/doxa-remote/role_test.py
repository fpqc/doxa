"""Cloud 3.5. Disposable, generated keys only. No server or existing library."""
import base64
import hashlib
from pathlib import Path
import sys
import tempfile

from gate_test import device, call, profile_files, publication, stage
from link_test import Fixture, packet, public
import remote_fixture as book
from remote_fixture import uid


def assignment(blob, role="friend", profile=None):
    digest = hashlib.sha256(base64.b64decode(blob)).digest()
    return dict(role=role, profileId=profile or uid(), grantId=uid(), publicKey=blob,
                fingerprint="SHA256:" + base64.b64encode(digest).decode().rstrip("="),
                displayName="Reader", label="Reader's tablet", confirmed=True, createProfile=profile is None)


def key(args):
    return {name: args[name] for name in ("profileId", "grantId", "fingerprint")}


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


def change(f, actor, revision, role):
    args = dict(profileId=actor["profileId"], expectedAccessRevision=revision, confirmed=True, operationId=uid())
    cmd = "revoke user"
    if role:
        cmd = "change permission"
        args["role"] = role
    f.admin(cmd, **args)
    f.admin(cmd, **args)  # lost reply
    actor["accessRevision"] = revision + 1

def link(f, issuer, temporary, permanent):
    token = uid()
    invite = call(f.gate, f.root, issuer, "invite",
                  dict(invitationId=token, approved=True, publicKey=temporary))
    flags = device(f.root, dict(issuer, grantId=token, fingerprint=invite["temporaryFingerprint"]))
    flags[flags.index("--grant")] = "--invite"
    guest = key(assignment(permanent, profile=issuer["profileId"]))
    f.invoke(flags, packet("enroll", dict(invitationId=token, grantId=guest["grantId"],
                                         publicKey=permanent, label="Another phone")))
    receipt = call(f.gate, f.root, issuer, "confirm", dict(invitationId=token, confirmed=True,
                   grantId=guest["grantId"], fingerprint=guest["fingerprint"]))
    assert receipt["profileId"] == issuer["profileId"] and receipt["state"] == "confirmed"
    assert receipt["role"] == invite["role"] and not receipt["isOwner"]
    assert call(f.gate, f.root, guest, "capabilities")["role"] == receipt["role"]
    return guest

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
    third = link(f, first, f.keys[5], f.keys[2])
    assert len(f.admin("users")["entries"]) == 3
    assert len(call(gate, root, third, "devices")["entries"]) == 2
    before = f.managed.read_bytes()
    change(f, first, 1, "manager")
    third["accessRevision"] = 2
    assert f.managed.read_bytes() == before
    for who in (third, first):
        caps = call(gate, root, who, "capabilities")
        assert caps["role"] == "manager" and not caps["isOwner"] and caps["accessRevision"] == 2
    guest = key(f.admin("assign", **assignment(f.keys[3], "guest")))
    # Additional readers do not exhaust the independent owner-device quota.
    call(gate, root, f.owner, "invite", dict(f.approve, publicKey=f.keys[4]))
    call(gate, root, f.owner, "cancel", dict(invitationId=f.token))
    publication(gate, root, f.owner, third)
    # Both devices see the same role and profile. Losing
    # the owner profile must not send another reader into that directory.
    profile_files(gate, root, third, first)
    change(f, third, 2, "friend")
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
    stage(gate, root, f.owner, op, "content", book.data)
    assert len(call(gate, root, f.owner, "list")["entries"]) == 2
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
    change(f, third, 3, "guest")
    call(gate, root, third, "read", position, deny="DENIED")
    call(gate, root, third, "invite", f.approve, deny="DENIED")
    change(f, third, 4, "friend")
    call(gate, root, third, "read", position, raw=data)
    change(f, third, 5, None)
    call(gate, root, third, "stat", deny="DENIED")
    assert f.keys[2] not in f.managed.read_text()

def fence(f):
    gate, root = f.gate, f.root
    manager = key(f.admin("assign", **assignment(f.keys[0], "manager")))
    sibling = link(f, manager, f.keys[1], f.keys[2])
    for target in (f.owner, manager):
        call(gate, root, manager, "revoke device", dict(grantId=target["grantId"],
             fingerprint=target["fingerprint"], confirmed=True), deny="DENIED")
    assert len(call(gate, root, manager, "devices")["entries"]) == 2
    for target in (f.owner, manager):
        call(gate, root, manager, "change permission", dict(profileId=target["profileId"],
             confirmed=True, expectedAccessRevision=1, role="guest", operationId=uid()), deny=True)
    op = uid()
    stage(gate, root, manager, op, "content", book.data)
    stage(gate, root, manager, op, "record", book.record)
    token = uid()
    invite = call(gate, root, manager, "invite", dict(invitationId=token, approved=True, publicKey=f.keys[3]))
    flags = device(root, dict(manager, grantId=token, fingerprint=invite["temporaryFingerprint"]))
    flags[flags.index("--grant")] = "--invite"
    change(f, manager, 1, "friend")
    call(gate, root, sibling, "commit", dict(scope=book.scope), operation=op, deny="ACCESS_CHANGED")
    change(f, manager, 2, "manager")
    f.invoke(flags, packet("enroll", dict(invitationId=token, grantId=uid(),
                          publicKey=f.keys[4], label="Late phone")), deny=True)
    assert call(gate, root, manager, "invitation", dict(invitationId=token))["state"] == "cancelled"
    # A stale session and an updated session both fail to publish the old staged bytes.
    call(gate, root, manager, "commit", dict(scope=book.scope), operation=op, expectedAccessRevision=1,
         deny="ACCESS_CHANGED")
    call(gate, root, manager, "commit", dict(scope=book.scope), operation=op, deny="DENIED")
    assert call(gate, root, manager, "stat")["revision"] == 0
    args = dict(grantId=sibling["grantId"], fingerprint=sibling["fingerprint"], confirmed=True)
    call(gate, root, manager, "revoke device", args)
    call(gate, root, manager, "revoke device", args)
    call(gate, root, sibling, "stat", deny="DENIED")
    assert call(gate, root, manager, "stat")["role"] == "manager"
    assert f.keys[2] not in f.managed.read_text()
    recovery = assignment(f.keys[5], profile=manager["profileId"])
    for name in ("role", "createProfile", "displayName"):
        del recovery[name]
    rid = f.admin("roster")["rootId"]
    for invalid in (recovery, dict(recovery, expectedAccessRevision=1)):
        call(gate, root, None, "recover", invalid, deny=True, expectedRootId=rid)
    assert f.keys[5] not in f.managed.read_text()
    recovered = f.admin("recover", **recovery, expectedAccessRevision=3)
    assert recovered["active"] and recovered["role"] == "manager"
    assert recovered == f.admin("recover", **recovery, expectedAccessRevision=3)

def interrupted_change(f, revoke, stop=None):
    user = key(f.admin("assign", **assignment(f.keys[0])))
    other = link(f, user, f.keys[1], f.keys[2])
    request = dict(operationId=uid(), profileId=user["profileId"], expectedAccessRevision=1, confirmed=True)
    cmd = "revoke user" if revoke else "change permission"
    if not revoke:
        request["role"] = "manager"
    frame = packet(cmd, request, root=str(f.root), expectedRootId=f.admin("roster")["rootId"])
    f.invoke(["--admin"], frame, stop=stop, trace=("permission-",))
    for _ in range(2):
        f.admin(cmd, **request)
    for actor in (user, other):
        if revoke:
            call(f.gate, f.root, actor, "stat", deny="DENIED")
        else:
            row = call(f.gate, f.root, actor, "stat")
            assert row["role"] == "manager" and row["accessRevision"] == 2
    for blob in (f.keys[0], f.keys[2]):
        assert f.managed.read_text().count(blob) == (0 if revoke else 1)
    call(f.gate, f.root, None, cmd, dict(request, operationId=uid()), deny="STALE")
    return f.trace if stop is None else {}

if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as directory:
        base = Path(directory)
        keys = [public(base, str(i)) for i in range(6)]

        def fresh():
            return Fixture(Path(tempfile.mkdtemp(dir=base)), sys.argv[1], keys)

        fence(fresh())
        for revoke in (False, True):
            steps = interrupted_change(fresh(), revoke)
            assert set(steps) == {"permission-intent", "permission-published", "permission-receipt"}
            for stop in steps.values():
                interrupted_change(fresh(), revoke, stop)
        permissions(fresh())
        points = assign(fresh(), assignment(keys[0]))
        assert set(points) == {"assign-approved", "assign-profile", "assign-user", "assign-active", "link-approved", "link-key",
                               "link-grant", "link-final"}
        for stop in points.values():
            assign(fresh(), assignment(keys[0]), stop)
        print("Cloud user permissions, self-service linking, stale writes, isolation and 14 interrupted changes OK")
