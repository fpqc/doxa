"""Analyze a successful --neighbor run. CPU and wall times in ms."""
from collections import defaultdict, namedtuple
from pathlib import Path
from statistics import median
import csv, re, sys

Event = namedtuple("Event","turn name ns cpu value")
def report(number):
    root = Path(__file__).parent / "build" / number
    config = (root/"run.txt").read_text()
    mode = re.search("neighbor='(.*?)'",config)[1]
    direct = "direct=True" in config
    rows = list(csv.reader((root/"events.csv").read_text().splitlines()))
    events = [Event(int(t),n,int(w),int(c),int(v)) for t,n,w,c,v in rows[1:]]
    by_turn = defaultdict(list)
    measured = defaultdict(list)
    for e in events:
        by_turn[e.turn].append(e)
        if e.name == "measure":
            measured[e.value].append(e.ns)
    groups = defaultdict(list)
    print(number, mode, 'direct' if direct else 'animated')
    for t in range(3,events[-1].turn+1):
        es = by_turn[t]
        def all_of(n):
            return [e for e in es if e.name==n]
        command, = all_of("command")
        target, = all_of("target")
        placed, = all_of("placed")
        assert placed.value%100 == target.value
        old = any(w<command.ns for w in measured[placed.value])
        plan = mode=='ready' or mode=='paired' and (t-3)//6%4 in (1,2)
        done = [e for e in by_turn[t-1] if e.name=="ready" and e.value==target.value and e.ns<command.ns]
        ready = bool(done)
        before = [e for e in by_turn[t-1] if e.name=="prepare"]
        assert bool(before)==plan
        starts = all_of("delta" if direct else "clock")
        ends = all_of("consumed" if direct else "offset")
        offsets = all_of("offset")
        index = next(i for i,e in enumerate(offsets) if e.value)
        if direct:
            assert [abs(e.value) for e in offsets]==[0,0,1,2,2,2]
        start,end = starts[index], ends[index]
        during = [e for e in es if start.ns<=e.ns<=end.ns]
        fresh = sum(e.name=="measure" and e.value==placed.value for e in during)
        extra = sum(e.name=="measure" and e.value!=placed.value for e in during)
        cpu = lambda i:(ends[i].cpu-starts[i].cpu)/1e6
        r=dict(old=old,ready=ready,fresh=fresh,extra=extra,
               placedInside=start.ns<=placed.ns<=end.ns,tick2=cpu(1),cross=cpu(index),
               wall=(end.ns-start.ns)/1e6,through=(end.cpu-command.cpu)/1e6)
        r["toPixel"]=(end.ns-command.ns)/1e6
        if plan and ready:
            r["lead"]=(command.ns-done[0].ns)/1e6
            r["prepCPU"]=(done[0].cpu-before[0].cpu)/1e6
        r["crossTick"]=index+1
        if direct:
            r["inside"]=cpu(3)
        if not direct:
            draw=next(e for e in all_of('draw') if e.value)
            middle=[e.ns for e in all_of('draw') if 100e6 <= e.ns-command.ns <= 600e6]
            gaps=[(b-a)/1e6 for a,b in zip(middle,middle[1:])]
            r.update(draw=(draw.ns-command.ns)/1e6,drawCPU=(draw.cpu-command.cpu)/1e6,
                     observer=(all_of('observed')[0].ns-command.ns)/1e6,gap=median(gaps),maxGap=max(gaps))
        r["reverse"]=(t-3)%3==0
        if plan and ready:
            r["prepToDone"]=(done[0].ns-before[0].ns)/1e6
        groups[plan].append(r)
        if '--detail' in sys.argv:
            print(t,placed.value,plan,ready,old,fresh,extra,r['placedInside'],index+1,round(cpu(index),3))
    for plan,rs in groups.items():
        print('prepared' if plan else 'stock',len(rs))
        print('counts', {k:sum(r[k] for r in rs) for k in list(rs[0])[:5]})
        print('medians', {k:round(median(r[k] for r in rs if k in r),3) for k in list(rs[0])[5:] if k!='reverse'})
        print('cross CPU by prior measurement', {old:round(median(r['cross'] for r in rs if r['old']==old),3) for old in set(r['old'] for r in rs)})
        if not direct:
            for reverse in (True,False):
                part = [r for r in rs if r["reverse"]==reverse]
                if not part:
                    continue
                print('reversal' if reverse else 'same direction',len(part),'measured before',sum(r['old'] for r in part),
                      {k:round(median(r[k] for r in part),3) for k in ('cross','drawCPU','draw','toPixel','prepCPU') if all(k in r for r in part)})
for arg in sys.argv[1:]:
    if arg.isdigit():
        report(arg)
