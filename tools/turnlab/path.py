from pathlib import Path
import csv, statistics, subprocess, sys
from present import read_capture

root=Path(__file__).resolve().parent
def query(folder,sql):
    tp=next((Path.home()/'.local/share/perfetto/prebuilts').glob('trace_processor_shell*.exe'))
    data=subprocess.check_output([tp,'query','--no-agent','-f',root/(sql+'.sql'),folder/'lab.pftrace'],stderr=subprocess.PIPE)
    (folder/(sql+'.csv')).write_bytes(data)
    return list(csv.DictReader(data.decode().strip().splitlines()))

def report(number):
    d=root/'build'/number
    frames,groups=read_capture(d)
    traced=(d/'lab.pftrace').exists()
    sf={}
    if traced:
        sf={int(r['vid']):int(r['shown']) for r in query(d,'display')}
        query(d,'stages')
        query(d,'detail')
    rows=[]
    for turn,events in groups.items():
        if turn<3: continue
        first={}
        for n,w,c,v in events:
            first.setdefault(n,(w,c,v))
        a,cpu,up=first['command']
        ms=lambda w:round((w-a)/1e6,3)
        row=dict(turn=turn)
        if 'receipt' in first:
            w,c,v=first['receipt']
            row.update(input=round(w/1e6-v,3),recognize=round((a-w)/1e6,3),recognizeCPU=round((cpu-c)/1e6,3))
        if 'intercept' in first:row['intercept']=first['intercept'][2]
        for k in 'launch entry locked motion mutate mutated unlocked settled available queue paint'.split():
            if k in first:
                w,c,v=first[k]
                row[k]=ms(w)
                row[k+'CPU']=round((c-cpu)/1e6,3)
        if 'mutated' in first:
            row['changeCPU']=row['mutatedCPU']-row['mutateCPU']
        row['new']=sum(n=='create' for n,*_ in events)
        fs=sorted((f for f in frames.values() if a<=f['SyncQueued']<a+1e9),key=lambda f:f['SyncQueued'])
        shots=[]
        for n,w,c,v in events:
            if n!='draw':continue
            f=next((f for f in fs if f['PerformTraversalsStart']<=w<=f['SyncQueued']),None)
            if not f:continue
            vid=f['FrameTimelineVsyncId']
            p=sf.get(vid,f['DisplayPresentTime'])
            p=ms(p) if f['SyncQueued']<p<f['SyncQueued']+300000000 else None
            late=f['FrameCompleted']>f['FrameDeadline']
            shots.append((abs(v),p,late,f,w,c))
        assert shots and shots[-1][0]==1008,(turn,len(shots))
        i=next(i for i,x in enumerate(shots) if x[0])
        v,p,late,f,w,c=shots[i]
        row.update(draw=ms(w),drawCPU=round((c-cpu)/1e6,3),px=v,vid=f['FrameTimelineVsyncId'])
        for k in 'IntendedVsync HandleInputStart PerformTraversalsStart SyncQueued SyncStart SwapBuffers GpuCompleted FrameCompleted FrameDeadline'.split():
            row[k]=ms(f[k])
        if 'paint' in first:
            assert w<=first['paint'][0]<=f['SyncQueued'],(turn,'paint outside first traversal')
            assert first['paint'][2]==sum(1 if i%6<3 else -1 for i in range(turn-2))
        if p and 'receipt' in first:row['release']=round(p+a/1e6-first['receipt'][2],3)
        for k in (1,8,100,1008):
            row['p'+str(k)]=next(x[1] for x in shots if x[0]>=k)
        j=next(j for j,x in enumerate(shots) if x[0]==1008)
        row.update(late1=int(late),late=sum(f['FrameCompleted']>f['FrameDeadline'] for f in fs),
                   lateEnd=int(shots[j][2]),lateAfter=sum(x[2] for x in shots[j+1:]),
                   lost=sum(n=='draw' for n,*_ in events)-len(shots),invalid=sum(x[1] is None for x in shots))
        if 'mutated' in first:
            row['toTraversal']=row['PerformTraversalsStart']-row['mutated']
            # Signed because a callback can mutate inside the same traversal.
        if j:
            row['prev']=shots[j-1][0]
            for k in (j-1,j):
                if shots[k][1] is not None:row['last'+str(k-j)]=shots[k][1]
            if shots[j][1] and shots[j-1][1]:row['endGap']=shots[j][1]-shots[j-1][1]
            gaps=[y[1]-x[1] for x,y in zip(shots[i:j-1],shots[i+1:j]) if x[1] and y[1] and x[0]!=y[0]]
            if gaps:row.update(maxGap=max(gaps),long=sum(g>12 for g in gaps))
            if 'mutate' in first:
                hand=next(f for f in fs if f['SyncQueued']>=first['mutate'][0])
                row['dispatch']=(hand['HandleInputStart']-hand['IntendedVsync'])/1e6
                row['toTraversal']=ms(hand['PerformTraversalsStart'])-row['mutated']
        if 'incoming' in first and j:
            # Compare the draw node inside the Pager with its traversal.
            for v,present,late,f,w,c in shots[:j+1]:
                inside=[u for n,b,_,u in events if n=='incoming' and w<=b<=f['SyncQueued']]
                assert inside and abs(inside[-1])==v,(turn,v,inside)
        rows.append({k:round(v,3) if type(v)==float else v for k,v in row.items()})
    keys=list(dict.fromkeys(k for r in rows for k in r))
    with (d/'path.csv').open('w',newline='') as o:
        writer=csv.DictWriter(o,fieldnames=keys)
        writer.writeheader()
        writer.writerows(rows)
    print(number,{k:round((sum if k in ('late','late1','lateEnd','lateAfter','lost','invalid','long') else statistics.median)(r[k] for r in rows),2) for k in keys if all(r.get(k)!=None for r in rows) and k not in ('turn','vid')})
if __name__ == '__main__':
    for n in sys.argv[1:]: report(n)
