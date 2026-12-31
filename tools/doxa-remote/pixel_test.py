"""Run from the Windows mirror with normal Libre Debug installed and matching instrumentation in build/stage4/test.apk or preinstalled with --installed."""
import base64
import json
import os
from pathlib import Path
import shlex
import socket
import subprocess as sp
import sys
import time

def run():
    root = Path(__file__).resolve().parents[2]
    queue = root.parent/"local-tools/adb_session.py"
    cmd = ("cd ~/src/doxa && exec python3 -B tools/doxa-remote/ssh_fixture.py "
           "app/build/generated/doxaRemote/assets/doxa-remote/x86_64-unknown-linux-musl")
    if "--round-trip" in sys.argv:
        assert not {"--cancel-verify", "--damage", "--lost-wifi", "--auto"}.intersection(sys.argv)
        cmd += " --round-trip"
    if "--writable" in sys.argv:
        cmd += " --writable"
    if "--sftp" in sys.argv:
        cmd += " --sftp"
    if "--cancel-verify" in sys.argv:
        cmd += " --cancel-verify"
    if "--damage" in sys.argv:
        assert "--writable" in sys.argv
        cmd += " --damage"
    with sp.Popen(["wsl.exe","-d","Ubuntu-Calibre","--","bash","-c",cmd],
                  stdout=sp.PIPE,stdin=sp.PIPE) as proc:
        try:
            proc.stdin.write(b"fixture\n")
            proc.stdin.flush()
            config = proc.stdout.readline()
            cfg = json.loads(config)
            # Plain SFTP has write capability even in the no-mutation verification drill.
            cfg["writable"] = "--writable" in sys.argv or "--sftp" in sys.argv
            cfg["sftp"] = "--sftp" in sys.argv
            cfg["roundTrip"] = "--round-trip" in sys.argv
            cfg["installed"] = "--installed" in sys.argv
            cfg["cancel"] = "--cancel-verify" in sys.argv
            cfg["damage"] = "--damage" in sys.argv
            cfg["lostWifi"] = "--lost-wifi" in sys.argv
            cfg["auto"] = "--auto" in sys.argv
            port = str(cfg["port"])
            # WSL localhost forwarding can appear just after the guest starts listening.
            for attempt in range(30):
                try:
                    with socket.create_connection(("127.0.0.1",int(port)),1):
                        break
                except OSError:
                    if attempt == 29:
                        raise
                    time.sleep(.3)
            sp.run([sys.executable,queue,"--reverse-port",port,"run","remote-stage4",__file__],
                   env=dict(os.environ,DOXA_TEST_SESSION=json.dumps(cfg)),check=True)
            proc.stdin.write(b"finished\n")
        finally:
            proc.stdin.close()
            if proc.wait(timeout=12):
                raise RuntimeError("fixture failed or store changed")

def test(phone):
    cfg = json.loads(os.environ.pop("DOXA_TEST_SESSION"))
    def sh(cmd,**opts):
        return phone.shell(cmd,**opts).decode().strip()
    app = "io.github.fpqc.doxa.libre.debug"
    assert "UserInfo{11:Test:" in sh("pm list users") and sh("am get-current-user")=="11"
    focus = sh("dumpsys window | grep mCurrentFocus")
    signed = "io.github.fpqc.doxa.libre"
    restore = "u11 " + signed + "/" in focus
    assert "u11 com.google.android.apps.nexuslauncher/" in focus or restore, focus
    packages = sh("pm list packages --user 11").splitlines()
    assert "package:"+app in packages
    assert ("package:"+app+".test" in packages) == cfg["installed"]
    phone.ready()
    token = None
    installed = []
    try:
        if not cfg["installed"]:
            name, package = "test", app + ".test"
            data = (Path(__file__).resolve().parents[2]/"build"/"stage4"/(name+".apk")).read_bytes()
            result = sh(f"pm install -t --user 11 -S {len(data)}",data=data,timeout=240)
            assert "Success" in result,result
            installed.append(package)
        import uuid
        token = uuid.uuid4().hex
        sh(f"run-as {app} --user 11 sh -c 'umask 077; mkdir -p cache; cat >cache/stage4-{token}.key'",
           data=base64.b64decode(cfg["key"]))
        options = {k: str(cfg[k]).lower() for k in ("cancel", "lostWifi", "damage", "auto", "sftp", "writable", "roundTrip")}
        options.update({k: cfg[k] for k in ("library", "pin", "account", "root", "profileId")})
        if not cfg["sftp"]:
            options.update({k: cfg[k] for k in ("grantId", "role", "rootId")})
        options.update(token=token, fixturePort=cfg["port"])
        args = " ".join(f"-e {k} {shlex.quote(str(v))}" for k,v in options.items())
        suite = "io.github.fpqc.doxa.CloudStageFourTest"
        result = sh(f"am instrument --user 11 -w {args} -e class {suite}#transferSheet,{suite}#libraryDetails "
                    f"{app}.test/androidx.test.runner.AndroidJUnitRunner",timeout=240)
        print(result[:1800])
        assert "OK (2 tests)" in result
    finally:
        if token:
            sh(f"run-as {app} --user 11 rm -f cache/stage4-{token}.key")
        for package in reversed(installed):
            assert "Success" in sh(f"pm uninstall --user 11 {package}")
        if restore:
            sh(f"am start --user 11 -W -n {signed}/io.github.fpqc.doxa.MainActivity")
        else:
            sh("input keyevent HOME")
        assert sh("am get-current-user")=="11" and "package:"+app in sh("pm list packages --user 11").splitlines()

if __name__=="__main__":
    if "phone" in globals():
        test(phone)
    else:
        run()
