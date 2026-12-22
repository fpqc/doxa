"""Replay existing TurnLab results. No Android device or third-party packages."""
import csv
from pathlib import Path
from statistics import mean
import struct
import sys

root = Path(__file__).resolve().parent
evidence = root / "evidence" / "startup"

def read(path):
    with path.open(newline="") as f:
        return list(csv.DictReader(f))

def extract():
    for run in (2067, 2069, 2068, 2179, 2178, 2177):
        base = root / "build" / str(run)
        if run < 2100:
            rows = read(base / "events.csv")
            for turn in range(3, 9):
                events = [r for r in rows if int(r["turn"]) == turn]
                def first(event, pixels=0):
                    return next(r for r in events if r["event"] == event and abs(int(r["value"])) >= pixels)
                def span(start, end, key="ns"):
                    return (int(end[key]) - int(start[key])) / 1e6
                command, vsync, motion = map(first, ("command", "vsync", "motion"))
                if run != 2067:
                    assert first("clock")["value"] == vsync["value"]
                result = dict(run=run, turn=turn, callback=span(command, vsync),
                              callbackCPU=span(command, vsync, "cpu"),
                              movement=struct.unpack("<f", struct.pack("<i", int(motion["value"])))[0],
                              motion=span(command, motion))
                if run != 2067:
                    for key in ("launch", "entry", "wait", "clock"):
                        result[key] = span(command, first(key))
                for px in (1, 8, 100, 252):
                    result[f"draw{px}"] = span(command, first("draw", px))
                yield result
        else:
            stages = {r["id"]: r for r in read(base / "stages.csv")}
            for row in read(base / "path.csv"):
                stage = stages[row["turn"]]
                yield dict(run=run, turn=row["turn"], **{k: row[k] for k in
                    ("release", "p1", "drawCPU", "changeCPU", "draw", "SyncQueued")},
                    **{k: stage[k] for k in ("layout", "compose", "apply_ms")})

if "--extract" in sys.argv:
    rows = list(extract())
    with evidence.with_suffix(".csv").open("w", newline="") as f:
        writer = csv.DictWriter(f, list(dict.fromkeys(k for r in rows for k in r)), lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)

rows = read(evidence.with_suffix(".csv"))
for run in (2067, 2069, 2068, 2179, 2178, 2177):
    group = [r for r in rows if int(r["run"]) == run]
    assert sorted(int(r["turn"]) for r in group) == list(range(3, 9))
    def avg(key):
        return mean(float(r[key]) for r in group)
    print(run, "means in ms", {k: round(avg(k), 3) for k,v in group[0].items()
                              if v and k not in ("run","turn","movement")})
    if run < 2100:
        print("first nonzero px", [round(float(r["movement"]), 4) for r in group])
        print("from vsync callback", {k: round(avg(k)-avg("callback"), 3)
              for k in ("motion","draw1","draw8","draw100","draw252")})
    else:
        print("UP to command", round(avg("release")-avg("p1"), 3))
