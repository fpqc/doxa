"""Exercise a disposable schema-4 gate through real loopback sshd. No host configuration."""
import contextlib
import json
from pathlib import Path
import shutil
import struct
import subprocess as sp
import sys
import tempfile
import time

import remote_fixture as book
from ssh_fixture import managed_parts, server
from remote_fixture import encode as canonical, sha, uid


def packet(command, library, args=None, **fields):
    if command in ("stage", "commit", "delete", "replace", "invite", "invitation", "confirm", "cancel", "revoke device"):
        fields.setdefault("expectedAccessRevision", 1)
    data = canonical(dict(protocol="1.0", requestId=uid(), command=command,
                          libraryId=library, args=args or {}, **fields))
    return book.frame(data)


def reply(process, success=True, *, raw=b""):
    assert process.returncode == (0 if success else 1), (
        process.returncode, process.stderr, process.stdout[:256])
    data = process.stdout
    boundary = 4 + int.from_bytes(data[:4], "big")
    assert len(data) >= boundary and data[boundary:] == raw, data[:256]
    message = json.loads(data[4:boundary])
    assert message["ok"] is success, message
    return message["result"] if success else message["code"]


@contextlib.contextmanager
def master(ssh, control):
    # Never let a failed multiplexed request fall back to a fresh login.
    shared = ssh + ["-S", control]
    with sp.Popen(shared + ["-N", "-M", "127.0.0.1"], stdin=sp.DEVNULL) as proc:
        try:
            for _ in range(100):
                assert proc.poll() is None, "SSH master exited"
                if control.exists():
                    sp.run(shared + ["-O", "check", "127.0.0.1"], check=True,
                           capture_output=True, timeout=5)
                    break
                time.sleep(.05)
            else:
                raise TimeoutError("SSH master not ready")
            yield shared + ["-o", "ProxyCommand=false"]
        finally:
            proc.terminate()
            proc.wait(timeout=5)


def exercise_links(base, library, first, second, ssh, run, admin, device):
    """All grants and shelves belong to a disposable owner in the loopback fixture."""
    profile = first["profileId"]
    root = base / "books"
    managed = base / ".ssh/authorized_keys"
    issuer, candidate = ssh("first"), ssh("second")

    def public(name):
        return (base / f"{name}.pub").read_text().split()[1]

    def command(client, action, *, success=True, **args):
        return reply(run(client, packet(action, library, args)), success)

    def issue(name, approver=issuer):
        temporary = device(name)
        invitation = uid()
        args = dict(invitationId=invitation, publicKey=public(name), approved=True)
        receipt = command(approver, "invite", **args)
        assert receipt["state"] == "issued"
        assert receipt["invitationId"] == invitation and receipt["profileId"] == profile
        assert receipt["isOwner"] and receipt["role"] == "manager" and receipt["libraryId"] == library
        assert receipt["temporaryFingerprint"] == temporary["fingerprint"]
        assert managed.read_text().count(public(name)) == 1
        return invitation, ssh(name)

    def claim(invitation, grant=second, name="second"):
        return dict(invitationId=invitation, grantId=grant["grantId"], publicKey=public(name), label="Tablet")

    def confirmation(invitation, grant=second):
        return dict(invitationId=invitation, grantId=grant["grantId"],
                    fingerprint=grant["fingerprint"], confirmed=True)

    # Populate private state before granting the second device access.
    shelf = [dict(shelfId="018f0000-0000-7000-8000-000000000001",
                  eventId="018f0000-0000-7000-8000-000000000002",
                  sequence=1, deviceId=uid(), acceptedAtMillis=1700000000000,
                  action="create", order=1, name="Personal reading")]
    data = canonical(dict(schema=4, libraryId=library, profileId=profile, kind="bookshelves",
                          revision=1, payload=shelf, payloadDigest=sha(canonical(shelf))))
    frame = packet("replace", library, dict(kind="bookshelves", length=len(data), sha256=sha(data),
                                            expectedRevision=0, expectedDigest=None))
    assert reply(run(issuer, frame + data))["sha256"] == sha(data)

    def same_profile(client, grant):
        access = command(client, "capabilities")
        assert grant.items() <= access.items() and access["active"]
        result = run(client, packet("read", library, dict(kind="bookshelves")))
        assert reply(result, raw=data) == dict(length=len(data), sha256=sha(data))

    same_profile(issuer, first)
    # Only Full-access may opt this dedicated account into delegated enrollment.
    opt_in = dict(profileId=profile, exclusive=True)
    command(issuer, "enable links", **opt_in, success=False)
    admin("enable links", profileId=profile, exclusive=False, success=False)
    original = managed.read_bytes()
    assert admin("enable links", **opt_in)["profileId"] == profile
    assert managed_parts(managed) == (b"", b"", original)
    command(issuer, "invite", invitationId=uid(), publicKey=public("second"),
            role="manager", approved=True, success=False)
    token, temporary = issue("login")
    command(temporary, "stat", success=False)
    pending = command(temporary, "enroll", **claim(token))
    assert pending["state"] == "pending" and pending["label"] == "Tablet"
    assert pending["fingerprint"] == second["fingerprint"]
    assert public("login") not in managed.read_text() and public("second") not in managed.read_text()
    assert run(temporary, packet("enroll", library, claim(token))).returncode == 255
    assert run(candidate, packet("stat", library)).returncode == 255
    review = command(issuer, "invitation", invitationId=token)
    assert review["issuerId"] == first["grantId"] and review["fingerprint"] == second["fingerprint"]
    assert command(issuer, "confirm", **confirmation(token))["state"] == "confirmed"
    assert managed.read_text().count(public("second")) == 1 and " Doxa: Owner - Tablet" in managed.read_text()
    assert managed_parts(managed)[2] == original
    same_profile(candidate, second)
    command(candidate, "roster", success=False)

    # Key removal alone cannot stop requests on an authenticated SSH connection.
    third = device("third")
    token, temporary = issue("cancel")
    with master(temporary, base/"mux-cancel") as existing:
        assert command(issuer, "cancel", invitationId=token)["state"] == "cancelled"
        assert public("cancel") not in managed.read_text()
        assert managed_parts(managed)[2] == original
        command(existing, "enroll", **claim(token, third, "third"), success=False)
    token, temporary = issue("timeout")
    with master(temporary, base/"mux-time") as existing:
        # Advance only the disposable invitation's lifetime, never the host clock.
        receipt_path = root / "links" / f"{token}.json"
        receipt = json.loads(receipt_path.read_bytes())
        assert receipt["expiresAtMillis"] - receipt["createdAtMillis"] == 600000
        for field in ("createdAtMillis", "expiresAtMillis"):
            receipt[field] -= 600001
        receipt_path.write_bytes(canonical(receipt))
        command(existing, "enroll", **claim(token, third, "third"), success=False)
        assert command(issuer, "invitation", invitationId=token)["state"] == "expired"
        assert public("timeout") not in managed.read_text()

    # A second claim reaching the gate disputes the first, even after key cleanup.
    token, temporary = issue("replay")
    other = device("other")
    with master(temporary, base/"mux-replay") as existing:
        pending = command(existing, "enroll", **claim(token, third, "third"))
        assert pending["state"] == "pending" and public("replay") not in managed.read_text()
        command(existing, "enroll", **claim(token, other, "other"), success=False)
    assert command(issuer, "invitation", invitationId=token)["state"] == "disputed"
    command(issuer, "confirm", **confirmation(token, third), success=False)
    assert public("third") not in managed.read_text() and public("other") not in managed.read_text()

    token, temporary = issue("withdraw", candidate)
    with master(temporary, base/"mux-issuer") as existing:
        assert not admin("revoke", grantId=second["grantId"], fingerprint=second["fingerprint"])["active"]
        command(existing, "enroll", **claim(token, other, "other"), success=False)
    assert not admin("revoke", grantId=first["grantId"], fingerprint=first["fingerprint"])["active"]
    assert all(entry["revoked"] for entry in admin("roster")["entries"])
    assert managed_parts(managed) == (b"", b"", original)
    reply(run(issuer, packet("stat", library)), False)

    # Reinstall after loss of both devices, using only the administrative SSH credential.
    replacement = device("fresh")
    recovery = dict(profileId=profile, grantId=replacement["grantId"], publicKey=public("fresh"),
                    label="Reinstalled", fingerprint=replacement["fingerprint"], confirmed=True)
    admin("recover", **(recovery | {"profileId": uid()}), success=False)
    admin("recover", **(recovery | {"fingerprint": first["fingerprint"]}), success=False)
    assert public("fresh") not in managed.read_text()
    assert admin("recover", **recovery)["active"]
    assert managed.read_text().count(public("fresh")) == 1
    same_profile(ssh("fresh"), replacement)
    assert command(ssh("fresh"), "stat")["revision"] == 0
    rows = admin("roster")["entries"]
    assert [entry["grantId"] for entry in rows if not entry["revoked"]] == [replacement["grantId"]]
    print("v4 loopback OpenSSH without SFTP: device linking and recovery OK")


def exercise_sharing(base, library, first, second, ssh, run, admin, device):
    """Exercise supported operations over independently authenticated SSH connections."""
    managed = base / ".ssh/authorized_keys"
    owner_profile, reader = first["profileId"], uid()
    admin("enable links", profileId=owner_profile, exclusive=True)

    def public(name):
        return (base / f"{name}.pub").read_text().split()[1]

    def assign(name, role, profile):
        grant = second if name == "second" else device(name)
        grant = dict(grant, role=role, profileId=profile)
        receipt = admin("assign", **grant, publicKey=public(name), label=name,
                        confirmed=True, displayName=name, createProfile=True)
        assert receipt["active"] and grant.items() <= receipt.items()
        assert managed.read_text().count(public(name)) == 1
        return grant

    grants = {
        "second": assign("second", "guest", uid()),
        "guest": assign("guest", "guest", uid()),
        "friend": assign("friend", "friend", reader),
        "manager": assign("manager", "manager", uid()),
    }
    # Use an unused key so the invitation cannot be refused for key reuse.
    device("spare")
    device("other")
    invite = dict(invitationId=uid(), publicKey=public("spare"), approved=True)
    keys = managed.read_bytes()
    binding = dict(bookHash=book.h, generationId=book.generation)
    scope = dict(binding, schema=3, libraryId=library, deviceId=uid(), sequence=1)

    def payload(kind, row, **fields):
        return canonical(dict(binding, schema=4, libraryId=library, kind=kind, revision=1,
                              payload=[row], payloadDigest=sha(canonical([row])), **fields))

    def progress(profile, page):
        position = dict(scope, deviceId=uid(), format="epub", locator=dict(page=page), updatedAtMillis=5)
        return payload("progress", position, profileId=profile)

    title = payload("metadata", dict(
        scope, kind="metadata", itemId="018f0000-0000-7000-8000-000000000001",
        eventId="018f0000-0000-7000-8000-000000000002", createdAtMillis=100, updatedAtMillis=100,
        payload=dict(origin="user", fields=dict(title="Shared title"))))
    own, shared = progress(owner_profile, 7), progress(reader, 18)

    with contextlib.ExitStack() as stack:
        # Reuse one connection per grant to check revocation on an open transport.
        clients = {name: stack.enter_context(master(ssh(name), base / f"mux-{name}"))
                   for name in ("first", *grants)}

        def call(name, action, args=None, *, body=b"", raw=b"", deny=False, **fields):
            request = packet(action, library, args, **fields)
            result = reply(run(clients[name], request + body), not deny, raw=raw)
            if deny:
                assert result == "DENIED", (name, action, result)
            return result

        def descriptor(data):
            return dict(length=len(data), sha256=sha(data))

        def replace(name, kind, data, *, deny=False):
            args = dict(binding, kind=kind, expectedRevision=0, expectedDigest=None, **descriptor(data))
            result = call(name, "replace", args, body=data, deny=deny)
            if not deny:
                assert result == descriptor(data)

        def read(name, address, data):
            assert call(name, "read", address, raw=data) == descriptor(data)

        for name, key in grants.items():
            caps = call(name, "capabilities")
            assert caps["active"] and key.items() <= caps.items()
            if key["role"] == "guest":
                call(name, "invite", invite, deny=True)
            else:
                trial = dict(invite, invitationId=uid(), publicKey=public("spare") if name=="friend" else public("other"))
                assert call(name,"invite",trial)["role"]==key["role"]
                assert call(name,"cancel",dict(invitationId=trial["invitationId"]))["state"]=="cancelled"
            call(name, "roster", deny=True)
            call(name, "revoke", dict(grantId=first["grantId"], fingerprint=first["fingerprint"]), deny=True)
        assert managed.read_bytes() == keys

        op = uid()
        for kind, data in (("content", book.data), ("record", book.record)):
            args = dict(kind=kind, **descriptor(data))
            if kind == "content":
                for name in ("second", "guest", "friend"):
                    call(name, "stage", args, operationId=uid(), body=data, deny=True)
            call("manager", "stage", args, operationId=op, body=data)
        receipt = call("manager", "commit", dict(scope=book.scope), operationId=op)
        assert receipt["state"] == "complete" and receipt["recordDigest"] == sha(book.record)

        # Submit valid initial writes before creating any competing revision.
        for name in ("second", "guest", "friend"):
            call(name, "status", dict(scope=book.scope), operationId=uid(), deny=True)
            replace(name, "metadata", title, deny=True)
        replace("manager", "metadata", title)
        replace("first", "progress", own)
        position = dict(binding, kind="progress")
        read("friend", position, b"")
        replace("friend", "progress", shared)
        read("manager", position, b"")
        before = managed.read_bytes()
        # Both role edits apply on the already-open connection, without a key edit.
        for revision, permission in enumerate(("manager", "friend"), 1):
            admin("change permission", profileId=reader, role=permission, confirmed=True,
                  operationId=uid(), expectedAccessRevision=revision)
            assert call("friend","capabilities")["role"] == permission
            assert managed.read_bytes()==before
        read("first", position, own)
        for name in ("second", "guest"):
            call(name, "read", position, deny=True)
            replace(name, "progress", progress(grants[name]["profileId"], 27), deny=True)

        for name in clients:
            scan = call(name, "scan", dict(records=True))
            row, = scan["entries"]
            assert scan["final"] and row["hasMetadata"] and not row["sidecars"]
            assert row["record"] == json.loads(book.record)
            assert owner_profile.encode() not in canonical(scan) and reader.encode() not in canonical(scan)
            assert call(name, "hash", book.ref)["sha256"] == book.h
            read(name, book.ref, book.data)
            read(name, dict(binding, kind="metadata"), title)

        key = grants["manager"]
        revoked = admin("revoke", grantId=key["grantId"], fingerprint=key["fingerprint"])
        assert not revoked["active"] and key.items() <= revoked.items()
        call("manager", "stat", deny=True)
        read("friend", position, shared)
        read("friend", book.ref, book.data)
        assert public("manager") not in managed.read_text()
        assert public("friend") in managed.read_text()
        assert run(ssh("manager"), packet("stat", library)).returncode == 255
    print("v4 loopback OpenSSH without SFTP: shared books, restricted roles and profile isolation OK")


def sftp_read(base, client, library, profile, *, denied=False):
    # Use the OpenSSH client directly. Keep the host pin and the same identity
    # options as the SSH transport. Use a new destination for each attempt.
    source = base / "books/library.json"
    target = base / f"header-{uid()}"
    flags = client[3:]
    assert flags[:2] == ["-T", "-p"]
    result = sp.run(["sftp", "-F", "/dev/null", "-b", "-", "-P", *flags[2:], "127.0.0.1"],
                    input=f"get {source} {target}\n".encode(), capture_output=True, timeout=10)
    if denied:
        assert result.returncode != 0 and not target.exists()
        return
    assert result.returncode == 0, result.stderr
    assert target.read_bytes() == source.read_bytes()
    data = json.loads(target.read_bytes())
    assert data["libraryId"] == library and data["ownerProfileId"] == profile
    return data["access"]


def exercise_sftp_access(base, library, first, second, ssh, run, admin, device):
    """Full-access and restricted keys authenticate against the same SFTP-capable sshd."""
    root = base / "books"
    gate = base / ".local/lib/doxa-remote/gate"
    admin("enable links", profileId=first["profileId"], exclusive=True)
    grants = {"first": first}
    for name, role in (("second", "guest"), ("friend", "friend"), ("manager", "manager"),
                       ("lost", "friend")):
        grant = dict(second if name == "second" else device(name), role=role, profileId=uid())
        blob = (base / f"{name}.pub").read_text().split()[1]
        approved = admin("assign", **grant, publicKey=blob, label=role, displayName=name,
                         confirmed=True, createProfile=True)
        assert approved["active"] and grant.items() <= approved.items()
        grants[name] = grant

    stat = packet("stat", library)
    caps = packet("capabilities", library)
    with contextlib.ExitStack() as stack:
        sessions = {name: stack.enter_context(master(ssh(name), base / f"mux-{name}"))
                    for name in grants}
        assert sftp_read(base, ssh("client"), library, first["profileId"]) == "gated"
        for name, session in sessions.items():
            identity = reply(run(session, caps))
            assert identity["active"] and grants[name].items() <= identity.items()
            sftp_read(base, ssh(name), library, first["profileId"], denied=True)

        lost = grants["lost"]
        assert not admin("revoke", grantId=lost["grantId"], fingerprint=lost["fingerprint"])["active"]
        reply(run(sessions["lost"], stat), False)
        assert run(ssh("lost"), stat).returncode == 255
        approval = dict(profileId=first["profileId"], expectedRevision=0,
                        handoffId=uid(), exclusive=True, confirmed=True,
                        rosterDigest=admin("roster")["rosterDigest"])
        assert admin("withdraw", **approval)["access"] == "fallback"
        for session in sessions.values():
            reply(run(session, stat), False)

        # Keep existing authenticated sessions open through a simulated uninstall.
        # Retain the old executable outside the installation tree for this test.
        saved = base / "withdrawn"
        gate.rename(saved)
        assert sftp_read(base, ssh("client"), library, first["profileId"]) == "fallback"
        for session in sessions.values():
            missing = run(session, stat)
            assert missing.returncode not in (0, 255) and not missing.stdout
            denied = run(session, struct.pack(">IBI", 5, 1, 3), "sftp", subsystem=True)
            assert denied.returncode not in (0, 255) and not denied.stdout

        shutil.copyfile(saved, gate)
        gate.chmod(0o700)
        for session in sessions.values():
            reply(run(session, stat), False)
        assert sftp_read(base, ssh("client"), library, first["profileId"]) == "fallback"

        # The administrator must explicitly approve resuming the verified roster.
        assert admin("reactivate", **approval)["access"] == "gated"
        for name, key in grants.items():
            if name == "lost":
                reply(run(sessions[name], stat), False)
                assert run(ssh(name), stat).returncode == 255
                continue
            identity = reply(run(ssh(name), caps))
            assert identity["active"] and key.items() <= identity.items()
            sftp_read(base, ssh(name), library, first["profileId"], denied=True)
        assert sftp_read(base, ssh("client"), library, first["profileId"]) == "gated"
    print("v4 loopback OpenSSH with SFTP: role restrictions, withdrawal and explicit reactivation OK")


def exercise(base, binary, *, scenario=None):
    linking = scenario is not None
    with_sftp = scenario is exercise_sftp_access
    assert str(base).isascii() and all(c.isalnum() or c in "/._-" for c in str(base))
    gate = base / ".local/lib/doxa-remote/gate"
    gate.parent.mkdir(parents=True)
    shutil.copyfile(binary, gate)
    gate.chmod(0o700)
    root = base / "books"
    root.mkdir()
    library, profile = book.library, uid()

    def admin(command, *, success=True, **args):
        fields = {"root": str(root)}
        if command in ("grant", "activate", "revoke", "roster", "change permission", "enable links", "recover", "assign",
                       "withdraw", "reactivate"):
            fields["expectedRootId"] = f"{root.stat().st_dev}-{root.stat().st_ino}"
        request = packet(command, library, args, **fields)
        if linking:
            return reply(run(ssh("client"), request, f"{gate} --admin"), success)
        return reply(sp.run([gate, "--admin"], input=request, capture_output=True, timeout=10), success)

    def device(name):
        sp.run(["ssh-keygen", "-q", "-t", "ecdsa", "-b", "256", "-N", "", "-f", base/name], check=True)
        fingerprint = sp.check_output(["ssh-keygen", "-lf", base/(name+".pub")], text=True).split()[1]
        return dict(profileId=profile, grantId=uid(), fingerprint=fingerprint)

    def entry(name, grant, path=gate):
        public = " ".join((base/(name+".pub")).read_text().split()[:2])
        line = (f'{path} --root {root} --profile {grant["profileId"]} '
                f'--grant {grant["grantId"]} --fingerprint {grant["fingerprint"]}')
        if "role" in grant: line += " --role " + grant["role"]
        return f'restrict,command="{line}" {public} doxa-device-{grant["grantId"]}\n'

    first, second = device("first"), device("second")
    with server(base, forced=None if linking else "internal-sftp",
                linking=linking, with_sftp=with_sftp) as config:
        authorized = base / ".ssh/authorized_keys"
        unrelated = authorized.read_text()
        known = base / "known"
        port = config["port"]
        known.write_text(f'[127.0.0.1]:{port} ' + (base/"host.pub").read_text())

        def ssh(name):
            return ["ssh", "-F", "/dev/null", "-T", "-p", str(port), "-i", base/name,
                    "-o", "IdentitiesOnly=yes", "-o", "BatchMode=yes", "-o", "IdentityAgent=none",
                    "-o", "StrictHostKeyChecking=yes", "-o", "GlobalKnownHostsFile=/dev/null",
                    "-o", f"UserKnownHostsFile={known}"]

        def run(client, request, command="false", subsystem=False):
            opts = ["-s"] if subsystem else []
            return sp.run(client + opts + ["127.0.0.1", command],
                          input=request, capture_output=True, timeout=10)

        one, two = ssh("first"), ssh("second")
        if linking:
            # Prove that pin mismatch prevents even bootstrap of this server.
            wrong = base / "wrong-pin"
            wrong.write_text(f'[127.0.0.1]:{port} ' + (base/"client.pub").read_text())
            client = ssh("client")
            client[-1] = f"UserKnownHostsFile={wrong}"
            request = packet("init", library, dict(profileId=profile), root=str(root))
            assert run(client, request, f"{gate} --admin").returncode == 255
            assert not (root / "library.json").exists()
            if not with_sftp:
                assert run(ssh("client"), b"", "sftp", subsystem=True).returncode != 0
        assert admin("init", profileId=profile)["revision"] == 0
        if not linking:
            assert sftp_read(base, ssh("client"), library, profile) == "personal"
        stat = packet("stat", library)
        caps = packet("capabilities", library)
        authorized.write_text(unrelated + entry("first", first))
        assert not admin("grant", **first)["active"]
        reply(run(one, stat), False)
        state = admin("activate", profileId=profile, expectedRevision=0, exclusive=True,
                      grantId=first["grantId"], fingerprint=first["fingerprint"])
        assert state["access"] == "gated"
        identity = reply(run(one, caps))
        assert first.items() <= identity.items() and identity["active"] and identity["libraryId"] == library
        if linking:
            original = authorized.read_bytes()
            scenario(base, library, first, second, ssh, run, admin, device)
            # The manually provisioned owner stays outside the managed block even
            # after roster revocation. The Full-access key must still authenticate.
            before, body, after = managed_parts(authorized)
            assert before == b"" and after == original
            assert first["grantId"].encode() not in body
            assert admin("roster")["entries"]
            return
        assert admin("grant", **second)["active"]
        both = unrelated + entry("first", first) + entry("second", second)
        authorized.write_text(both)
        assert reply(run(two, stat))["revision"] == 0
        assert sftp_read(base, ssh("client"), library, profile) == "gated"

        # Each new SSH authentication uses a single exact forced command.
        for mismatch in (dict(profileId=uid()), dict(grantId=uid()), dict(role="manager"),
                         dict(fingerprint=second["fingerprint"])):
            authorized.write_text(unrelated + entry("first", first | mismatch))
            reply(run(one, stat), False)
        authorized.write_text(both)
        for bad in (packet("stat", uid()), packet("stat", library, root=str(root)),
                    packet("stat", library, profileId=profile), packet("inspect", library),
                    packet("revoke", library, dict(grantId=second["grantId"], fingerprint=second["fingerprint"]))):
            reply(run(one, bad), False)

        marker = base / "forbidden"
        command = run(one, stat, f"touch {marker}")
        assert command.returncode == 1 and not marker.exists()
        sftp = run(one, struct.pack(">IBI", 5, 1, 3), "sftp", subsystem=True)
        assert sftp.returncode == 1 and sftp.stdout[4:5] != b"\x02", "unexpected SFTP subsystem"

        assert b"PTY allocation request failed" in run(one + ["-tt"], stat).stderr
        forward = run(one + ["-o", "ExitOnForwardFailure=yes", "-R", "0:127.0.0.1:1"], stat)
        assert forward.returncode != 0 and b"forwarding failed" in forward.stderr

        with master(one, base/"mux") as existing:
            assert reply(run(existing, stat))["revision"] == 0
            assert not admin("revoke", grantId=first["grantId"], fingerprint=first["fingerprint"])["active"]
            # Leave the original line in place to prove denial by the roster itself.
            assert authorized.read_text() == both
            reply(run(existing, stat), False)
            reply(run(one, stat), False)
            assert reply(run(two, stat))["revision"] == 0

        # A stale v3 forced command must not reopen a schema-4 root.
        public = " ".join((base/"second.pub").read_text().split()[:2])
        authorized.write_text(unrelated + f'restrict,command="{gate} --root {root}" {public} old-helper\n')
        reply(run(two, stat), False)
        authorized.write_text(both)

        # A different inode at the same path cannot silently inherit an old grant.
        retired = gate.with_name("withdrawn")
        gate.rename(retired)
        missing = run(two, stat)
        assert missing.returncode not in (0, 255) and not missing.stdout
        shutil.copyfile(binary, gate)
        gate.chmod(0o700)
        reply(run(two, stat), False)
        assert authorized.read_text() == both
        print("v4 loopback OpenSSH gate: activation, isolation, live-session revocation and withdrawal OK")


if __name__ == "__main__":
    assert __debug__ and len(sys.argv) == 2
    with tempfile.TemporaryDirectory(dir=Path.home(), prefix="doxa-gate-") as tmp:
        exercise(Path(tmp), Path(sys.argv[1]).resolve(strict=True))
    with tempfile.TemporaryDirectory(dir=Path.home(), prefix="doxa-link-") as tmp:
        exercise(Path(tmp), Path(sys.argv[1]).resolve(strict=True), scenario=exercise_links)
    with tempfile.TemporaryDirectory(dir=Path.home(), prefix="doxa-share-") as tmp:
        exercise(Path(tmp), Path(sys.argv[1]).resolve(strict=True), scenario=exercise_sharing)
    with tempfile.TemporaryDirectory(dir=Path.home(), prefix="doxa-sftp-") as tmp:
        exercise(Path(tmp), Path(sys.argv[1]).resolve(strict=True), scenario=exercise_sftp_access)
