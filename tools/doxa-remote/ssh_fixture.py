"""Loopback OpenSSH fixtures. Never pass a user library, key or server."""
import base64
import contextlib
import getpass
import hashlib
import json
import os
from pathlib import Path
import socket
import subprocess as sp
import sys
import tempfile
import time

BEGIN = b"# BEGIN DOXA MANAGED KEYS v1 "
END = b"# END DOXA MANAGED KEYS v1 "


def managed_parts(path):
    """Validate the single managed block and return its byte-exact surroundings."""
    assert path.parent.stat().st_mode & 0o7777 == 0o700
    assert path.stat().st_mode & 0o7777 == 0o600
    contents = path.read_bytes()
    assert contents.count(BEGIN) == contents.count(END) == 1
    before, marked = contents.split(BEGIN)
    assert not before or before.endswith(b"\n")
    header, rest = marked.split(b"\n", 1)
    binding, digest = header.split(b" ")
    body, after = rest.split(END + binding + b"\n")
    assert not body or body.endswith(b"\n")
    import re
    signed = re.sub(rb'( --(grant|invite) ([a-f0-9-]+) --fingerprint [^"]+" ecdsa-sha2-nistp256 [A-Za-z0-9+/=]+)[^\n]*',
                    lambda m: m[1] + b" doxa-" + (b"device" if m[2] == b"grant" else b"invite") + b"-" + m[3], body)
    assert hashlib.sha256(signed).hexdigest().encode() == digest
    return before, body, after


@contextlib.contextmanager
def server(base, forced=None, *, linking=False, with_sftp=False):
    base = base.resolve(strict=True)
    if base == Path.home().resolve() or (base / ".ssh").exists():
        raise ValueError("Use an unused disposable fixture directory")
    ssh = Path.home()/".doxa-2a/ssh-test"
    env = dict(os.environ, LD_LIBRARY_PATH=f"{ssh}/usr/lib/x86_64-linux-gnu:{ssh}/lib/x86_64-linux-gnu")
    for name in ["host", "client"]:
        sp.run(["ssh-keygen", "-q", "-t", "rsa", "-b", "2048", "-m", "PEM", "-f", base/name, "-N", ""], check=True)
    fingerprint = sp.check_output(["ssh-keygen", "-lf", base/"host.pub"], text=True).split()[1]
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        port = s.getsockname()[1]
    line = 'restrict ' + (base/"client.pub").read_text()
    if forced:
        line = f'command="{forced}",' + line
    # A fresh disposable home is the sole key source, including the bootstrap credential.
    authorized = base / ".ssh/authorized_keys"
    authorized.parent.mkdir(mode=0o700)
    authorized.touch(mode=0o600, exist_ok=False)
    authorized.write_text(line)
    subsystem = f"Subsystem sftp internal-sftp -d {base}"
    if linking and not with_sftp:
        subsystem = ""
    user = getpass.getuser()
    (base/"config").write_text(f"""Port {port}
ListenAddress 127.0.0.1
HostKey {base}/host
AuthorizedKeysFile {authorized}
PidFile {base}/pid
AllowUsers {user}
PasswordAuthentication no
KbdInteractiveAuthentication no
AuthenticationMethods publickey
LogLevel ERROR
{subsystem}
""")
    with sp.Popen([os.environ.get("TEST_SSHD", ssh/"usr/sbin/sshd"),"-D","-e","-f",base/"config"],env=env) as proc:
        try:
            for _ in range(100):
                if proc.poll() is not None:
                    raise RuntimeError("fixture sshd exited")
                try:
                    with socket.create_connection(("127.0.0.1",port),.1):
                        break
                except OSError:
                    time.sleep(.05)
            else:
                raise TimeoutError("fixture sshd")
            yield dict(port=port, pin=fingerprint, account=user)
        finally:
            proc.terminate()
            proc.wait(timeout=5)

@contextlib.contextmanager
def sftp_server(base):
    sp.run(["ssh-keygen","-q","-t","rsa","-b","2048","-m","PEM","-f",base/"client","-N",""],check=True)
    classpath = Path("modules/cloud-library/build/stage4-classpath").read_text()
    java = "/usr/lib/jvm/java-21-openjdk-amd64/bin/java"
    with sp.Popen([java,"-Xmx192m","-Djava.net.preferIPv4Stack=true","-cp",classpath,"io.github.fpqc.doxa.cloudlibrary.v3.PixelSftpKt"],
                  cwd=base,stdin=sp.PIPE,stdout=sp.PIPE) as server:
        try:
            port,pin=server.stdout.readline().decode().split()
            yield dict(port=int(port),pin=pin,account="reader")
        finally:
            server.stdin.close()
            assert server.wait(timeout=10)==0

def pixel(base):
    import remote_fixture as book
    from pixel_store import enroll, seed

    sftp = "--sftp" in sys.argv
    damage = "--damage" in sys.argv
    cancel = "--cancel-verify" in sys.argv
    smoke = "--round-trip" in sys.argv
    writable = "--writable" in sys.argv
    assert not cancel or (sftp and not damage and not smoke)
    assert not damage or (writable and not smoke)
    payload = b"0123456789abcdef" * 1048576 if cancel else book.data
    gate, root, state, bundle = seed(base, "fixture", payload)
    if damage:
        (bundle / "record.json").unlink()

    def snapshot():
        return {str(f.relative_to(root)): book.sha(f.read_bytes()) if f.is_file() else None
                for f in root.rglob("*")}

    # Only the private SFTP test root or the helper's grant is exposed to the app.
    with (sftp_server(base) if sftp else server(base, "false", linking=True)) as cfg:
        if sftp:
            cfg.update(root="/fixture", profileId=state["profileId"])
            key = base / "client"
        else:
            cfg.update(enroll(base, gate, root, state, "manager" if writable else "friend"))
            key = base / "reader"
        before = snapshot()
        assert not sys.stdout.isatty() and sys.stdin.readline().strip() == "fixture"
        print(json.dumps(dict(cfg, library=book.library, key=base64.b64encode(key.read_bytes()).decode())), flush=True)
        if sys.stdin.readline().strip() != "finished":
            return
    if smoke or cancel or damage:
        assert snapshot() == before
    elif writable or sftp:
        remaining = [f.read_bytes() for f in (root / "objects").glob("*/content")]
        expected = [b"Stage four original"] + ([payload] if sftp else [])
        assert sorted(remaining) == sorted(expected)
        assert len(list((root / "lifecycle").glob("*/*.json"))) == (0 if sftp else 1)
    else:
        # A Friend can save shelf and reading data. Shared content must not change.
        def shared(snapshot):
            return {k: v for k, v in snapshot.items() if not k.startswith("profiles/")}
        assert shared(snapshot()) == shared(before)


if __name__ == "__main__":
    with tempfile.TemporaryDirectory(dir=Path.home(),prefix="doxa-test-") as tmp:
        base = Path(tmp)
        assert all(c.isalnum() or c in "/._-" for c in tmp)
        if sys.argv[1] == "host":
            sp.run(["ssh-keygen", "-q", "-t", "ecdsa", "-b", "256", "-m", "PEM",
                    "-f", base / "device", "-N", ""], check=True)
            with server(base) as cfg:
                print(json.dumps(dict(cfg,base=tmp)),flush=True)
                sys.stdin.readline()
        else:
            pixel(base)
