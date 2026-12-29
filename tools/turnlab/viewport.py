"""Compare timer commands to presentation. Run on successful queue tickets only."""
import csv, re, sys
from statistics import median
from path import root, query, read_capture

def timeline(folder):
    slices=query(folder,'viewport_sf')
    begin={}
    composites={}
    signals=[]
    for r in slices:
        n=r['name']
        t=int(r['ns'])
        m=re.fullmatch(r'beginFrame (\d+) vsyncIn ([-.\d]+)ms',n)
        if m:
            begin[int(m[1])]=(t,t+round(float(m[2])*1e6))
        if re.fullmatch('composite [0-9]+',n):
            composites[int(n.split()[1])]=t
        m=re.match(r'LastSignaledFrameTime expectedPresentTime ([-.\d]+) ago, signalTime ([-.\d]+) ago',n)
        if m:
            signals.append((t+round(float(m[1])*1e6),t+round(float(m[2])*1e6)))
    return slices,[(i,t,expect,next((a for p,a in signals if abs(p-expect)<1e6),None)) for i,(t,expect) in begin.items() if i in composites]
def extract(ticket):
    folder = root/'build'/ticket
    cfg = (folder/'run.txt').read_text()
    mode = re.search("mode='(.*?)'",cfg)[1]
    ms = int(re.search(r"ms=(\d+),",cfg)[1])
    assert mode in ('clockview','resident','view') and ms in (0,400)
    assert all(s in cfg for s in ('inject=False','lean=True','release=True','count=12','perfetto=True'))
    frames,groups = read_capture(folder)
    display=query(folder,'display')
    slices,composites=timeline(folder)
    for turn,events in groups.items():
        if turn<3:continue
        def values(key):
            return [(t,c,v) for name,t,c,v in events if name==key]
        (start,cpu,_), = values('command')
        def elapsed(t):return round((t-start)/1e6,5)
        sign=1 if (turn-3)%6<3 else -1
        (end,finish_cpu,displacement),=values('end')
        assert displacement==sign*1008
        checked=None
        sends=values('sent')
        draws=[r for r in values('draw') if elapsed(r[0])<ms+120]
        moving=[r for r in draws if r[2]]
        page=(1,2,3,2,1,0)[(turn-3)%6]
        if mode=='resident':
            assert not draws and sends[-1][2]==displacement
            assert all(0<a[2]*sign<b[2]*sign for a,b in zip(sends,sends[1:]))
            first_submit=sends[0][0]
            local=[(int(r['ns']),r['name']) for r in slices if 0<elapsed(int(r['ns']))<ms+140]
            # The first binder update occurs inside apply(). Require a draw of
            # the incoming page during that first SF composition interval too.
            updates=[t for t,name in local if name=='setTransactionState' and t<=first_submit]
            assert updates,(ticket,turn,'transaction missing')
            batch=[r for r in composites if updates[0]<=r[1] and elapsed(r[1])<ms+140]
            i,begin,predicted,signal=batch[0]
            assert any(begin<=n<batch[1][1] and name.startswith(f'DrawLayer: ResidentPage{page}#')
                       for n,name in local),(ticket,turn,'incoming page not confirmed')
            assert signal and abs(signal-predicted)<3e6,(ticket,turn,'no fence')
            assert signal>first_submit
            samples=sends
            shown_at=signal
            label='stamped' if 'stamp=True' in cfg else mode
        else:
            label=mode
            samples=moving
            first_submit=moving[0][0]
            assert samples[-1][2]==displacement
            f,=[f for f in frames.values() if f['PerformTraversalsStart']<=first_submit<=f['SyncQueued']]
            record=next(r for r in display if int(r['vid'])==f['FrameTimelineVsyncId'])
            i=int(record['display_id'])
            shown_at=int(record['shown'])
            _,begin,predicted,signal=next(r for r in composites if r[0]==i)
            if signal: checked=round((signal-shown_at)/1e6,5)
        # Same system-wide cadence proxy in both arms. Never label these as
        # individual presented positions. SF can merge transactions.
        active=[p for _,t,p,_ in composites if begin<=t and elapsed(p)<=380] if ms else []
        gaps=[(b-a)/1e6 for a,b in zip(active,active[1:])]
        yield dict(ticket=ticket,mode=label,ms=ms,turn=turn,page=page,draws=len(draws),
                   firstOffset=abs(samples[0][2]),firstMarker=elapsed(first_submit),
                   sfId=i,begin=elapsed(begin),expected=elapsed(predicted),
                   display=elapsed(shown_at),crosscheckMs=checked,
                   cpuThroughEnd=round((finish_cpu-cpu)/1e6,5),end=elapsed(end),
                   samples=len(samples),composites380=len(active),
                   gaps380=sum(g>12.5 for g in gaps),maxGap380=round(max(gaps,default=0),4),
                   offsets=' '.join(str(px) for t,c,px in samples),
                   times=' '.join(str(elapsed(t)) for t,c,px in samples),
                   apk=cfg.split('sha256=')[1].strip())

def report(rows):
    assert len({r['apk'] for r in rows})==1
    for ms,mode in sorted({(int(r['ms']),r['mode']) for r in rows}):
        group=[r for r in rows if int(r['ms'])==ms and r['mode']==mode]
        def col(k):return [float(r[k]) for r in group]
        print(mode,ms,len(group),{k:round(median(col(k)),3) for k in
            ('firstOffset','firstMarker','begin','display','cpuThroughEnd','end','samples','composites380','gaps380')},
            'max display',max(col('display')),'draws',sum(col('draws')))
        checks=[abs(float(r['crosscheckMs'])) for r in group if r['crosscheckMs'] not in ('',None)]
        if checks:print('crosschecks',len(checks),'max error ms',max(checks))

if __name__=='__main__':
    if sys.argv[1:]==['--replay']:
        with (root/'evidence'/'viewport.csv').open() as f:report(list(csv.DictReader(f)))
    else:
        rows=[]
        for ticket in sys.argv[1:]:
            group=list(extract(ticket))
            assert len(group)==12
            rows.extend(group)
            with (root/'build'/ticket/'viewport.csv').open('w',newline='') as f:
                writer=csv.DictWriter(f,fieldnames=group[0])
                writer.writeheader()
                writer.writerows(group)
        report(rows)
