"""Cloud Librarian CLI and v4 protocol compatibility checks on disposable accounts."""
from pathlib import Path
import json
import os
import subprocess
import sys
import tempfile
import zipfile

import remote_fixture as book
from gate_test import call, device, stage
from link_test import Fixture, account_transactions, packet, public
from role_test import assignment, key
from remote_fixture import encode, sha, uid


def launch(executable, flags, data, home, *, forced=False):
    env = dict(os.environ, HOME=str(home))
    env.pop("SSH_ORIGINAL_COMMAND", None)
    if forced:
        env["SSH_ORIGINAL_COMMAND"] = "false"
    result = subprocess.run([*executable, *flags], input=data, env=env,
                            capture_output=True, timeout=10)
    assert len(result.stdout) >= 4 and len(result.stdout) == 4 + int.from_bytes(result.stdout[:4], "big"), flags
    response = json.loads(result.stdout[4:])
    assert response["protocol"] == "1.0" and response["requestId"] is None, flags
    if flags == ["--version"]:
        assert result.returncode == 0 and response["ok"] is True
        version = response["result"]
        assert version["protocol"] == "1.0" and version["version"] and version["arch"]
    else:
        assert result.returncode == 1 and response["ok"] is False, flags
        assert response["code"] == "DENIED" and "result" not in response, flags


def standalone(base, executable):
    """Also callable with a user-mode emulator prefix for packaged ARM checks."""
    assert base.is_dir() and not any(base.iterdir())
    root = ["--root", str(base)]
    readonly = ["--read-only"]
    caps = book.frame(encode(dict(protocol="1.0", requestId=uid(), command="capabilities", args={})))
    launch(executable, ["--version"], b"", base)
    # The former standalone API accepted root in stdin or via a fixed launcher.
    for flags in ([], readonly, root, root + readonly):
        launch(executable, flags, caps, base)
        init = packet("init", {}, operationId=uid(), **({} if flags[:1] == ["--root"] else {"root": str(base)}))
        launch(executable, flags, init, base)
        assert not any(base.iterdir()), flags
    launch(executable, root, caps, base, forced=True)
    malformed = [
        ["--root"], [b"\xff"], ["--unknown"], ["--version", "extra"], ["--admin", "extra"],
        ["--key-transaction"], ["--key-transaction", "unknown"],
        ["--key-transaction", "bootstrap", "extra"], root + ["--admin"],
    ]
    for flags in malformed:
        launch(executable, flags, caps, base)
        assert not any(base.iterdir()), flags
    print("CLI version OK, retired and malformed invocation denials:", 9 + len(malformed))


def snapshot(f):
    return (f.managed.read_bytes(), {
        path.relative_to(f.root): (path.stat().st_mode, path.read_bytes() if path.is_file() else None)
        for path in f.root.rglob("*")
    })


def retired_library(f):
    # Reconstruct an empty schema 3 store without invoking its retired initializer.
    old = f.base / "old"
    old.mkdir()
    for folder in ("objects", "operations", "lifecycle", "sidecars", "staging"):
        (old / folder).mkdir()
    for name in ("lock", "revision"):
        (old / name).touch(mode=0o600)
    (old / "library.json").write_bytes(encode(dict(
        schema=3, encoding=1, layout="bundle1", libraryId=book.library, createdAtMillis=1)))

    def contents():
        return {p.relative_to(old): (p.stat().st_ino, p.read_bytes() if p.is_file() else None)
                for p in old.rglob("*")}

    before = contents()
    call(f.gate, old, None, "inspect", deny="UNSUPPORTED_SCHEMA")
    assert contents() == before
    call(f.gate, old, None, "init", dict(profileId=uid()), deny="CONFLICT")
    assert contents() == before
    print("Schema 3 library refused and unchanged")


def matrix(f):
    retired_library(f)
    actors = {"owner": f.owner}
    for blob, role in zip(f.keys[2:], ("manager", "friend", "guest"), strict=True):
        actors[role] = key(f.admin("assign", **assignment(blob, role)))
    assert len(f.admin("users")["entries"]) == 4
    baseline = {"library-v4", "profiles-v1", "owner-recovery-v1", "owner-handoff-v1"}
    info = f.admin("inspect")
    assert info["schema"] == 4 and baseline <= set(info["features"])

    for role, actor in actors.items():
        writer = role in ("manager", "owner")
        caps = call(f.gate, f.root, actor, "capabilities")
        assert baseline <= set(caps["features"])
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
    for argv, data in ((f.issuer, packet("stat", {})), (flags, packet("enroll", f.claim))):
        malformed = [argv[:-1], argv + ["--read-only"], [*argv[:2], "--unknown", *argv[3:]]]
        for args in malformed:
            launch([f.gate], args, data, f.base, forced=True)
            assert snapshot(f) == before, args
    print("Malformed device and ticket denials: 6")
    for cmd in ("stat", "users", "capabilities"):
        f.invoke(flags, packet(cmd, {}), deny=True)
        assert snapshot(f) == before, cmd
    for cmd in ("stat", "enroll"):
        call(f.gate, f.root, None, cmd, f.claim if cmd == "enroll" else {}, deny=True)
        assert snapshot(f) == before, cmd
    f.invoke(flags, packet("enroll", f.claim))
    assert f.status()["state"] == "pending"
    print("Ticket and admin controls passed, 5 denials")


def packaged(directory, apk):
    # Gradle's staged files have already passed the source and binary pins.
    assets = Path("app/build/generated/doxaRemote/assets/doxa-remote")
    native = "x86_64-unknown-linux-musl"
    targets = {native, "aarch64-unknown-linux-musl", "armv7-unknown-linux-musleabihf"}
    manifest = (assets / "manifest.json").read_bytes()
    entries = json.loads(manifest)["targets"]
    assert entries.keys() == targets
    for name in sorted(targets):
        digest = sha((assets / name).read_bytes())
        assert digest == entries[name]["sha256"], name
        print(name, digest)
    executable = directory / "helper"
    if apk:
        with zipfile.ZipFile(apk) as archive:
            for name in sorted(targets | {"manifest.json"}):
                entry = "assets/doxa-remote/" + name
                assert archive.namelist().count(entry) == 1, entry
                assert archive.read(entry) == (assets / name).read_bytes(), entry
            executable.write_bytes(archive.read("assets/doxa-remote/" + native))
    else:
        executable.write_bytes((assets / native).read_bytes())
    executable.chmod(0o700)
    return executable


if __name__ == "__main__":
    if not __debug__:
        raise SystemExit("The command matrix requires Python assertions")
    with tempfile.TemporaryDirectory() as directory:
        work = Path(directory)
        match sys.argv[1:]:
            case ["--staged"]:
                binary = packaged(work, None)
            case ["--apk", apk]:
                binary = packaged(work, apk)
            case [binary] if not binary.startswith("--"):
                pass
            case _:
                raise SystemExit("Usage: command_matrix.py BINARY | --staged | --apk PATH")
        base = work / "account"
        base.mkdir()
        standalone(base, [binary])
        keys = [public(base, str(i)) for i in range(5)]
        account_transactions(Fixture(base / "utility", binary, keys))
        print("Account utility: all eight modes OK")
        matrix(Fixture(base / "gate", binary, keys))
