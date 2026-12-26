"""Run the existing deterministic fault barriers through real SSH exec channels."""
import os
from pathlib import Path
import signal
import subprocess as sp
import sys
import tempfile
import time

from ssh_fixture import server

def child(helper):
    # Only this test process owns the stopped child. Never kill by name.
    index,mode = os.environ["SSH_ORIGINAL_COMMAND"].split()
    assert index.isdecimal() and mode in ("kill","hup","pipe")
    with sp.Popen([helper],stdin=sys.stdin.buffer,stdout=sp.PIPE,
                  env={**os.environ,"DOXA_STOP":index}) as p:
        try:
            assert os.WIFSTOPPED(os.waitpid(p.pid,os.WUNTRACED)[1])
            if mode=="kill":
                p.kill()
            else:
                if mode=="pipe":
                    p.stdout.close()
                    p.send_signal(signal.SIGPIPE)
                else:
                    p.send_signal(signal.SIGHUP)
                p.send_signal(signal.SIGCONT)
            p.wait(timeout=8)
            if mode=="kill":
                assert p.returncode==-signal.SIGKILL
        finally:
            if p.poll() is None:
                p.kill()
    print("interrupted",index,mode)

def matrix(base):
    import test as t
    import events_test as events
    helper = Path(t.exe[0]).resolve()
    script = Path(__file__).resolve()
    assert all(c.isalnum() or c in "/._-" for c in str(script)+str(helper))
    with server(base,f"/usr/bin/python3 -B {script} child {helper}") as cfg:
        port = cfg["port"]
        known = base/"known"
        known.write_text(f"[127.0.0.1]:{port} "+(base/"host.pub").read_text())
        ssh = ["ssh","-F","/dev/null","-o","BatchMode=yes","-o","IdentitiesOnly=yes",
               "-o","StrictHostKeyChecking=yes","-o",f"UserKnownHostsFile={known}",
               "-i",str(base/"client"),"-p",str(port),"-S",str(base/"control")]
        default = t.interrupt
        counts = {}
        def interrupt(packet,index,mode):
            if mode in ("busy","swap"):
                return default(packet,index,mode)
            out=sp.check_output(ssh+["127.0.0.1",f"{index} {mode}"],input=packet,timeout=20)
            assert out.decode().strip()==f"interrupted {index} {mode}"
            counts[mode]=counts.get(mode,0)+1
        with sp.Popen(ssh+["-M","-N","127.0.0.1"]) as master:
            try:
                for _ in range(100):
                    if (base/"control").exists():
                        break
                    time.sleep(.05)
                assert (base/"control").exists()
                t.interrupt=interrupt
                (base/"outside").write_bytes(b"secret")
                t.stage_barriers(base)
                t.barriers(base)
                events.faults(base)
                events.recovery_faults(base)
                print("SSH exec barriers",counts)
            finally:
                master.terminate()
                master.wait(timeout=8)

if __name__=="__main__":
    if sys.argv[1]=="child":
        child(sys.argv[2])
    else:
        with tempfile.TemporaryDirectory(dir=Path.home(),prefix="doxa-stop-") as tmp:
            matrix(Path(tmp))
