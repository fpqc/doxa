"""Replay the TurnLab startup comparison from saved traces, without a device."""
from bisect import bisect_right
from collections import defaultdict
import csv
from pathlib import Path
from statistics import median
import subprocess
import sys

root = Path(__file__).resolve().parent
evidence = root / "evidence" / "execution.csv"
controls = root / "evidence" / "mutation.csv"

def read(path):
    with path.open(newline="") as stream:
        return list(csv.DictReader(stream))

def trace(ticket):
    tp = next((Path.home()/".local/share/perfetto/prebuilts").glob("trace_processor_shell*.exe"))
    result = subprocess.run([tp, "query", "--no-agent", "-f", root/"execution.sql",
                             root/"build"/str(ticket)/"lab.pftrace"], check=True, capture_output=True)
    freq, running, jit = defaultdict(list), [], []
    for row in csv.DictReader(result.stdout.decode().splitlines()):
        ts, dur, kind, cpu = int(row["ns"]), int(float(row["dur"])), row["what"], int(row["core"])
        if kind == "freq":
            freq[cpu].append((ts, dur))
        elif kind == "run":
            running.append((ts, ts + dur, cpu))
        elif "base.apk" in kind:
            jit.append(ts)
    return freq, running, jit

def clock(freq, running, start, stop):
    # Split every on-CPU interval at every reported frequency change on that CPU.
    ns = low = weighted = 0
    for begin, end, cpu in running:
        x, y = max(begin, start), min(end, stop)
        if x >= y:
            continue
        ns += y - x
        if cpu < 4:
            low += y - x
        changes = freq[cpu]
        i = bisect_right(changes, (x, float("inf"))) - 1
        assert i >= 0
        while x < y:
            z = min(y, changes[i+1][0]) if i+1 < len(changes) else y
            weighted += (z-x)*changes[i][1]
            x, i = z, i+1
    return round(ns/1e6, 6), round(low/ns, 4), round(weighted/ns/1000, 2), round(weighted/1e12, 4)

def extract():
    for ticket in (2244, 2245):
        freq, running, jit = trace(ticket)
        base = root/"evidence"/str(ticket)
        events = read(base/"events.csv")
        # Use every measured jump command preceding the first continuous scroll.
        for cmd in read(base/"burst_commands.csv"):
            if cmd["gap"] == "-2":
                break
            assert cmd["spec"] == "0"
            steps = [r for r in events if r["turn"] == cmd["turn"]]
            indices = [i for i, r in enumerate(steps) if r["event"] == "step"]
            assert len(indices) == 8
            for j, i in enumerate(indices, 1):
                span = steps[i:i+6]
                assert [r["event"] for r in span] == "step create measuring measure place arrive".split()
                assert len({r["value"] for r in span[1:-1]}) == 1
                a, b = int(span[0]["ns"]), int(span[-1]["ns"])
                phases = [(int(y["cpu"])-int(x["cpu"]))/1e6 for x,y in zip(span,span[1:])]
                yield [ticket, cmd["turn"], j, round(sum(phases),6), *phases,
                       *clock(freq, running, a, b), round((jit[0]-b)/1e6,6)]

def mutations():
    for ticket in (2177, 2178, 2179, 2223):
        freq, running, jit = trace(ticket)
        rows = read(root/"build"/str(ticket)/"events.csv")
        for turn in range(3, 9):
            events = {r["event"]: r for r in rows if int(r["turn"]) == turn}
            a, b = events["mutate"], events["mutated"]
            yield [ticket, turn, (int(b["cpu"])-int(a["cpu"]))/1e6,
                   *clock(freq, running, int(a["ns"]), int(b["ns"])), len(jit)]

if "--extract" in sys.argv:
    data = list(extract())
    with evidence.open("w", newline="") as stream:
        writer = csv.writer(stream, lineterminator="\n")
        writer.writerow("ticket turn step cpu toCreate toMeasuring leaf toPlace toArrive scheduled share0to3 mhz nominalMcycles msUntilFirstApkJit".split())
        writer.writerows(data)
    data = list(mutations())
    with controls.open("w", newline="") as stream:
        writer = csv.writer(stream, lineterminator="\n")
        writer.writerow("ticket turn cpu scheduled share0to3 mhz nominalMcycles apkJitInTrace".split())
        writer.writerows(data)

rows = read(evidence)
assert len(rows)==104
for first in (True, False):
    group = [r for r in rows if (r["step"] == "1") == first]
    print("first" if first else "later", len(group), "medians")
    print({k:round(median(float(r[k]) for r in group),4) for k in list(rows[0])[3:-1]})
    print("any CPU 0-3",sum(float(r["share0to3"])>0 for r in group))
def summary(label, group):
    print(label, len(group), {k: round(median(float(r[k]) for r in group), 3)
                              for k in ("cpu","mhz","nominalMcycles")})

for low in (True, False):
    later = [r for r in rows if r["step"] != "1" and (float(r["share0to3"]) > .5) == low]
    label = "0-3" if low else "4-8"
    summary(label, later)
    summary(label + " 1100-1400", [r for r in later if 1100 <= float(r["mhz"]) <= 1400])
for r in rows:
    if r["turn"] == "3" and int(r["step"]) <= 3:
        assert float(r["msUntilFirstApkJit"]) > 0
        print(*(r[k] for k in "ticket turn step cpu share0to3 mhz nominalMcycles msUntilFirstApkJit".split()))
for ticket in ("2178", "2179"):
    group = [r for r in read(controls) if r["ticket"] == ticket and float(r["mhz"]) == 610
             and float(r["share0to3"]) == 1]
    summary(ticket + " mutation at 610", group)
