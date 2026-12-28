"""Cloud 3.6. Only generated keys, synthetic requests and private disposable stores."""
import json
import os
from pathlib import Path
import shutil
import subprocess as sp
import sys
import tempfile
import time

from gate_test import call, device, stage
from gate_delete_test import publish
from link_test import Fixture, public, packet
from role_test import assignment, key
import test as book
from test import uid, encode, sha


def plan(f):
    roster = f.admin("roster")
    return dict(profileId=f.profile, expectedRevision=roster["revision"], exclusive=True,
                confirmed=True, handoffId=uid(), rosterDigest=roster["rosterDigest"])


def deny(f, command, args, code=True):
    stat = f.root.stat()
    call(f.gate, f.root, None, command, args, deny=code, expectedRootId=f"{stat.st_dev}-{stat.st_ino}")


def exercise(f):
    admin, root = f.admin, f.root
    manager = key(admin("assign", **assignment(f.keys[0], "manager")))
    publish(f, manager, book.generation, 0)
    args = plan(f)
    for other in (dict(confirmed=False), dict(exclusive=False), dict(expectedRevision=1),
                  dict(profileId=manager["profileId"]), dict(rosterDigest="f" * 64)):
        deny(f, "withdraw", {**args, **other})
    for actor in (manager, f.owner):
        call(f.gate, root, actor, "withdraw", args, deny="DENIED")
    call(f.gate, root, f.owner, "invite", dict(f.approve, publicKey=f.keys[1]))
    deny(f, "withdraw", args, "BUSY")
    call(f.gate, root, f.owner, "cancel", dict(invitationId=f.token))

    hold_writer(f, args)
    standby = admin("withdraw", **args)
    assert standby["access"] == "fallback" and standby == admin("inspect")
    assert standby == admin("withdraw", **args)
    deny(f, "activate", {}, "DENIED")
    assert admin("roster")["rosterDigest"] == args["rosterDigest"]
    for actor in (manager, f.owner):
        call(f.gate, root, actor, "stat", deny="DENIED")
    old = f.base / "withdrawn"
    f.gate.rename(old)
    shutil.copy2(old, f.gate)
    call(f.gate, root, manager, "stat", deny="DENIED")
    deny(f, "reactivate", dict(args, handoffId=uid()), "STALE")
    deny(f, "reactivate", dict(args, exclusive=False), "DENIED")
    deny(f, "reactivate", dict(args, expectedRevision=4), "STALE")
    # Restore evidence only within this disposable fixture.
    receipt = root / "links" / (manager["grantId"] + ".json")
    raw = receipt.read_bytes()
    changed = json.loads(raw)
    changed["candidate"]["label"] = "Modified"
    receipt.write_bytes(encode(changed))
    deny(f, "reactivate", args, "STALE")
    receipt.write_bytes(raw)
    assert admin("inspect") == standby
    live = admin("reactivate", **args)
    assert live["access"] == "gated" and admin("reactivate", **args) == live
    deny(f, "withdraw", args, "STALE")
    for actor in (manager, f.owner):
        call(f.gate, root, actor, "read", book.ref, raw=book.data)

    # Subsequent admissions must use the new gate and preserve the first
    # authority binding, even after another round trip through fallback.
    friend = key(admin("assign", **assignment(f.keys[2])))
    next_plan = plan(f)
    admin("revoke", grantId=manager["grantId"], fingerprint=manager["fingerprint"])
    deny(f, "withdraw", next_plan, "STALE")
    again = plan(f)
    admin("withdraw", **again)
    admin("reactivate", **again)
    call(f.gate, root, manager, "stat", deny="DENIED")
    call(f.gate, root, friend, "read", book.ref, raw=book.data)
    deny(f, "withdraw", args)

    stage(f.gate, root, f.owner, uid(), "content", book.data)
    deny(f, "withdraw", plan(f), "BUSY")


def hold_writer(f, args):
    # A personal upload releases the publication lock while receiving data.
    # Withdrawal must still wait until the writer has left the store.
    directory = f.root / "profiles" / f.profile
    row = dict(deviceId=uid(), eventId="018f0000-0000-7000-8000-000000000001",
               sequence=1, acceptedAtMillis=5, shelfId="018f0000-0000-7000-8000-000000000002",
               action="create", order=1, name="Research")
    raw = encode(dict(schema=4, profileId=f.profile, libraryId=book.library, revision=1,
                      kind="bookshelves", payload=[row], payloadDigest=sha(encode([row]))))
    request = packet("replace", dict(kind="bookshelves", expectedRevision=0, expectedDigest=None,
                                     length=len(raw), sha256=sha(raw)))
    with sp.Popen([f.gate, *device(f.root, f.owner)], stdin=sp.PIPE, stdout=sp.PIPE,
                  env=dict(os.environ, SSH_ORIGINAL_COMMAND="false")) as proc:
        try:
            proc.stdin.write(request + raw[:-1])
            proc.stdin.flush()
            deadline = time.monotonic() + 5
            while not any(directory.glob(".pending-*")):
                assert time.monotonic() < deadline and proc.poll() is None
                time.sleep(.01)
            deny(f, "withdraw", args, "BUSY")
            reply, _ = proc.communicate(raw[-1:], timeout=5)
            assert proc.returncode == 0 and json.loads(reply[4:])["ok"]
            assert (directory / "bookshelves.json").read_bytes() == raw
        finally:
            if proc.poll() is None:
                proc.kill()


def interrupt(f, command, at=None):
    args = plan(f)
    if command == "reactivate":
        f.admin("withdraw", **args)
    stat = f.root.stat()
    frame = packet(command, args, expectedRootId=f"{stat.st_dev}-{stat.st_ino}", root=str(f.root))
    f.invoke(["--admin"], frame, stop=at, trace=("handoff-", "withdraw-", "position-replace"))
    if at is None:
        return f.trace
    expected = "gated" if command == "reactivate" else "fallback"
    state = f.admin("inspect")
    assert state["access"] in ("gated", "fallback")
    call(f.gate, f.root, f.owner, "stat", deny=state["access"] == "fallback")
    assert f.admin(command, **args)["access"] == expected
    assert not list(f.root.glob(".pending-*")), "unexpected root file blocks strict SFTP open"
    call(f.gate, f.root, f.owner, "stat", deny=expected == "fallback")


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as directory:
        base = Path(directory)
        keys = [public(base, str(i)) for i in range(3)]

        def fresh():
            return Fixture(Path(tempfile.mkdtemp(dir=base)), sys.argv[1], keys)

        exercise(fresh())
        for cmd in ("withdraw", "reactivate"):
            points = interrupt(fresh(), cmd)
            assert len(points) == (5 if cmd == "withdraw" else 4), points
            for index in points.values():
                interrupt(fresh(), cmd, index)
        print("Cloud 3.6 owner fallback, frozen history, in-flight writer and 9 interrupted switches OK")
