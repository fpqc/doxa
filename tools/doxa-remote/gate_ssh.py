"""Exercise a disposable schema-4 gate through real loopback sshd. No host configuration."""
import contextlib
import hashlib
import json
from pathlib import Path
import shutil
import struct
import subprocess as sp
import sys
import tempfile
import time
import uuid

from ssh_fixture import server


def uid():
    return str(uuid.uuid4())


def packet(command, library, args=None, **fields):
    data = json.dumps(dict(protocol="1.0", requestId=uid(), command=command,
                           libraryId=library, args=args or {}, **fields),
                      sort_keys=True, separators=(",", ":")).encode()
    return struct.pack(">I", len(data)) + data


def reply(process, success=True):
    assert process.returncode == (0 if success else 1), (process.returncode, process.stderr)
    data = process.stdout
    assert len(data) >= 4 and len(data) == 4 + int.from_bytes(data[:4], "big"), data[:256]
    message = json.loads(data[4:])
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
    managed = base / ".ssh/doxa_authorized_keys"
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
        assert receipt["role"] == "owner" and receipt["libraryId"] == library
        assert receipt["temporaryFingerprint"] == temporary["fingerprint"]
        assert managed.read_text().count(public(name)) == 1
        return invitation, ssh(name)

    def claim(invitation, grant=second, name="second"):
        return dict(invitationId=invitation, grantId=grant["grantId"], publicKey=public(name), label="Tablet")

    def confirmation(invitation, grant=second):
        return dict(invitationId=invitation, grantId=grant["grantId"],
                    fingerprint=grant["fingerprint"], confirmed=True)

    def canonical(value):
        return json.dumps(value, sort_keys=True, separators=(",", ":")).encode()

    def sha(data):
        return hashlib.sha256(data).hexdigest()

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
        assert result.returncode == 0
        boundary = 4 + int.from_bytes(result.stdout[:4], "big")
        assert json.loads(result.stdout[4:boundary])["result"] == dict(length=len(data), sha256=sha(data))
        assert result.stdout[boundary:] == data

    same_profile(issuer, first)
    # Only Full-access may opt this dedicated account into delegated enrollment.
    opt_in = dict(profileId=profile, exclusive=True)
    command(issuer, "enable links", **opt_in, success=False)
    admin("enable links", profileId=profile, exclusive=False, success=False)
    assert admin("enable links", **opt_in)["profileId"] == profile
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
    assert managed.read_text().count(public("second")) == 1 and "Tablet" not in managed.read_text()
    same_profile(candidate, second)
    command(candidate, "roster", success=False)

    # Key removal alone cannot stop requests on an authenticated SSH connection.
    third = device("third")
    token, temporary = issue("cancel")
    with master(temporary, base/"mux-cancel") as existing:
        assert command(issuer, "cancel", invitationId=token)["state"] == "cancelled"
        assert public("cancel") not in managed.read_text()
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


def exercise(base, binary, *, linking=False):
    assert str(base).isascii() and all(c.isalnum() or c in "/._-" for c in str(base))
    gate = base / ".local/lib/doxa-remote/gate"
    gate.parent.mkdir(parents=True)
    shutil.copyfile(binary, gate)
    gate.chmod(0o700)
    root = base / "books"
    root.mkdir()
    library, profile = uid(), uid()

    def admin(command, *, success=True, **args):
        fields = {"root": str(root)}
        if command in ("grant", "activate", "revoke", "roster", "enable links", "recover"):
            fields["expectedRootId"] = f"{root.stat().st_dev}-{root.stat().st_ino}"
        request = packet(command, library, args, **fields)
        if linking:
            return reply(run(ssh("client"), request, f"{gate} --admin"), success)
        return reply(sp.run([gate, "--admin"], input=request, capture_output=True, timeout=10), success)

    def device(name):
        sp.run(["ssh-keygen", "-q", "-t", "ecdsa", "-b", "256", "-N", "", "-f", base/name], check=True)
        fingerprint = sp.check_output(["ssh-keygen", "-lf", base/(name+".pub")], text=True).split()[1]
        return dict(profileId=profile, role="owner", grantId=uid(), fingerprint=fingerprint)

    def entry(name, grant, path=gate):
        public = " ".join((base/(name+".pub")).read_text().split()[:2])
        line = (f'{path} --root {root} --profile {grant["profileId"]} --role {grant["role"]} '
                f'--grant {grant["grantId"]} --fingerprint {grant["fingerprint"]}')
        return f'restrict,command="{line}" {public} doxa-device-{grant["grantId"]}\n'

    first, second = device("first"), device("second")
    with server(base, forced=None if linking else "internal-sftp", linking=linking) as config:
        authorized = base / "authorized"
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

        def unrestricted_read(name):
            # The administrative fixture key still has direct access. A grant
            # revocation cannot fence an unrelated unrestricted SSH identity.
            target = base / name
            flags = ssh("client")[3:]
            assert flags[:2] == ["-T", "-p"]
            result = sp.run(["sftp", "-F", "/dev/null", "-b", "-", "-P", *flags[2:], "127.0.0.1"],
                            input=f"get {root}/library.json {target}\n".encode(),
                            capture_output=True, timeout=10)
            assert result.returncode == 0, result.stderr
            data = json.loads(target.read_bytes())
            assert data["libraryId"] == library and data["ownerProfileId"] == profile
            return data["access"]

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
            assert run(ssh("client"), b"", "sftp", subsystem=True).returncode != 0
        assert admin("init", profileId=profile)["revision"] == 0
        if not linking:
            assert unrestricted_read("before") == "personal"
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
            exercise_links(base, library, first, second, ssh, run, admin, device)
            assert authorized.read_bytes() == original
            print("v4 loopback OpenSSH without SFTP: device linking and recovery OK")
            return
        assert admin("grant", **second)["active"]
        both = unrelated + entry("first", first) + entry("second", second)
        authorized.write_text(both)
        assert reply(run(two, stat))["revision"] == 0
        assert unrestricted_read("after") == "gated"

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
        exercise(Path(tmp), Path(sys.argv[1]).resolve(strict=True), linking=True)
