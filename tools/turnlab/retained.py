"""Turn Lab. Only pass accepted Release queue tickets. Group same cadence/route."""
from path import root, query, read_capture
import io,csv,sys,statistics as st,collections,re,math
bins=collections.defaultdict(list)
def pct(vals,p):
    return sorted(vals)[math.ceil(len(vals)*p)-1]
replay = sys.argv[1:] == ['--evidence']
numbers = [str(i) for i in range(2223, 2232)] if replay else sys.argv[1:]
def export(folder, name):
    if not replay:
        return query(folder, name)
    with (folder / (name + '.csv')).open(newline='') as f:
        return list(csv.DictReader(f))

for number in numbers:
    d=root/('evidence' if replay else 'build')/number
    config=(d/'run.txt').read_text()
    mode=re.search("mode='(.*?)'",config)[1]
    ms=int(re.search(r' ms=(\d+)',config)[1])
    assert 'release=True' in config and 'stress=False' in config
    frames,groups=read_capture(d)
    shown={int(r['vid']):int(r['shown']) for r in export(d,'display')}
    cpu=[(int(r['start_ns']),int(r['duration_ns']),r['kind']) for r in export(d,'pager_cpu')]
    def work(a,b,kind=None):
        return sum(max(0,min(t+dur,b)-max(t,a)) for t,dur,k in cpu if (not kind or k==kind) and a<=t+dur and t<b)/1e6
    rows=[]
    mem=int(re.search(r'TOTAL PSS:\s+(\d+)',(d/'memory.txt').read_text())[1])
    print(number,'PSS KiB',mem)
    if 'predict=True' in config:mode+='-predict'
    source='tap' if 'inject=True' in config else 'timer'
    for i,ev in groups.items():
        if i<3:continue
        def first(k):
            return next(w for n,w,c,v in ev if n==k)
        a=first('command')
        b=a+1_000_000_000
        up=next((v for n,w,c,v in ev if n=='up'),None)
        # Match the injection timestamp to the uptime sample at the command.
        elapsed=next(v for n,w,c,v in ev if n=='command')-up if up is not None else None
        assert max(t for t,_,_ in cpu)>a and a<first('end')<b
        target=1+sum(1 if j%6<3 else -1 for j in range(i-2))
        assert not any(n=='miss' for n,*_ in ev)
        binds=[w for n,w,c,v in ev if n=='bind']
        residents=[w for n,w,c,v in ev if n=='resident']
        if mode=='retained':
            assert len(binds)==len(residents)<=1
            created=[v for n,w,c,v in ev if n=='create']
            assert len(created)==len(binds)
            assert all(abs(v%100-target)==1 for v in created)
            for k in ('measure','place'):
                assert [v for n,w,c,v in ev if n==k]==created
            assert all(w<b for w in residents)
            assert any(n=='visible' and v==target<<32 for n,w,c,v in ev)
        fs=sorted([f for f in frames.values() if a<=f['SyncQueued']<b],key=lambda f:f['SyncQueued'])
        draws=[(w,abs(v)) for n,w,c,v in ev if n=='draw' and w<b]
        seen=[]
        for w,v in draws:
            f=next((f for f in fs if f['PerformTraversalsStart']<=w<=f['SyncQueued']),None)
            if not f:continue
            p=shown.get(f['FrameTimelineVsyncId'])
            if p and v:
                assert f['SyncQueued']<p<b
                seen.append((p,v,f))
        assert seen and (seen[-1][1]==1008 or (draws[-1][1]==1008 and fs[-1]['FrameTimelineVsyncId'] not in shown)),(number,i,len(seen),len(fs))
        assert all(w>=fs[0]['PerformTraversalsStart'] for w,v in draws if v)
        def hit(v):
            return (next((p for p,x,f in seen if x>=v),a)-a)/1e6 or None
        end=next((j for j,(_,v,_) in enumerate(seen) if v==1008),len(seen)-1)
        gaps=[(y[0]-x[0])/1e6 for x,y in zip(seen[:end],seen[1:end+1])]
        late=[f for f in fs if f['FrameCompleted']>f['FrameDeadline']]
        firstframe=seen[0][2]
        endframe=seen[end][2]
        assert seen[0][2]==next(f for f in fs if any(v and f['PerformTraversalsStart']<=w<=f['SyncQueued'] for w,v in draws))
        if mode=='retained' and binds and not ms:
            assert binds[0]>firstframe['SyncQueued']
        prep=[f for f in fs if binds and f['SyncQueued']>=binds[0] and f['PerformTraversalsStart']<=residents[0]+8_333_333]
        r=dict(bindVsDisplay=(binds[0]-seen[0][0])/1e6 if binds else None,
            upToFirst=elapsed+hit(1) if elapsed is not None else None,
            prepWorst=max(((f['FrameCompleted']-f['IntendedVsync'])/1e6 for f in prep),default=None),
            firstUI=work(a,firstframe['SyncQueued'],'ui'),
            lastDone=(fs[-1]['FrameCompleted']-a)/1e6,
            ticket=number,turn=i,first=hit(1),px100=hit(100),full=hit(1008),
            cpu=work(a,b),ui=work(a,b,'ui'),rt=work(a,b,'rt'),after=work(seen[end][0],b) if hit(1008) else None,
            peakUI=max(work(x,x+8_333_333,'ui') for x in range(a,b,8_333_333)),
            worstFrame=max(f['FrameCompleted']-f['IntendedVsync'] for f in fs)/1e6,
            late=len(late),firstLate=int(firstframe in late),tailLate=sum(f['SyncQueued']>endframe['SyncQueued'] for f in late),
            frames=len(fs),extra=len(fs)-fs.index(endframe)-1,unlinked=sum(f['FrameTimelineVsyncId'] not in shown for f in fs),
            created=sum(n=='create' for n,*_ in ev),bind=(binds[0]-a)/1e6 if binds else None,
            ready=(residents[0]-a)/1e6 if residents else None,
            worstGap=max(gaps,default=0),gaps=gaps)
        rows.append(r)
        bins[mode,ms,source].append(r)
    out=io.StringIO(newline='')
    writer=csv.DictWriter(out,fieldnames=rows[0])
    writer.writeheader()
    writer.writerows(rows)
    result=d/'retained.csv'
    if replay:
        if list(csv.reader(out.getvalue().splitlines())) != list(csv.reader(result.read_text().splitlines())):
            raise ValueError(f'Different per-turn results in {number}')
    else:
        result.write_text(out.getvalue(),newline='')
for key,rows in bins.items():
    print(key,len(rows))
    for k in ('upToFirst','first','firstUI','bindVsDisplay','prepWorst','lastDone','px100','full','cpu','ui','rt','after','peakUI','worstFrame','bind','ready','worstGap','gaps'):
        vals=[r[k] for r in rows if r[k] is not None] if k!='gaps' else [v for r in rows for v in r[k]]
        if vals:print(k,len(vals),*(round(x,2) for x in (st.median(vals),pct(vals,.95),max(vals),st.mean(vals))))
    print({k:sum(r[k] for r in rows) for k in ('late','firstLate','tailLate','frames','extra','created','unlinked')})
    if vals:print(len(vals),'gaps,',sum(x>12.5 for x in vals),'over 12.5')
