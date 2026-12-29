"""Analyze first frame callbacks of a successful --trace pager run."""
import bisect, collections, csv, re, struct, sys
from pathlib import Path

root = Path(__file__).parent / "build" / sys.argv[1]
pid = re.search(r"pid=(\d+)", (root/"run.txt").read_text())[1]
events = list(csv.DictReader((root/"events.csv").open()))
slices, states = [], []
stack = []
freq, idle = collections.defaultdict(list), collections.defaultdict(list)
aux = {}
workers = collections.defaultdict(list)
for line in (root/"trace.txt").open(encoding="utf8", errors="replace"):
    m = re.search(r"-(\d+)\s+\(\s*([-\d]+)\) \[(\d+)\] \S+ ([\d.]+): (.*)",line)
    if not m:
        continue
    tid, group, core, stamp, msg = m.groups()
    t = float(stamp)*1000
    if msg.startswith(("cpu_frequency:", "cpu_idle:")):
        v,c = map(int, re.search(r"state=(-?\d+) cpu_id=(\d+)",msg).groups())
        (freq if msg.startswith("cpu_frequency") else idle)[c].append((t,v))
    if msg.startswith("sched_switch:"):
        if "prev_pid="+pid+" " in msg:
            states.append((t, -1 if "prev_state=R" in msg else -2))
        if "next_pid="+pid+" " in msg:
            states.append((t,int(core)))
    if msg.startswith("sched_waking:") and " pid="+pid+" " in msg:
        states.append((t,-1))
    if group == pid and tid != pid and msg.startswith("tracing_mark_write: "):
        tag = msg.split(": ",1)[1]
        if tag.startswith("B|"):
            aux.setdefault(tid,[]).append((t,tag.split("|",2)[2]))
        elif tag.startswith("E|") and aux.get(tid):
            start,label = aux[tid].pop()
            if label.startswith("JIT compiling") or label.startswith("DrawFrames "):
                workers[label.split()[0]].append((start,t,label))
    if tid!=pid or not msg.startswith("tracing_mark_write: "):
        continue
    mark=msg.split(": ",1)[1]
    if mark.startswith("B|"):
        stack.append((t,mark.split("|",2)[2]))
    elif mark.startswith("E|") and stack:
        a,name=stack.pop()
        slices.append((a,t,name,int(core)))
states.sort()
def last(seq,t):
    i=bisect.bisect_right(seq,(t,1e12))
    return seq[i-1] if i else (t,-3)
def schedule(a,b):
    points=[(a,last(states,a)[1])]+states[bisect.bisect_right(states,(a,1e12)):bisect.bisect_left(states,(b,-5))]+[(b,-1)]
    times=collections.Counter()
    for (x,c),(y,_) in zip(points,points[1:]):
        times[c]+=y-x
    return times
def cost(a,b,name):
    return sum(y-x for x,y,n,c in slices if a<=x and y<=b and name in n)
direct = any(r['event']=='delta' for r in events)
prefix = "LabDelta " if direct else "LabTick "
print("turn tick", "delta_px" if direct else "target_abs_px", "actual_px wall cpu runnable blocked layout recompose apply keep core MHz sinceIdleExit")
for a,b,n,c in sorted(slices):
    if not n.startswith(prefix):
        continue
    turn, tick = map(int,n.split()[1:])
    if turn<3 or tick>(6 if direct else 4):
        continue
    es=[r for r in events if int(r["turn"])==turn]
    start=[i for i,r in enumerate(es) if r["event"]==("delta" if direct else "clock")][tick-1]
    end=next(i for i in range(start,len(es)) if es[i]["event"]=="offset")
    raw=next((struct.unpack("f",struct.pack("i",int(r["value"])))[0] for r in es[start:end] if r["event"]==("delta" if direct else "requested")),None)
    times=schedule(a,b)
    core=last(states,a)[1]
    it,iv=last(idle[core],a)
    print(turn,tick,round(raw,3) if raw is not None else "-",es[end]["value"],
          *[round(x,3) for x in [b-a,(int(es[end]["cpu"])-int(es[start]["cpu"]))/1e6,times[-1],times[-2],
            *[cost(a,b,k) for k in ("AndroidOwner:measureAndLayout","Compose:recompose","Compose:applyChanges","keepAroundItems")]]],
          core,last(freq[core],a)[1]//1000,round(a-it,2) if iv in (-1,4294967295) else "-")
if direct:
    sys.exit(0)
print("turn mainScheduled runnable sleep jitOverlap prefetch layout (ms command to draw, trace clock aligned to first tick)")
for a,b,n,c in sorted(slices):
    if not n.startswith("LabTick ") or not n.endswith(" 1"):
        continue
    turn=int(n.split()[1])
    if turn<3:
        continue
    es=[r for r in events if int(r["turn"])==turn]
    origin=int(next(r for r in es if r["event"]=="clock")["ns"])
    command=int(next(r for r in es if r["event"]=="command")["ns"])
    draw=int(next(r for r in es if r["event"]=="draw" and int(r["value"]))["ns"])
    begin=a+(command-origin)/1e6
    finish=a+(draw-origin)/1e6
    times=schedule(begin,finish)
    jit=sum(max(0,min(finish,y)-max(begin,x)) for x,y,_ in workers["JIT"])
    print(turn,*[round(v,2) for v in [sum(v for k,v in times.items() if k>=0),times[-1],times[-2],jit,cost(begin,finish,"prefetch:"),cost(begin,finish,"AndroidOwner:measureAndLayout")]])
lines=(root/"frames.txt").read_text().splitlines()
fields=next(s for s in lines if s.startswith("Flags,")).split(",")
for s in lines:
    if not s.startswith("0,"):
        continue
    f=dict(zip(fields,map(int,s.rstrip(",").split(","))))
    if f["PerformTraversalsStart"]<=draw<=f["SyncQueued"]:
        print("Last draw frame",f["FrameTimelineVsyncId"],{k:round((f[k]-command)/1e6,2) for k in ("SyncQueued","GpuCompleted","FrameCompleted","DisplayPresentTime") if command<f[k]<command+1000000000})
        print("RenderThread DrawFrames wall", [round(y-x,2) for x,y,k in workers["DrawFrames"] if k=="DrawFrames "+str(f["FrameTimelineVsyncId"])])
