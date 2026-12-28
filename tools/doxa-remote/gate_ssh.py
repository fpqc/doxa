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


def exercise(base, binary):
    assert str(base).isascii() and all(c.isalnum() or c in "/._-" for c in str(base))
    gate = base / ".local/lib/doxa-remote/gate"
    gate.parent.mkdir(parents=True)
    shutil.copyfile(binary, gate)
    gate.chmod(0o700)
    root = base / "books"
    root.mkdir()
    library, profile = uid(), uid()

    def admin(command, **args):
        fields = {"root": str(root)}
        if command in ("grant", "activate", "revoke"):
            fields["expectedRootId"] = f"{root.stat().st_dev}-{root.stat().st_ino}"
        request = packet(command, library, args, **fields)
        return reply(sp.run([gate, "--admin"], input=request, capture_output=True, timeout=10))

    def device(name):
        sp.run(["ssh-keygen", "-q", "-t", "ecdsa", "-b", "256", "-N", "", "-f", base/name], check=True)
        fingerprint = sp.check_output(["ssh-keygen", "-lf", base/(name+".pub")], text=True).split()[1]
        return dict(profileId=profile, role="owner", grantId=uid(), fingerprint=fingerprint)

    def entry(name, grant, path=gate):
        public = " ".join((base/(name+".pub")).read_text().split()[:2])
        line = (f'{path} --root {root} --profile {grant["profileId"]} --role {grant["role"]} '
                f'--grant {grant["grantId"]} --fingerprint {grant["fingerprint"]}')
        return f'restrict,command="{line}" {public} doxa-device-{grant["grantId"]}\n'

    assert admin("init", profileId=profile)["revision"] == 0
    first, second = device("first"), device("second")
    with server(base, forced="internal-sftp") as config:
        authorized = base / "authorized"
        unrelated = authorized.read_text()
        known = base / "known"
        port = config["port"]
        known.write_text(f'[127.0.0.1]:{port} ' + (base/"host.pub").read_text())

        def ssh(name):
            return ["ssh", "-F", "/dev/null", "-T", "-p", str(port), "-i", base/name,
                    "-o", "IdentitiesOnly=yes", "-o", "BatchMode=yes", "-o", "IdentityAgent=none",
                    "-o", "StrictHostKeyChecking=yes", "-o", f"UserKnownHostsFile={known}"]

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
