"""Loopback-only real OpenSSH with a transient forced key. No host configuration."""
import getpass
import os
from pathlib import Path
import socket
import subprocess as sp
import tempfile
import time
import json
import struct

import test as t

def request(cmd, args=None, **kw):
    b = t.packet(cmd,args,**kw)
    q = json.loads(b[4:])
    q.pop("root")
    b = t.encode(q)
    return struct.pack(">I",len(b))+b

def main(base):
    binary = Path(t.exe[0]).resolve()
    assert binary.is_file() and str(binary).isascii()
    assert all(c.isalnum() or c in "/._-" for c in str(binary))
    t.setup(base/"library")
    t.call("commit",dict(scope=t.scope))
    guard=base/"unrelated"
    guard.write_bytes(b"untouched")
    for f in ("host","client"):
        sp.run(["ssh-keygen","-q","-t","ed25519","-f",base/f,"-N",""],check=True)
    with socket.socket() as s:
        s.bind(("127.0.0.1",0))
        port=s.getsockname()[1]
    pub=(base/"client.pub").read_text()
    (base/"authorized").write_text(f'command="{binary} --root {t.root} --read-only",restrict {pub}')
    (base/"known").write_text(f'[127.0.0.1]:{port} '+(base/"host.pub").read_text())
    (base/"config").write_text(f"""Port {port}
ListenAddress 127.0.0.1
HostKey {base}/host
AuthorizedKeysFile {base}/authorized
PidFile {base}/pid
AllowUsers {getpass.getuser()}
PasswordAuthentication no
KbdInteractiveAuthentication no
AuthenticationMethods publickey
LogLevel ERROR
Subsystem sftp internal-sftp
""")
    cmd=["ssh","-F","/dev/null","-p",str(port),"-i",str(base/"client"),"-o","IdentitiesOnly=yes",
         "-o","BatchMode=yes","-o","StrictHostKeyChecking=yes","-o",f"UserKnownHostsFile={base}/known"]
    with sp.Popen([os.environ["TEST_SSHD"],"-D","-e","-f",base/"config"]) as server:
        try:
            for _ in range(50):
                if server.poll() is not None:
                    raise RuntimeError("fixture exited")
                try:
                    with socket.create_connection(("127.0.0.1",port),.1):
                        break
                except OSError:
                    time.sleep(.05)
            def run(data,*opts,remote="alternate command"):
                return sp.run(cmd+list(opts)+["127.0.0.1",remote],input=data,capture_output=True,timeout=8)
            ok=run(request("stat"),remote=f"touch {base}/forbidden")
            assert ok.returncode==0 and json.loads(ok.stdout[4:])["result"]["revision"]==2,ok
            assert not (base/"forbidden").exists()
            for b in [request("init"),request("delete"),t.packet("stat",root=str(base))]:
                p=run(b)
                assert p.returncode!=0 and not json.loads(p.stdout[4:])["ok"]
            assert b"PTY allocation request failed" in run(request("stat"),"-tt").stderr
            p=run(b"","-o","ExitOnForwardFailure=yes","-R","0:127.0.0.1:1")
            assert p.returncode!=0 and b"forwarding failed" in p.stderr,p
            p=run(b"\0\0\0\5\1\0\0\0\3","-s",remote="sftp")
            assert p.returncode!=0 and b"BAD_JSON" in p.stdout,p
            assert guard.read_bytes()==b"untouched"
            print("loopback OpenSSH restrict + forced root OK")
        finally:
            server.terminate()
            server.wait(timeout=5)

with tempfile.TemporaryDirectory(dir=Path.home()) as d:
    main(Path(d))
