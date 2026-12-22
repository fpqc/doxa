"""Reconstruct the first changed frame for instant turns. Only use accepted tickets."""
from path import root, read_capture, query
import sys, csv, statistics as st, collections, re
groups=collections.defaultdict(list)
offline=sys.argv[1:]==['--evidence']
def export(d,name):
    if not offline:
        return query(d,name)
    with (d/(name+'.csv')).open(newline='') as f:
        return list(csv.DictReader(f))

for number in (['2229','2228','2223','2224','2235','2236'] if offline else sys.argv[1:]):
    d=root/('evidence' if offline else 'build')/number
    config=(d/'run.txt').read_text()
    assert 'ms=0,' in config and 'release=True' in config and 'lean=True' in config
    mode=re.search("mode='(.*?)'",config)[1]
    touch='inject=True' in config
    frames,events=read_capture(d)
    display={int(r['vid']):r for r in export(d,'display')}
    slices=[(int(r['ns']),int(r['dur']),r['name']) for r in export(d,'pipeline')]
    runs=[(int(r['start_ns']),int(r['duration_ns'])) for r in export(d,'pager_cpu') if r['kind']=='ui']
    rows=[]
    for i,ev in events.items():
        if i<3:continue
        times={}; values={}
        for k,w,c,v in ev:
            times.setdefault(k,w)
            values.setdefault(k,v)
        a=times['command']
        f=min((f for f in frames.values() if a<=f['SyncQueued']<a+300000000),key=lambda f:f['SyncQueued'])
        assert f['PerformTraversalsStart']<=times['draw']<=f['SyncQueued'] and abs(values['draw'])==1008
        if mode=='retained':
            assert 'miss' not in times and any(k=='visible' and v==values['entry']<<32 and w<=f['SyncQueued'] for k,w,c,v in ev)
        token=f['FrameTimelineVsyncId']
        sf=display[token]
        shown=int(sf['shown'])
        def find(name,lo=a-1000000,hi=shown):
            return next((t for t,dur,n in slices if lo<=t<hi and n.startswith(name)),None)
        commit=find('commit '+sf['display_id'])
        latch=find('latchBuffer ',commit) if commit else None
        early=find(f'frameIsEarly vsyncId: {token} ')
        earlyMatch=[(t,n) for t,dur,n in slices if t==early and n.startswith('frameIsEarly ')]
        skipped=int(earlyMatch[0][1].split()[-1]) if earlyMatch else None
        sched=find('Choreographer#scheduleVsyncLocked',a-20000000,f['SyncQueued'])
        gpu=f['GpuCompleted']
        v=f['IntendedVsync']
        def ms(t):
            return (t-a)/1e6 if t is not None else None
        def cpu(b):
            return sum(max(0,min(b,t+dur)-max(a,t)) for t,dur in runs if t<=b and t+dur>=a)/1e6
        label=('tap-' if touch else 'timer-')+mode
        if 'arm' in values:label=['control','before','after'][values['arm']]
        states=collections.Counter()
        for t,dur,n in slices:
            if n.startswith('state ') and t < f['SyncQueued'] and t+dur>a:
                states[n[6:]]+=(min(t+dur,f['SyncQueued'])-max(t,a))/1e6
        assert abs(states['Running']-cpu(f['SyncQueued']))<.01
        if early:
            assert latch and early<commit<=latch
        row=dict(ticket=number,turn=i,arm=label,token=token,
            up=(a-values['up']*1000000)/1e6 if touch else None,request=ms(sched),end=ms(times['end']),
            blockedUntil=ms(times.get('unblocked')),vsync=ms(v),frame=ms(find('Choreographer#doFrame ')),
            sync=ms(f['SyncQueued']),ui=cpu(f['SyncQueued']),noncpu=ms(f['SyncQueued'])-cpu(f['SyncQueued']),
            sleep=states['S'],runnable=states['R']+states['R+'],uninterruptible=states['D'],
            swap=ms(f['SwapBuffers']),gpu=ms(gpu),deadline=ms(f['FrameDeadline']),
            slack=(f['FrameDeadline']-gpu)/1e6,early=ms(early),skipped=ms(skipped),
            noComposite=int(find('onCommitNotComposited',early,commit) is not None) if early else None,earlyGPU=int(gpu<=early) if early else None,latch=ms(latch),
            sfExpected=ms(int(sf['sf_expected'])),shown=ms(shown),
            vsToDisplay=(shown-v)/1e6,gpuWait=(shown-gpu)/1e6,
            extra=round((shown-v)/f['FrameInterval'])-4,
            preferred=ms(values.get('preferredPresent')),earliest=ms(values.get('earliestPresent')),
            targetError=(shown-values['preferredPresent'])/1e6 if 'preferredId' in values else None,
            sameToken=int(values['preferredId']==token) if 'preferredId' in values else None,
            late=int(f['FrameCompleted']>f['FrameDeadline']),jank=sf['jank'])
        assert latch and sched and a<=sched<=row['sync']*1e6+a
        assert commit<=latch<=shown
        assert f['SyncQueued']<=gpu<=shown
        assert find('Choreographer#doFrame '+str(token)) is not None
        rows.append(row)
        groups[label].append(row)
    if offline:
        with (d/'pipeline_turns.csv').open(newline='') as src:
            stored=list(csv.DictReader(src))
        if stored!=[{k:'' if v is None else str(v) for k,v in r.items()} for r in rows]:
            raise ValueError('Per-turn mismatch for '+number)
        continue
    with (d/'pipeline_turns.csv').open('w',newline='') as out:
        w=csv.DictWriter(out,fieldnames=rows[0])
        w.writeheader()
        w.writerows(rows)
print('group and count, then metric, count, mean, median, min, max (ms or indicators)')
for label,rows in groups.items():
    print(label,len(rows))
    for k in list(rows[0])[4:-1]:
        vs=[r[k] for r in rows if r[k] is not None]
        if vs:print(k,len(vs),*(round(fn(vs),3) for fn in (st.mean,st.median,min,max)))
