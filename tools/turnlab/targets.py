from path import root,read_capture,query
from statistics import mean,median
from collections import defaultdict
import sys,csv
buckets=defaultdict(list)
offline=sys.argv[1:]==['--evidence']
for n in (['2240','2241','2242','2243'] if offline else sys.argv[1:]):
    d=root/('evidence' if offline else 'build')/n
    frames,events=read_capture(d)
    mode='sheet' if "mode='sheet'" in (d/'run.txt').read_text() else 'root'
    if offline:
        with (d/'targets.csv').open() as f:stamps=list(csv.DictReader(f))
    else:
        stamps=query(d,'targets')
    rows=[]
    for i,ev in events.items():
        if i<3:continue
        v={k:x for k,w,c,x in ev}
        t={k:w for k,w,c,x in ev}
        a=t['command']
        arm=('preferred','first','untagged')[v['targetArm']]
        matches=[s for s in stamps if s['layer']==mode and a<int(s['latch'])<a+250_000_000]
        assert matches,(i,stamps[:2])
        if mode=='sheet':assert len(matches)==1
        s=matches[0]
        def ms(w):return (w-a)/1e6
        p=int(s['shown'])
        token=int(s['token']) if s['token'] not in ('[NULL]','') else -1
        assert t['submitToken']<int(s['latch'])<p
        if mode=='root':
            f=min((f for f in frames.values() if f['SyncQueued']>a),key=lambda f:f['SyncQueued'])
            assert f['PerformTraversalsStart']<=next(w for k,w,c,x in ev if k=='draw')<=f['SyncQueued']
            assert token==f['FrameTimelineVsyncId']
            assert f['SyncQueued']<p
            assert any(k=='visible' and x==v['entry']<<32 and w<=f['SyncQueued'] for k,w,c,x in ev)
        r=dict(ticket=n,turn=i,arm=arm,actual=token,requested=v['submitToken'],default=v.get('defaultId'),first=v.get('firstId'),
               rootId=f['FrameTimelineVsyncId'] if mode=='root' else None,
               submit=ms(t['submitToken']),latch=ms(int(s['latch'])),shown=ms(p),up=(p-v['up']*1_000_000)/1e6,
               submitCPU=(next(c for k,w,c,x in ev if k=='submitted')-next(c for k,w,c,x in ev if k=='command'))/1e6,
               jank=s['jank'])
        assert v['submitToken']==(-1 if arm=='untagged' else v['firstId' if arm=='first' else 'defaultId'])
        if 'firstTime' in v:
            r.update(early=ms(v['firstTime']),preferred=ms(v['defaultTime']),slack=ms(v['firstDeadline'])-r['submit'],
                     earlyDiff=(p-v['firstTime'])/1e6,defaultDiff=(p-v['defaultTime'])/1e6)
        rows.append(r)
        buckets[mode,arm].append(r)
    if offline:
        with (d/'target_turns.csv').open() as f:
            actual=list(csv.DictReader(f))
        assert len(rows)==len(actual)
        for x,y in zip(actual,rows):
            assert x=={k:str(y[k]) if y.get(k)!=None else '' for k in x}
        continue
    with (d/'target_turns.csv').open('w',newline='') as out:
        w=csv.DictWriter(out,fieldnames=list(dict.fromkeys(k for r in rows for k in r)))
        w.writeheader()
        w.writerows(rows)
for key,rows in buckets.items():
    print(key,len(rows),'token matches',sum(r['actual']==r['requested'] and r['actual']>0 for r in rows),'early hits',sum(abs(r.get('earlyDiff',100))<4 for r in rows))
    for k in ['submit','submitCPU','latch','shown','up','slack','earlyDiff','defaultDiff']:
        vals=[r[k] for r in rows if k in r]
        if vals:print(k,*(round(fn(vals),2) for fn in (mean,median,min,max)))
