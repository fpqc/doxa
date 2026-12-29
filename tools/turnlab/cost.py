"""Partition the Android owner layout slices before the first changed draw.
Means add to the mean owner wall time. The deepest matching phase wins.
"""
import collections, csv, statistics as st, sys
from path import query,root
labels={'TLF provider':'provider','TLF saveable':'saveable','TLF content':'content',
        'Compose:recompose':'compose','Compose:applyChanges':'apply',
        'TLF takeNodeFromReusables':'reclaim','TLF slot':'slot',
        'TLF lazyItem':'lazy','TLF getAndMeasure':'page',
        'TLF measurePager':'geometry','TLF calculatePagesOffsets':'geometry',
        'TLF publish':'publish','TLF policy':'policy','TLF subMeasure':'subMeasure',
        'TLF remeasure':'parent','TLF subPlace':'subPlace','TLF placePage':'placePage',
        'TLF disposeOrReuseStartingFromIndex':'retire'}
owner={'AndroidOwner:measureAndLayout','AndroidOwner:onMeasure','AndroidOwner:onLayout'}
groups=collections.defaultdict(list)
levels=set()
for arg in sys.argv[1:]:
    d=root/'build'/arg
    raw=[(int(r['ts']),int(r['ts'])+int(r['dur']),int(r['depth']),r['name']) for r in query(d,'calls')]
    assert not any(y<x and n.startswith('TLF ') for x,y,_,n in raw)
    detailed=any(n.startswith('TLF ') for _,_,_,n in raw)
    levels.add((detailed,any(n=="TLF content" for _,_,_,n in raw)))
    events=collections.defaultdict(dict)
    for x,y,h,n in raw:
        if n.startswith('TL '):
            _,i,k,v=n.split()
            if k!='draw' or int(v):events[int(i)].setdefault(k,(x,int(v)))
    results=[]
    for turn in range(3,15):
        ev=events[turn]
        a,b=ev['command'][0],ev['draw'][0]
        assert ev['centered'][1]==ev['entry'][1]
        spans=[(x,y,h,n) for x,y,h,n in raw if y>a and x<b and (h<0 or n in owner or n in labels)]
        # Include the actual time between app measurement markers as a separate phase.
        spans.append((ev['measuring'][0],ev['measure'][0],999,'child'))
        ticks=sorted({a,b}|{v for x,y,_,_ in spans for v in (x,y) if a<v<b})
        r=collections.Counter()
        for lo,hi in zip(ticks,ticks[1:]):
            live=[(h,n) for x,y,h,n in spans if x<=lo and hi<=y]
            if not any(n in owner for h,n in live):continue
            dt=(hi-lo)/1e6
            stage=max((v for v in live if v[0]>=0),default=(0,'other'))[1]
            phase='child' if stage=='child' else labels.get(stage,'owner')
            r[phase]+=dt
            r['total']+=dt
            if (-1,'Running') not in live:r['offCPU']+=dt
        assert r['total']>0 and r['compose']>0
        if detailed:assert sum(n=='TLF slot' for x,y,h,n in spans)==3
        r['compositionTotal']=sum(r[k] for k in ('provider','saveable','content','compose'))
        r['slots']=sum(r[k] for k in ('slot','reclaim','retire','lazy'))
        r['paging']=sum(r[k] for k in ('policy','geometry','publish','page'))
        r['placement']=r['placePage']+r['subPlace']
        r['otherLayout']=r['owner']+r['parent']+r['subMeasure']
        assert abs(r['total']-sum(r[k] for k in ('compositionTotal','slots','paging','placement','otherLayout','child','apply')))<1e-5
        r['turn']=turn
        r['defer']=ev['deferred'][1]
        groups[r['defer']].append(r)
        results.append(r)
    with (d/'cost.csv').open('w',newline='') as f:
        out=csv.DictWriter(f,fieldnames=sorted(set().union(*results)))
        out.writeheader()
        out.writerows(results)
omit=set()
if len(levels)>1:
    if len({d for d,c in levels})>1:
        raise ValueError('Analyze plain and instrumented runs separately')
    omit={'compose','provider','saveable','content'}
for defer,rows in groups.items():
    print('deferred' if defer else 'immediate',len(rows),'median layout',round(st.median(r['total'] for r in rows),3),
          'means',{k:round(st.mean(r[k] for r in rows),3) for k in sorted(set().union(*rows)-{'turn','defer'}-omit)})
