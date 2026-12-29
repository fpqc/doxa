"""Run only via local-tools/adb_session.py."""
import argparse
from pathlib import Path
import time
import base64, csv, hashlib, zlib

p = argparse.ArgumentParser()
p.add_argument("mode", choices=["pager", "rect", "view", "fixed", "driven", "strip", "solid", "commit", "sub", "retained", "sheet", "burst","resident","clockview"])
p.add_argument("--proof", action="store_true")
p.add_argument("--stamp", action="store_true")
p.add_argument("--framework", choices=["original","stable"], help="use a retained Debug APK in build/framework")
p.add_argument("--window", type=int, choices=[0,1,5], default=1)
p.add_argument("--stage", choices=["off","paired","reverse"], default="off")
p.add_argument("--paired-touch", action="store_true")
p.add_argument("--jumps-first",action="store_true")
p.add_argument("--check-sheet", action="store_true")
p.add_argument("--stress", action="store_true")
p.add_argument("--pipeline",choices=["off","forward","reverse","target","invert"],default="off")
p.add_argument("--lean", action="store_true", help="system trace without per-event atrace markers")
p.add_argument("--hints", choices=["baseline","down","up","both"])
p.add_argument("--stationary", choices=["normal","skip","down","up"], default="normal")
p.add_argument("--held", action="store_true", help="use the fixed-duration foreground tap client")
p.add_argument("--perfetto", action="store_true")
p.add_argument("--inject", action="store_true", help="inject edge taps and sample frames between turns")
p.add_argument("--visual", action="store_true", help="slow strip and sample moving and settled screens")
p.add_argument("--predict", action="store_true")
p.add_argument("--frames", action="store_true", help="retain frames throughout a timer batch")
p.add_argument("--install", action="store_true")
p.add_argument("--tap", action="store_true")
p.add_argument("--curve", choices=["default","linear","threshold","compose"], default="default")
p.add_argument("--probe", choices=["full","noObserver","clock","bare"], default="full")
p.add_argument("--release", action="store_true")
p.add_argument("--reader-pins", action="store_true", help="use the WSL Release with Doxa SDK and Compose pins")
p.add_argument("--trace", action="store_true")
p.add_argument("--direct", action="store_true")
p.add_argument("--neighbor", choices=["off","stock","ready","paired"], default="off")
for key, default in dict(count=6, ms=700, cadence=1500, idle=1600).items():
    p.add_argument("--" + key, default=default, type=int)
a = p.parse_args()
viewport=a.mode in ("resident","clockview")
ceiling=(viewport or a.mode=="view") and a.ms in (0,400) and a.count==12 and a.release and a.lean and not a.inject and not a.tap
if viewport:
    assert ceiling or (a.proof and a.mode=="resident" and a.count==4 and a.ms==400 and a.inject and a.frames and not a.perfetto)
if a.proof: assert a.mode=="resident" and not ceiling
if a.stamp: assert a.mode=="resident" and ceiling
if a.stationary!="normal":
    assert a.held and a.ms==400 and a.mode in ("view","pager","fixed")
    assert (a.mode=="view") == (a.stationary=="skip")
assert not a.held or (a.hints and a.count==12)
if a.hints:
    assert a.mode in ("pager","view","fixed","retained") and a.ms in (0,400) and a.inject and a.lean and a.perfetto and a.release
    if a.mode in ("view","fixed"): assert a.ms==400 and a.hints=="baseline"
    assert not a.ms or (a.held and a.hints in ("baseline","both") and not a.predict)
    assert not a.paired_touch and a.window==1 and a.count in (6,12)
lab = a.ms in (0,400) or (a.visual and a.mode in ("commit","retained"))
target = a.pipeline in ("target","invert")
assert not a.check_sheet or (target and a.mode=="sheet" and not a.perfetto)
assert a.mode!="sheet" or target
assert not a.jumps_first or a.mode=="burst"
assert a.mode!="burst" or (not a.ms and a.lean and a.release and not a.inject and a.count in (10,12) and a.perfetto)
assert a.pipeline=="off" or ((a.mode=="retained" or (target and a.mode=="sheet")) and a.ms==0 and a.inject and a.count==(4 if a.check_sheet else 18) and a.lean and a.release and not a.stress and not a.visual)
assert not a.stress or (a.mode=="retained" and a.frames and not a.inject and not a.perfetto and a.ms==400)
assert a.mode!="retained" or lab or a.visual
assert a.stage=="off" or (not a.ms and not a.inject and a.mode in ("pager","sub") and a.count==12 and not a.framework and a.window==1)
assert not a.paired_touch or (a.mode=="pager" and not a.ms and a.inject and a.count==12)
assert not a.perfetto or (lab and (ceiling or a.count<=6 or a.hints or a.mode=="burst" or a.pipeline!="off" or a.paired_touch or a.stage!="off") and a.frames and (a.inject or not a.ms or a.lean))
assert not lab or a.frames or a.visual
assert not lab or (a.probe=="bare" and not a.direct and a.neighbor=="off")
assert a.mode!="sub" or a.stage!="off"
assert a.ms or viewport or a.mode in ("solid","view","pager","commit","strip","sub","retained","sheet","burst")
assert a.mode!="commit" or (lab and a.window>0)
assert not (a.ms==400 and not (viewport or ceiling) and a.mode not in ("strip","pager","commit","retained") and not (a.mode in ("view","fixed") and a.held))
assert a.mode!="solid" or not a.ms
assert a.curve!="compose" or a.mode=="solid"
assert a.mode != "strip" or a.predict
assert not a.inject or (a.frames and not a.tap)
assert not a.visual or (a.mode in ("strip","commit","retained") and not a.inject and not a.frames and a.ms==5000 and a.count==2 and not a.tap)

assert not a.predict or (a.mode in ("fixed","pager","strip") and a.probe=="bare" and not a.direct and a.curve=="default")
assert not a.frames or (not a.tap and not a.trace and a.count<=24 and a.ms in (0,400,700) and a.idle==1600 and a.cadence==1500)
assert a.neighbor=="off" or (a.mode=="pager" and not a.tap and a.idle>=500 and a.cadence>=a.ms+500)
assert a.mode in ("pager","solid") or (a.curve == "default" and not a.trace)
assert not a.direct or (a.mode == "pager" and a.curve == "default" and not a.tap)
assert 1 <= a.count <= 60 and a.ms >= 0 and a.idle >= 0 and a.cadence > a.ms
base = Path(__file__).resolve().parent / "build"
out = base / str(phone.q.id)
out.mkdir()
def sh(cmd):
    return phone.shell(cmd).decode().strip()

def focus():
    return sh("dumpsys window | grep -m 1 mCurrentFocus")

def conditions():
    return sh('dumpsys thermalservice | grep "Thermal Status"; dumpsys display | grep -m 1 mActiveSfDisplayMode; settings get global animator_duration_scale')

assert "UserInfo{11:Test:" in sh("pm list users") and sh("am get-current-user") == "11"
assert "mWakefulness=Awake" in sh("dumpsys power | grep mWakefulness=")
assert "showing=true" not in sh("dumpsys window policy | grep showing=")
before = focus()
assert any(f"u11 {pkg}/" in before for pkg in ("com.google.android.apps.nexuslauncher", "com.android.chrome")), before
print(before, out, flush=True)
variant = "release" if a.release else "debug"
if a.reader_pins:
    assert a.release and not a.framework
    apk = base/"reader-pins/turnlab-release.apk"
elif a.framework:
    assert not a.release
    apk = base/"framework"/(a.framework+".apk")
else:
    apk, = (base / "outputs/apk" / variant).glob("*.apk")
if a.install:
    data = apk.read_bytes()
    assert b"Success" in phone.shell(f"pm install -r -t --user 11 -S {len(data)}", data=data, timeout=240)
path = sh("pm path --user 11 lab.turn").removeprefix("package:")
sha = hashlib.sha256(apk.read_bytes()).hexdigest()
assert path.startswith("/data/app/") and sh(f"sha256sum {path}").split()[0] == sha
args = " ".join(f"--ei {k} {vars(a)[k]}" for k in ("count","ms","cadence","idle"))
args += f" --es curve {a.curve} --es probe {a.probe} --ez trace {str(a.trace or (a.perfetto and not a.lean)).lower()} --ez export {str(a.release).lower()}"
args += f" --es pipeline {a.pipeline} --ez lean {str(a.lean).lower()} --ez stress {str(a.stress).lower()} --es stage {a.stage}"
args += f" --ez jumpsFirst {str(a.jumps_first).lower()} --ez pairedTouch {str(a.paired_touch).lower()}"
args += f" --ez lab {str(lab).lower()} --ei windowPages {a.window}"
args += f" --ez direct {str(a.direct).lower()}"
if a.proof: args += " --ez proof true"
if a.stamp: args += " --ez stamp true"
if a.hints:
    args += f" --es stationary {a.stationary}"
    args += f" --ei hints {dict(baseline=0,down=1,up=2,both=3)[a.hints]}"
args += f" --es neighbor {a.neighbor} --ez predict {str(a.predict).lower()}"
settings = "settings --user 11 "
hold = a.neighbor != "off" or a.frames or lab
if hold:
    old = sh(settings+"get system min_refresh_rate")
    assert old == "null" or old.replace(".", "", 1).isdigit()
try:
    if hold:
        sh(settings+"put system min_refresh_rate 120.0")
    launch = sh(f"am start -W --user 11 -n lab.turn/.Main --es mode {a.mode} --ez auto {str(not (a.tap or a.inject or a.visual)).lower()} {args}")
    (out/"launch.txt").write_text(launch)
    time.sleep(.4)
    assert "u11 lab.turn/" in focus(), focus()
    pid = sh("pidof lab.turn")
    info = conditions()
    print(info[:300], flush=True)
    assert "width=1008, height=2244" in info and "Thermal Status: 0" in info and "vsyncRate=120." in info and pid.isdigit()
    phone.ready()
    if a.proof:
        time.sleep(2)
        (out/"initial.png").write_bytes(phone.screenshot())
        for i in range(a.count+2):
            assert "u11 lab.turn/" in focus()
            sh("input tap 930 1100")
            (out/f"moving{i}.png").write_bytes(phone.screenshot())
            time.sleep(.65)
            (out/f"leaf{i}.png").write_bytes(phone.screenshot())
    elif a.check_sheet:
        time.sleep(1.5)
        for i in range(a.count+2):
            assert "u11 lab.turn/" in focus()
            sh("input tap 930 1100; sleep 0.35")
            (out/f"sheet{i}.png").write_bytes(phone.screenshot())
            time.sleep(.8)
    elif a.stress:
        time.sleep(11)
    elif a.perfetto:
        config = (base.parent/"lab.pbtxt").read_text()+f"\nduration_ms: {(10000 if a.hints else 8000 if a.inject else 12000)+1500*a.count}\n"
        if ceiling:
            config = """buffers { size_kb: 32768 fill_policy: RING_BUFFER }
data_sources { config { name: "android.surfaceflinger.frametimeline" } }
data_sources { config { name: "linux.ftrace" ftrace_config {
    atrace_categories: "gfx"
    atrace_apps: "lab.turn"
} } }
duration_ms: 30000
"""
        (out/"config.pbtxt").write_text(config)
        # Both sides of the pipeline stay in the foreground. Drain binary
        # output after the stimuli. The queue normalizes CRLF, so armor it.
        actions = ""
        if a.ms and not a.inject and (not ceiling or a.mode!="resident"):
            actions = "sleep 7; " + ("dumpsys gfxinfo lab.turn framestats | grep -E '^(Flags,|0,)'; sleep 0.85; ")*(4 + a.count*3//2)+"echo TRACE_DATA; "
        if a.inject:
            actions = "sleep 1.2; " + "input tap 930 1100; sleep 1.42; "*(a.count+2)
            if a.hints:
                # Separate commands add input dispatch overhead. Evaluate the observed event times.
                actions = "sleep 1.2; "
                for i in range(a.count+2):
                    pause = (25,65,105)[(i+1)%3]
                    actions += (f"input motionevent DOWN 930 1100; sleep 0.{pause:03d}; "
                                f"input motionevent UP 930 1100; sleep 1.{400-pause:03d}; ")
            if a.ms:
                actions = "sleep 1.2; " + ("input tap 930 1100; sleep 0.94; dumpsys gfxinfo lab.turn framestats | grep -E '^(Flags,|0,)'; sleep 0.42; ")*(a.count+2)+"echo TRACE_DATA; "
        if a.held:
            # Keep the shell client and its cleanup inside this foreground command.
            payload = base64.b64encode((base/"held/taps.jar").read_bytes()).decode()
            actions = ("sleep 1.2; CLASSPATH=$tmp/taps.jar app_process /system/bin HeldTap "
                       + ("frames || exit 1; echo TRACE_DATA; " if a.ms else ">/dev/null || exit 1; "))
            setup = ('tmp=$(mktemp -d /data/local/tmp/turn-hold.XXXXXXXX) || exit 1; '
                     'trap \'rm -f "$tmp/taps.jar"; rmdir "$tmp"\' EXIT; '
                     f'echo {payload} | base64 -d > "$tmp/taps.jar" || exit 1; '
                     'chmod 444 "$tmp/taps.jar" || exit 1; ')
        else:
            setup = ""
        cmd = setup + "perfetto --txt -c - -o - | ( "+actions+"base64 )"
        raw = phone.shell(cmd, data=config.encode(), timeout=65)
        if a.ms and not (ceiling and a.mode=="resident"):
            series,raw=raw.split(b"TRACE_DATA",1)
            (out/"series.txt").write_bytes(series)
        (out/"lab.pftrace").write_bytes(base64.b64decode(raw))
        assert (out/"lab.pftrace").stat().st_size>100000
    elif a.trace:
        assert not a.tap and a.count <= 6
        seconds = (2000 + 3*a.ms + a.idle + (a.count-1)*a.cadence)//1000
        cmd = (f"atrace -t {seconds} -b 65536 -a lab.turn gfx view sched freq idle dalvik | "
               f"grep -E '[(] *{pid}[)]|prev_pid={pid} |next_pid={pid} |pid={pid} |cpu_frequency:|cpu_idle:|lab.turn|Jit thread|RenderThread|FrameTimeline'")
        (out/"trace.txt").write_bytes(phone.shell(cmd, timeout=150))
    elif a.visual:
        time.sleep(1)
        for i,x in enumerate([930,65,930,930]):
            assert "u11 lab.turn/" in focus()
            sh(f"input tap {x} 1100; sleep 1.1")
            (out/f"mid{i}.png").write_bytes(phone.screenshot())
            if a.mode=="commit":
                time.sleep(2.95)
                (out/f"near{i}.png").write_bytes(phone.screenshot())
                time.sleep(1.1)
            else:
                time.sleep(4)
            (out/f"end{i}.png").write_bytes(phone.screenshot())
    elif a.inject:
        taps = ["sleep 1.2"]
        for i in range(a.count+2):
            x = 930 if i == 0 or (i >= 2 and (i-2)%6<3) else 65
            taps.append(f"input tap {x} 1100; sleep 0.94; dumpsys gfxinfo lab.turn framestats | grep -E '^(Flags,|0,)'; sleep 0.42")
        (out/"series.txt").write_bytes(phone.shell("; ".join(taps),timeout=80))
    elif a.frames and lab and not a.ms:
        time.sleep(11+(a.count-1)*1.5)
    elif a.frames:
        # Keep overlapping snapshots of the 120-frame ring. The newest few
        # rows can still have stale presentation timestamps.
        if lab: time.sleep(6)
        series = "dumpsys gfxinfo lab.turn framestats | grep -E '^(Flags,|0,)'; sleep 0.85; " * (5 + (a.count*7)//4)
        (out/"series.txt").write_bytes(phone.shell(series, timeout=80))
    elif a.tap:
        print("Tap twice to warm up, then", a.count, "times. Let each turn finish.", flush=True)
    else:
        time.sleep((1000 + 2*a.ms + 300 + a.idle + (a.count-1)*a.cadence + a.ms)/1000)
    read = "run-as lab.turn --user 11 cat files/events.csv"
    for _ in range(90 if a.tap else 8):
        if a.release:
            parts = [s for s in sh(f"logcat -b main -d -v raw --pid={pid} -s TurnData:I").splitlines() if s and not s.startswith("---------")]
            if parts and parts[-1].startswith("END "):
                break
        elif "events.csv" in sh("run-as lab.turn --user 11 ls files").split():
            break
        time.sleep(1)
    assert "u11 lab.turn/" in focus() and pid == sh("pidof lab.turn")
    (out/"frames.txt").write_text(sh("dumpsys gfxinfo lab.turn framestats"))
    if a.release:
        assert parts[-1].startswith("END ")
        assert all(s.startswith(f"{i} ") for i,s in enumerate(parts[:-1])), [s[:12] for s in parts]
        data = zlib.decompress(base64.b64decode("".join(s.split()[1] for s in parts[:-1])))
        assert len(data.splitlines()) == int(parts[-1].split()[1]) + 1
    else:
        data = phone.shell(read)
    (out/"events.csv").write_bytes(data)
    if ceiling or a.mode in ("retained","pager","resident","clockview"):
        (out/"memory.txt").write_text(sh("dumpsys meminfo "+pid))
    end = conditions()
    (out/"run.txt").write_text(f"{a}\n{info}\n{end}\npid={pid} sha256={sha}\n")
    assert "width=1008, height=2244" in end and "Thermal Status: 0" in end and "vsyncRate=120." in end
    ends = [int(r["value"]) for r in csv.DictReader(data.decode().splitlines()) if r["event"] == "end"]
    if a.stress:
        assert ends == [2016]
        assert [int(r["value"]) for r in csv.DictReader(data.decode().splitlines()) if r["event"]=="settled"] in ([1,2,3,0,5,3],[1,2,3,3,0,5,3])
    else:
        assert len(ends)==a.count+2
    if a.mode=="burst":
        assert ends==[8064,-8064]*(a.count//2+1)
    elif not a.stress and (lab or a.mode in ("pager","fixed","driven","strip")):
        assert ends == [1008,-1008] + [1008 if i%6<3 else -1008 for i in range(a.count)], ends
finally:
    if hold:
        sh(settings+("delete system min_refresh_rate" if old=="null" else "put system min_refresh_rate "+old))
        assert sh(settings+"get system min_refresh_rate")==old
    sh("am force-stop --user 11 lab.turn")
    time.sleep(.5)
    after = focus()
    print(after)
    assert before.split()[2] == after.split()[2] and sh("am get-current-user") == "11"
