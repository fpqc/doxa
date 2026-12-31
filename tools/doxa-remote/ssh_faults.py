"""Run v4 publication barriers through loopback OpenSSH with a fault-test binary only."""
import os
from pathlib import Path
import shlex
import signal
import subprocess as sp
import sys
import tempfile
import time

from gate_publish_test import Upload, verify
from link_test import Fixture, public
from ssh_fixture import server


def child(launcher):
    # The disposable server supplies the exact grant. The client only selects a test barrier.
    index, mode = os.environ["SSH_ORIGINAL_COMMAND"].split()
    assert index.isdecimal() and mode in ("kill", "hup", "pipe")
    env = dict(os.environ, DOXA_STOP=index, SSH_ORIGINAL_COMMAND="false")
    with sp.Popen(launcher, stdin=sys.stdin.buffer, stdout=sp.PIPE, env=env) as p:
        try:
            deadline = time.monotonic() + 8
            while True:
                pid, status = os.waitpid(p.pid, os.WNOHANG | os.WUNTRACED)
                if pid:
                    assert os.WIFSTOPPED(status) and os.WSTOPSIG(status) == signal.SIGSTOP
                    break
                assert time.monotonic() < deadline
                time.sleep(.005)
            if mode == "kill":
                p.kill()
            else:
                if mode == "pipe":
                    p.stdout.close()
                    p.send_signal(signal.SIGPIPE)
                else:
                    p.send_signal(signal.SIGHUP)
                p.send_signal(signal.SIGCONT)
            p.wait(timeout=8)
            assert p.returncode == {"kill": -signal.SIGKILL, "pipe": 1, "hup": 0}[mode]
        finally:
            if p.poll() is None:
                p.kill()
    print("interrupted", index, mode)


def interrupt(f, packet, index, mode):
    home = f.base / "server"
    home.mkdir()
    script = Path(__file__).resolve()
    launcher = ["/usr/bin/python3", "-B", str(script), "child", str(f.gate), *f.issuer]
    command = shlex.join(launcher)
    assert '"' not in command and "\n" not in command
    with server(home, command) as cfg:
        port = cfg["port"]
        known = home / "known"
        known.write_text(f"[127.0.0.1]:{port} " + (home / "host.pub").read_text())
        ssh = ["ssh", "-F", "/dev/null", "-o", "BatchMode=yes", "-o", "IdentitiesOnly=yes",
               "-o", "StrictHostKeyChecking=yes", "-o", f"UserKnownHostsFile={known}",
               "-i", str(home / "client"), "-p", str(port), "127.0.0.1", f"{index} {mode}"]
        out = sp.check_output(ssh, input=packet, timeout=25)
        assert out.decode().strip() == f"interrupted {index} {mode}"


def matrix(base):
    keys = [public(base, str(i)) for i in range(2)]

    def upload(name):
        return Upload(Fixture(base / name, Path(sys.argv[1]).resolve(), keys))

    reference = upload("reference")
    stage = reference.trace("stage")
    u = upload("partial")
    interrupt(u.f, u.request("stage"), stage.index("write"), "kill")
    verify(u.f, False)
    retry = Upload(u.f)
    retry.prepare()
    retry.send("commit")
    retry.check("complete")

    reference = upload("commit")
    reference.prepare()
    points = reference.trace("commit")
    for point, mode in (("marked-dirty", "kill"), ("receipt", "kill"),
                        ("marked-dirty", "hup"), ("receipt", "pipe")):
        u = upload(f"{point}-{mode}")
        u.prepare()
        interrupt(u.f, u.request("commit"), points.index(point), mode)
        if mode == "kill":
            aborted = point == "marked-dirty"
            assert u.send("status")["state"] == ("indeterminate" if aborted else "published")
            receipt = u.send("commit", finalizeOnly=True)
            assert receipt == u.send("status")
            assert receipt["state"] == ("aborted" if aborted else "complete")
            verify(u.f, not aborted)
        else:
            u.check("complete")
    print("OpenSSH gate: partial stage, two commit kills, SIGHUP and SIGPIPE OK")


if __name__ == "__main__":
    assert __debug__
    if sys.argv[1] == "child":
        child(sys.argv[2:])
    else:
        assert len(sys.argv) == 2
        with tempfile.TemporaryDirectory(dir=Path.home(), prefix="doxa-stop-") as tmp:
            matrix(Path(tmp))
