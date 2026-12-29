"""Join draw calls to completed Android frames. Times in milliseconds."""
import collections, csv, statistics as st, sys
from pathlib import Path

def read_capture(folder):
    frames={}
    for path in (folder/'series.txt',folder/'frames.txt'):
        if not path.exists(): continue
        for line in path.read_text().splitlines():
            if line.startswith('Flags,'):
                keys=line.split(',')
            if not line.startswith('0,'):
                continue
            f=dict(zip(keys,map(int,line.strip(',').split(','))))
            if f['HandleInputStart'] <= f['SyncQueued'] <= f['FrameCompleted'] < 10**18:
                vid=f['FrameTimelineVsyncId']
                if vid not in frames or f['SyncQueued'] < f['DisplayPresentTime'] < f['SyncQueued']+300000000:
                    frames[vid]=f
    groups=collections.defaultdict(list)
    for r in list(csv.reader((folder/'events.csv').open()))[1:]:
        turn,n,w,c,v=r
        groups[int(turn)].append((n,int(w),int(c),int(v)))
    return frames,groups

def report(folder):
    frames,groups=read_capture(folder)
    rows=[]
    for turn,events in groups.items():
        if turn<3: continue
        _,a,cpu,uptime=next(e for e in events if e[0]=='command')
        _,b,endcpu,dx=next(e for e in events if e[0]=='end')
        draws=[e for e in events if e[0]=='draw' and e[1]<a+1000000000]
        layers=[e for e in events if e[0]=='layer']
        fs=sorted([f for f in frames.values() if a<=f['SyncQueued']<a+1000000000],key=lambda f:f['SyncQueued'])
        row=dict(turn=turn,frames=len(fs),late=sum(f['FrameCompleted']>f['FrameDeadline'] for f in fs),
                 startLate=sum(f['FrameCompleted']>f['FrameDeadline'] and f['HandleInputStart']<a+100000000 for f in fs),
                 cpu=(endcpu-cpu)/1e6,duration=(b-a)/1e6)
        up=next((v for n,w,c,v in events if n=="up"),None)
        if up is not None:
            row["releaseToCommand"]=uptime-up
        shown=[]
        prev=0
        for _,w,c,v in draws:
            f=next((f for f in fs if f['PerformTraversalsStart']<=w<=f['SyncQueued']),None)
            if not f:
                # A traversal without a submitted frame cannot establish onset.
                # Do not substitute a later frame if the ring missed startup.
                if abs(v)>0 and (not fs or w < min(frame['PerformTraversalsStart'] for frame in frames.values())):
                    row['lostStart']=1
                continue
            if layers:
                actual=[e for e in layers if e[1]<=f['SyncQueued']]
                v=actual[-1][3] if actual else 0
            p=f['DisplayPresentTime']
            valid=f['SyncQueued']<p<f['SyncQueued']+300000000
            if valid and 100e6<w-a<600e6:shown.append(p)
            if v*dx<0 or abs(v)<prev or abs(v)>abs(dx):
                raise ValueError((turn,prev,v,dx))
            prev=abs(v)
            for threshold in (1,8,100,990):
                if abs(v)>=threshold and f'draw{threshold}' not in row:
                    row[f'draw{threshold}']=(w-a)/1e6
                    if threshold==1:
                        row.update(px=abs(v),drawCPU=(c-cpu)/1e6,done=(f['FrameCompleted']-a)/1e6,
                                   firstLate=int(f['FrameCompleted']>f['FrameDeadline']))
                    if valid:row[f'p{threshold}']=(p-a)/1e6
        if up is not None and "p1" in row:
            row['releaseToPresent']=row['releaseToCommand']+row['p1']
        gaps=[(y-x)/1e6 for x,y in zip(shown,shown[1:]) if y>x]
        if gaps:
            row.update(gap=st.median(gaps),maxGap=max(gaps),over12=sum(g>12 for g in gaps))
        row['missing']=sum(not any(f['PerformTraversalsStart']<=w<=f['SyncQueued'] for f in fs) for _,w,c,v in draws)
        if not row.get('lostStart'):
            rows.append(row)
    print(folder.name, (folder/'run.txt').read_text().splitlines()[0])
    assert rows, 'No matching frames'
    print('N',len(rows),'medians', {k:round(st.median(r[k] for r in rows if k in r),2) for k in rows[0] if k not in ('turn','firstLate','startLate','late','missing','over12')})
    print('sums',{k:sum(r.get(k,0) for r in rows) for k in ('missing','frames','late','firstLate','startLate','over12')})
    print('p1',[round(r.get('p1',-1),1) for r in rows])
    with (folder/'present.csv').open('w',newline='') as out:
        writer=csv.DictWriter(out,fieldnames=list(dict.fromkeys(k for r in rows for k in r)))
        writer.writeheader()
        writer.writerows(rows)

if __name__=='__main__':
    for arg in sys.argv[1:]:
        report(Path(__file__).parent/'build'/arg)
