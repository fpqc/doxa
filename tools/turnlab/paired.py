"""Only pass zero-exit SUCCESSFUL runs. Same logical route in complementary assignments."""
from path import read_capture,root,query
from statistics import median
from collections import defaultdict
import sys,csv,re
batches=defaultdict(list)
for number in sys.argv[1:]:
    d=root/'build'/number
    config=(d/'run.txt').read_text()
    mode=re.search("mode='(.*?)'",config)[1]
    frames,groups=read_capture(d)
    shown={int(r['vid']):int(r['shown']) for r in query(d,'display')} if (d/'lab.pftrace').exists() else {}
    rows=[]
    for i in range(3,15):
        es=groups[i]
        def get(k):
            return next((w,c,v) for n,w,c,v in es if n==k)
        a,c,_=get('command')
        target=get('entry')[2]
        assert get('centered')[2]==target
        created=[v for n,_,_,v in es if n=='create']
        assert len(created)==1 and abs(created[0]%100-target)==1
        for event in ('measuring','measure'):
            assert [v for n,_,_,v in es if n==event]==created
        before,after=get('mutate'),get('mutated')
        draw=get('draw')
        assert draw[2]==get('end')[2] and abs(draw[2])==1008
        fs=sorted([f for f in frames.values() if a<=f['SyncQueued']<a+1e9],key=lambda f:f['SyncQueued'])
        f=fs[0]
        assert f['PerformTraversalsStart']<=draw[0]<=f['SyncQueued']
        assert a<get('centered')[0]<f['SyncQueued']
        p=shown.get(f['FrameTimelineVsyncId'])
        if shown:assert f['SyncQueued']<p<a+3e8
        r=dict(turn=i,defer=get('deferred')[2],call=(after[0]-before[0])/1e6,callCPU=(after[1]-before[1])/1e6,
               returned=(after[0]-a)/1e6,queue=(get('queue')[0]-a)/1e6,center=(get('centered')[0]-a)/1e6,
               draw=(draw[0]-a)/1e6,drawCPU=(draw[1]-c)/1e6,sync=(f['SyncQueued']-a)/1e6,
               done=(f['FrameCompleted']-a)/1e6,late=int(f['FrameCompleted']>f['FrameDeadline']),
               frames=len(fs),new=sum(n=='create' for n,*_ in es))
        if p:r['present']=(p-a)/1e6
        rows.append(r)
        batches[mode,r['defer']].append(r)
    with (d/'paired.csv').open('w',newline='') as out:
        writer=csv.DictWriter(out,fieldnames=rows[0])
        writer.writeheader()
        writer.writerows(rows)
for (mode,defer),rs in batches.items():
    print(mode,'request' if defer else 'immediate',len(rs),{k:round((sum if k in ['late','frames','new'] else median)(r[k] for r in rs),2) for k in rs[0] if k not in ('turn','defer')})
