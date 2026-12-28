"""Loopback OpenSSH fixtures. Never pass a user library, key or server."""
import base64
import contextlib
import getpass
import json
import os
from pathlib import Path
import socket
import subprocess as sp
import sys
import tempfile
import time

@contextlib.contextmanager
def server(base, forced=None, *, linking=False, with_sftp=False):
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
    (base/"authorized").write_text(line)
    authorized = f"{base}/authorized"
    subsystem = f"Subsystem sftp internal-sftp -d {base}"
    if linking:
        # Simulate the separate admin-installed key source in the disposable account.
        managed = base / ".ssh/doxa_authorized_keys"
        managed.parent.mkdir(mode=0o700)
        managed.touch(mode=0o600, exist_ok=False)
        authorized += f" {managed}"
        if not with_sftp:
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
    with sp.Popen([ssh/"usr/sbin/sshd","-D","-e","-f",base/"config"],env=env) as proc:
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
    classpath = Path("cloud-library/build/stage4-classpath").read_text()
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
    import test as t
    binary = Path(t.exe[0]).resolve()
    assert binary.name == 'x86_64-unknown-linux-musl'
    helper = base/'helper'
    helper.write_bytes(binary.read_bytes())
    helper.chmod(0o700)
    t.exe = [str(helper)]
    t.record = t.encode(dict(json.loads(t.record), format="EPUB", originalFilename="fixture.epub"))
    if "--cancel-verify" in sys.argv:
        assert "--sftp" in sys.argv and "--writable" not in sys.argv and "--damage" not in sys.argv
        t.data=b"0123456789abcdef" * 1048576
        t.h=t.sha(t.data)
        t.record=t.encode(dict(json.loads(t.record),sha256=t.h,length=len(t.data)))
        t.scope.update(sha256=t.h,length=len(t.data))
    t.scope["recordDigest"] = t.sha(t.record)
    sftp = "--sftp" in sys.argv
    volume = base/"volume"
    volume.mkdir()
    t.setup(volume/"fixture")
    t.call("commit",dict(scope=t.scope))
    if "--damage" in sys.argv:
        assert "--writable" in sys.argv
        (t.live().parent/"record.json").unlink()
        (t.root/"operations"/t.op/"receipt.json").unlink()
    def snapshot():
        return {str(f.relative_to(t.root)): t.sha(f.read_bytes()) if f.is_file() else None for f in t.root.rglob("*")}
    before = snapshot()
    writable = "--writable" in sys.argv
    command = f"{helper} --root {t.root}" + ("" if writable else " --read-only")
    with (sftp_server(base) if sftp else server(base, command)) as cfg:
        # Pipe to the queued harness only. Never send credentials to a terminal or log.
        assert not sys.stdout.isatty() and sys.stdin.readline().strip() == "fixture"
        print(json.dumps(dict(cfg,library=t.library,key=base64.b64encode((base/"client").read_bytes()).decode())),flush=True)
        if sys.stdin.readline().strip() != "finished":
            return
    if "--damage" in sys.argv:
        assert t.live().read_bytes()==t.data and not (t.live().parent/"record.json").exists()
        copies=list((t.root/"objects").glob(t.h+".*/content"))
        assert len(copies)==2 and all(f.read_bytes()==t.data for f in copies)
        assert len(list((t.root/"lifecycle"/t.h).glob("*.json")))==1
    elif writable:
        assert not t.live().exists()
        assert len(list((t.root/"lifecycle"/t.h).glob("*.json"))) == 1
        copies = list((t.root/"objects").glob("*/content"))
        assert len(copies)==1 and copies[0].read_bytes()==b"Stage four original"
    else:
        assert snapshot() == before

if __name__ == "__main__":
    with tempfile.TemporaryDirectory(dir=Path.home(),prefix="doxa-test-") as tmp:
        base = Path(tmp)
        assert all(c.isalnum() or c in "/._-" for c in tmp)
        if sys.argv[1] == "host":
            with server(base) as cfg:
                print(json.dumps(dict(cfg,base=tmp)),flush=True)
                sys.stdin.readline()
        else:
            pixel(base)
