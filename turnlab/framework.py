"""Replay accepted timer runs. Supply only zero-exit SUCCESSFUL IDs."""
from pathlib import Path
from statistics import median
from collections import defaultdict
import csv,hashlib,sys
from path import query, read_capture

root=Path(__file__).resolve().parent
groups=defaultdict(list)
def show(name,rows):
    print(name,len(rows),{key:round((sum if key in ('late','before','after') else median)(r[key] for r in rows),3) for key in rows[0]})
for number in sys.argv[1:]:
    d=root/'build'/number
    config=(d/'run.txt').read_text()
    version=config.split("framework='")[1].split("'")[0]
    assert "ms=0," in config and "inject=False" in config and "perfetto=True" in config
    digest=hashlib.sha256((root/'build/framework'/(version+'.apk')).read_bytes()).hexdigest()
    assert digest in config
    sf={int(r['vid']):int(r['shown']) for r in query(d,'display')}
    cache={int(r['turn']):r for r in query(d,'cache')}
    frames,events=read_capture(d)
    rows=[]
    for i in range(3,9):
        r=cache[i]
        es=events[i]
        def event(name):
            return next((w,c,v) for n,w,c,v in es if n==name)
        a,c,_=event('command')
        b,e,x=event('draw')
        assert abs(x)==1008 and event('end')[2]==x
        f,=[f for f in frames.values() if f['PerformTraversalsStart']<=b<=f['SyncQueued']]
        p=sf[f['FrameTimelineVsyncId']]
        assert f['SyncQueued']<p<a+300e6
        rows.append(dict(changeCPU=(event('mutated')[1]-event('mutate')[1])/1e6,
             cpu=(e-c)/1e6,draw=(b-a)/1e6,layout=float(r['layout']),compose=float(r['compose']),
             apply=float(r['apply_ms']),keep=float(r['keep']),before=int(r['prefetch_before']),
             after=int(r['prefetch_after']),present=(p-a)/1e6,late=int(f['FrameCompleted']>f['FrameDeadline'])))
    show(number+' '+version,rows)
    groups[version].extend(rows)
for version,rows in groups.items():show(version,rows)
