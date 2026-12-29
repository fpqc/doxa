"""Animated held taps. Only pass successful tickets from the queue."""
from path import root, read_capture, query
from statistics import median, mean
import csv, sys, re, math

def extract(ticket):
    folder = root/'build'/ticket
    config = (folder/'run.txt').read_text()
    arm = re.search("hints='(.*?)'", config)[1]
    assert arm in ('baseline','both')
    mode = re.search("mode='(.*?)'", config)[1]
    phase = re.search("stationary='(.*?)'",config)
    phase = phase[1] if phase else 'normal'
    if mode!='pager':
        assert arm=='baseline' and mode in ('fixed','view')
        arm=mode
    assert all(k in config for k in ('release=True','ms=400,','held=True','lean=True','count=12','predict=False','window=1'))
    frames,groups = read_capture(folder)
    # gfxinfo occasionally retains an older completion timestamp on ring reuse.
    # A valid traversal and vsync ID still identify presentation via FrameTimeline.
    for line in (folder/'series.txt').read_text().splitlines():
        if line.startswith('Flags,'):
            keys=line.split(',')
        elif line.startswith('0,'):
            frame=dict(zip(keys,map(int,line.strip(',').split(','))))
            if frame['HandleInputStart']<=frame['PerformTraversalsStart']<=frame['SyncQueued']:
                frames.setdefault(frame['FrameTimelineVsyncId'],frame)
    shown = {int(r['vid']):r for r in query(folder,'display')}
    spans = query(folder,'step_cost')
    runs = [(int(r['ns']),int(r['ns'])+int(r['dur']),int(r['cpu'])) for r in spans if r['kind']=='running']
    def core(t):
        return next((c for a,b,c in runs if a<=t<b),-1)
    for turn,events in groups.items():
        if turn<3: continue
        ev={}
        for name,time,cpu,value in events:
            ev.setdefault(name,(time,cpu,value))
        def at(k): return ev[k][0]
        def val(k): return ev[k][2]
        for k in ('downHint','upHint','reported'):
            assert (k in ev)==(arm=='both') and (k not in ev or val(k)==0),(ticket,turn,k,ev.get(k))
        up=val('up')
        hold=up-val('down')
        # The injector reads gesture start and event time separately.
        assert 0<=val('down')-val('downTime')<=2 and abs(hold-(60,90,120)[turn%3])<=15
        assert abs(val('end'))==1008
        def ms(t): return round(t/1e6-up,6)
        seen=[]
        for name,t,cpu,px in events:
            if name!='draw' or not px or t>at('command')+800_000_000: continue
            frame,=[f for f in frames.values() if f['PerformTraversalsStart']<=t<=f['SyncQueued']]
            vid=frame['FrameTimelineVsyncId']
            actual=shown[vid]
            display=int(actual['shown'])
            assert t<display and px*val('end')>0
            seen.append((display,abs(px),frame,actual,t))
            if abs(px)==1008: break
        assert seen[-1][1]==1008 and len(seen)>20
        first,px,f,s,draw=seen[0]
        prior=[g for g in frames.values() if at('down')<g['PerformTraversalsStart']<draw and g['SyncQueued']<draw]
        # The DOWN traversal is logged under the preceding turn, whose origin
        # remains in force until issue(). Check that its final position holds.
        previous=next(value for name,_,_,value in groups[turn-1] if name=='end')
        zero=[t for i in (turn-1,turn) for n,t,c,v in groups[i]
              if n=='draw' and at('down')<t<draw and v==(0 if i==turn else previous)]
        assert len(prior)==len(zero)<=1, (ticket,turn,'inspect prior traversals')
        if prior:
            assert prior[0]['PerformTraversalsStart']<=zero[0]<=prior[0]['SyncQueued']<=prior[0]['GpuCompleted']
            assert int(shown[prior[0]['FrameTimelineVsyncId']]['shown'])<first
        if mode=='fixed':
            assert all(any(n=='layer' and t<=dt and abs(v)==x for n,t,c,v in events)
                       for _,x,_,_,dt in seen[:4])
        assert all(y[0]>x[0] and y[1]>=x[1] for x,y in zip(seen,seen[1:]))
        layouts=[(int(r['ns']),int(r['dur'])) for r in spans if r['kind']=='AndroidOwner:measureAndLayout'
                 and at('entry')<=int(r['ns'])<draw]
        if mode=='pager':
            a,d=max(layouts,key=lambda x:x[1])
        else:
            a,d=at('entry'),draw-at('entry')
        def work(mincpu):
            return sum(max(0,min(a+d,y)-max(a,x)) for x,y,c in runs if c>=mincpu)
        assert work(0)>0 and core(a)>=0
        def hit(n):return ms(next(t for t,x,*_ in seen if x>=n))
        def valid(frame):return frame['SyncQueued']<=frame['FrameCompleted']<10**18
        assert valid(f)
        def late(frame):return valid(frame) and frame['FrameCompleted']>frame['FrameDeadline']
        gaps=[(y[0]-x[0])/1e6 for x,y in zip(seen,seen[1:])]
        opening=[g for g,x in zip(gaps,seen) if x[0]-first<100_000_000]
        drawCPU=next(c for n,t,c,v in events if n=='draw' and t==draw)
        yield dict(ticket=ticket,turn=turn,arm=arm if phase=='normal' else arm+'_'+phase,hold=hold,upCPU=core(at('receipt')),
                   zeroDisplay=ms(int(shown[prior[0]['FrameTimelineVsyncId']]['shown'])) if prior else '',
                   zeroVid=prior[0]['FrameTimelineVsyncId'] if prior else '',
                   layoutCPU=core(a) if mode=='pager' else -1,layoutMs=d/1e6 if mode=='pager' else 0,
                   fastShare=round(work(4)/work(0),5) if mode=='pager' else 0,
                   cpuToDraw=(drawCPU-ev['command'][1])/1e6,downCPUToDraw=(drawCPU-ev['down'][1])/1e6,
                   zeroFrames=len(zero),zeroSync=ms(prior[0]['SyncQueued']) if prior else '',
                   zeroGPU=ms(prior[0]['GpuCompleted']) if prior else '',
                   syncGPU=(f['GpuCompleted']-f['SyncQueued'])/1e6,
                   upIntended=ms(f['IntendedVsync']),upSubmit=ms(f['CommandSubmissionCompleted']),
                   firstPx=px,upDraw=ms(draw),upSync=ms(f['SyncQueued']),upGPU=ms(f['GpuCompleted']),
                   upDisplay=hit(1),up8=hit(8),up100=hit(100),upFull=hit(1008),
                   firstLate=int(late(f)),firstSlack=(f['FrameDeadline']-f['FrameCompleted'])/1e6,
                   missingCompletion=sum(not valid(frame) for _,_,frame,*_ in seen),
                   missingEarly=sum(not valid(frame) for t,_,frame,*_ in seen if t-first<100_000_000),
                   earlyLate=sum(late(frame) for t,_,frame,*_ in seen if t-first<100_000_000),
                   late=sum(late(frame) for _,_,frame,*_ in seen),firstJank=s['jank'],
                   gap1=gaps[0],maxEarlyGap=max(opening),earlyGaps=sum(g>12.5 for g in opening),
                   anyGaps=sum(g>12.5 for g in gaps),maxGap=max(gaps),
                   vid=f['FrameTimelineVsyncId'],positions=' '.join(str(x) for t,x,*_ in seen),
                   displayTimes=' '.join(str(ms(t)) for t,*_ in seen),apk=config.split('sha256=')[1].strip())

def summarize(rows):
    for arm in sorted(set(r['arm'] for r in rows)):
        group=[r for r in rows if r['arm']==arm]
        if not group:continue
        def col(k): return [float(x[k]) for x in group]
        if 'downCPUToDraw' in group[0]:
            print('DOWN through draw CPU',median(col('downCPUToDraw')),
                  'display after intended vsync',median(d-i for d,i in zip(col('upDisplay'),col('upIntended'))))
        if all(col('zeroFrames')):
            print('zero frame sync to GPU',median(g-s for g,s in zip(col('zeroGPU'),col('zeroSync'))))
            if 'zeroDisplay' in group[0]:
                print('zero display relative to UP',min(col('zeroDisplay')),median(col('zeroDisplay')),max(col('zeroDisplay')))
        print(arm,len(group),'zero frames',int(sum(col('zeroFrames'))),'1 to 9',sum(str(r['positions']).startswith('1 9 ') for r in group))
        if arm.split('_')[0] in ('baseline','both'):
            print('fast',sum(c>=4 for c in col('layoutCPU')),'share',round(mean(col('fastShare')),3),'median layout',median(col('layoutMs')))
        print('median', {k:round(median(col(k)),3) for k in ('cpuToDraw','upIntended','upDraw','upSync','upSubmit','upGPU','syncGPU','upDisplay','up8','up100','upFull','firstSlack')})
        print('p90', {k:round(sorted(col(k))[math.ceil(.9*len(group))-1],3) for k in ('upDisplay','up8','up100')})
        print('counts',{k:int(sum(col(k))) for k in ('firstLate','earlyLate','late','earlyGaps','anyGaps','missingCompletion','missingEarly')},
              'max early',max(col('maxEarlyGap')),'first px',sorted(set(col('firstPx'))))
if __name__=='__main__':
    if sys.argv[1:2]==['--replay']:
        with (root/'evidence'/sys.argv[2]).open(newline='') as stream:
            rows=list(csv.DictReader(stream))
    else:
        rows=[]
        for ticket in sys.argv[1:]:
            group=list(extract(ticket))
            assert len(group)==12
            rows.extend(group)
            with (root/'build'/ticket/'animated-hints.csv').open('w',newline='') as stream:
                writer=csv.DictWriter(stream,fieldnames=group[0])
                writer.writeheader()
                writer.writerows(group)
    assert len(set(r['apk'] for r in rows))==1
    summarize(rows)
