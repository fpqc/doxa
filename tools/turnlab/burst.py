"""One command, eight adjacent pages. Match the draw to the exact submitted frame."""
import csv,sys,statistics as st
from path import root,read_capture,query

offline=sys.argv[1:]==['--evidence']
def export(d,name):
    if offline:
        with (d/(name+'.csv')).open() as src:return list(csv.DictReader(src))
    return query(d,name)

def save(d,name,rows):
    if offline:
        with (d/name).open() as f:
            assert list(csv.DictReader(f))==[{k:'' if v==None else str(v) for k,v in row.items()} for row in rows]
        return
    with (d/name).open('w',newline='') as f:
        w=csv.DictWriter(f,fieldnames=rows[0])
        w.writeheader()
        w.writerows(rows)

def analyze(d):
    frames,groups=read_capture(d)
    shown={int(r['vid']):int(r['shown']) for r in export(d,'display')}
    prefetch=export(d,'prefetch')
    cost=export(d,'step_cost')
    runs=[(int(r['start_ns']),int(r['duration_ns'])) for r in export(d,'pager_cpu') if r['kind']=='ui']
    rows=[]
    batches=[]
    for i,ev in groups.items():
        if i<3:continue
        def get(key):
            return [(w,c,v) for n,w,c,v in ev if n==key]
        a,_,_=get('command')[0]
        gap=get('gap')[0][2]
        starts=get('step')
        ends=get('arrive')
        direction=1 if i%2 else -1
        assert len(starts)==len(ends)==8
        def ms(v):return (v-a)/1e6
        display={}
        for w,_,dx in get('draw'):
            if w>a+1e9 or dx==0:continue
            f=next((f for f in frames.values() if f['PerformTraversalsStart']<=w<=f['SyncQueued']),None)
            if not f:continue
            assert dx%1008==0
            j=direction*dx//1008
            assert 1<=j<=8
            token=f['FrameTimelineVsyncId']
            if token not in shown:
                print('Unlinked',i,j,token)
                continue
            display.setdefault(j,(shown[token],f))
        assert 8 in display,(i,display.keys())
        prev=None
        def speculative(w):
            return any(int(s['start_ns'])<=w<int(s['start_ns'])+int(s['duration_ns']) for s in prefetch)
        # Match prefetch by the page instance token, not just by index.
        spec=[(w,v) for w,_,v in get('create') if speculative(w)]
        placed={v for w,_,v in get('place')}
        used=sum(v in placed for w,v in spec)
        repeated=sum(any(w2>w and v2%100==v%100 and v2!=v and v2 in placed for w2,_,v2 in get('create')) for w,v in spec)
        ahead=0
        for w,v in spec:
            current=next((target for end,_,target in reversed(ends) if end<=w),None)
            if current is not None and v%100==current+2*direction:
                ahead+=1
        batches.append(dict(turn=i,gap=gap,created=len(get('create')),measured=len(get('measure')),placed=len(placed),
            spec=len(spec),ahead=ahead,used=used,repeated=repeated,
            cpu=sum(max(0,min(t+dur,a+1000000000)-max(t,a)) for t,dur in runs if t+dur>=a and t<a+1000000000)/1e6,
            first=ms(next(iter(display.values()))[0]),last=ms(display[8][0]),presentations=len(display)))
        assert list(display)==sorted(display)
        for j,((b,bc,page),(e,ec,target)) in enumerate(zip(starts,ends),1):
            assert target==page==(1 if direction==1 else 9)+direction*j
            r=dict(turn=i,gap=gap,step=j,page=page,begin=ms(b),end=ms(e),duration=(e-b)/1e6,cpu=(ec-bc)/1e6,
                   wait=(b-(ends[j-2][0] if j>1 else a))/1e6,
                   creates=sum(b<=w<=e for w,_,v in get('create')),
                   measures=sum(b<=w<=e for w,_,v in get('measure')),
                   drawCount=sum(dx==direction*j*1008 and w<a+1e9 for w,_,dx in get('draw')),
                   shown=None,age=None,interval=None,late=None,inFlight=None)
            active=[s for s in cost if s['kind']=='running' and int(s['ns'])<=b<int(s['ns'])+int(s['dur'])]
            r['core']=active[0]['cpu'] if active else None
            r['mhz']=active[0]['mhz'] if active else None
            for field,k in [('layout','AndroidOwner:measureAndLayout'),('compose','Compose:recompose')]:
                r[field]=sum(int(s['dur']) for s in cost if s['kind']==k and b<=int(s['ns'])<e)/1e6
            if j in display:
                p,f=display[j]
                assert e<=f['SyncQueued']<p
                r.update(shown=ms(p),age=(p-b)/1e6,interval=(p-prev)/1e6 if prev else None,
                    late=int(f['FrameCompleted']>f['FrameDeadline']),
                    inFlight=sum(w<p for w,_,_ in ends)-j)
                prev=p
            rows.append(r)
        print(i,gap,'displayed',list(display),'first/last',round(ms(next(iter(display.values()))[0]),1),round(ms(display[8][0]),1),
              'create/measure/place',*[len(get(k)) for k in ('create','measure','place')])
    save(d,'burst_steps.csv',rows)
    save(d,'burst_commands.csv',batches)
    return rows

def stats(rows):
    for gap in (0,8,25,-1,-2):
        rr=[r for r in rows if r['gap']==gap]
        def med(key,cond=lambda r:True):
            vs=[r[key] for r in rr if cond(r) and r[key]!=None]
            return round(st.median(vs),2) if vs else None
        print('gap',gap,'seen',sum(r['shown']!=None for r in rr),'/',len(rr),'late',sum(r['late'] or 0 for r in rr),
            'CPU first/later',med('cpu',lambda r:r['step']==1),med('cpu',lambda r:r['step']>1),
            'wait',med('wait',lambda r:r['step']>1),'first age',med('age',lambda r:r['step']==1),
            'last age',med('age',lambda r:r['step']==8),'spacing',med('interval'),'max',round(max(r['interval'] or 0 for r in rr),2),
            'later steps finished before display',max(r['inFlight'] or 0 for r in rr))
if __name__=='__main__':
    nums=['2238','2244','2245'] if offline else sys.argv[1:]
    stats([r for n in nums for r in analyze(root/('evidence' if offline else 'build')/n)])
