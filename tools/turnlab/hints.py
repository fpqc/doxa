"""Analyze accepted TurnLab hint tickets. Times in milliseconds."""
import csv, math, re, sys
from statistics import median, mean
from path import read_capture, root, query

def extract(ticket):
    folder = root/'build'/ticket
    config = (folder/'run.txt').read_text()
    arm = re.search("hints='(.*?)'", config)[1]
    apk = config.split('sha256=')[1].strip()
    assert all(k in config for k in ['release=True','ms=0,','lean=True','inject=True','window=1','count=12'])
    frames, groups = read_capture(folder)
    shown = {int(r['vid']):int(r['shown']) for r in query(folder,'display')}
    spans = query(folder,'step_cost')
    runs = [(int(r['ns']),int(r['ns'])+int(r['dur']),int(r['cpu'])) for r in spans if r['kind']=='running']
    def core(ns):
        return next((c for a,b,c in runs if a<=ns<b),-1)
    for turn,events in groups.items():
        if turn<3:continue
        ev = {}
        for name,time,cpu,value in events:
            ev.setdefault(name,(time,cpu,value))
        def at(k):return ev[k][0]
        def val(k):return ev[k][2]
        for k,needed in [('downHint',arm in ('both','down')),('upHint',arm in ('both','up')),('reported',arm!='baseline')]:
            assert (k in ev)==needed and (not needed or val(k)==0),(ticket,turn,k,ev.get(k))
        assert abs(val('end'))==1008 and val('end')==val('draw')
        draw=at('draw')
        f,=[f for f in frames.values() if f['PerformTraversalsStart']<=draw<=f['SyncQueued']]
        vid=f['FrameTimelineVsyncId']
        p=shown[vid]
        if "held=True" in config:
            assert val("downTime")==val("down")
            assert abs(val("up")-val("down")-(60,90,120)[turn%3])<=15
        assert at('command')<draw<f['SyncQueued']<p<draw+500_000_000
        layouts=[(int(r['ns']),int(r['dur'])) for r in spans if r['kind']=='AndroidOwner:measureAndLayout'
                 and at('mutate')<=int(r['ns'])<at('mutated')]
        (start,dur),=layouts
        assert start+dur<=at('mutated') and start<at('create')<start+dur
        def busy(mincpu):
            return sum(max(0,min(start+dur,b)-max(start,a)) for a,b,c in runs if c>=mincpu)
        assert busy(0)>0 and core(start)>=0
        assert all(core(at(k))>=0 for k in ('down','receipt','mutate','create'))
        assert at('down')<at('receipt')<=at('command')<start
        assert f['SyncQueued']<=f['GpuCompleted']<=p
        after = [max(a,at('receipt')) for a,b,c in runs
                 if c>=4 and b>at('receipt') and a<start+dur]
        migration = (min(after)-at('receipt'))/1e6 if after else ''
        yield dict(ticket=ticket,arm=arm,turn=turn,hold=val('up')-val('down'),
                   firstFastAfterReceipt=migration,
                   down=core(at('down')),up=core(at('receipt')),mutation=core(at('mutate')),
                   layout=core(start),create=core(at('create')),fastShare=round(busy(4)/busy(0),4),
                   layoutMs=dur/1e6,layoutCPU=busy(0)/1e6,entryMs=round(start/1e6-val('up'),6),
                   upReceipt=round(at('receipt')/1e6-val('up'),6),
                   upSync=round(f['SyncQueued']/1e6-val('up'),6),
                   upGPU=round(f['GpuCompleted']/1e6-val('up'),6),
                   upVsync=round(f['IntendedVsync']/1e6-val('up'),6),
                   gpuWait=(p-f['GpuCompleted'])/1e6,
                   upEnd=round(at('end')/1e6-val('up'),6),
                   upDisplay=round(p/1e6-val('up'),6),commandDisplay=(p-at('command'))/1e6,
                   late=int(f['FrameCompleted']>f['FrameDeadline']),vid=vid,
                   downCost=(at('downHint')-at('down'))/1e6 if 'downHint' in ev else '',
                   upCost=(at('upHint')-at('command'))/1e6 if 'upHint' in ev else '',apk=apk)

def report(rows):
    for arm in ('baseline','down','up','both'):
        group=[r for r in rows if r['arm']==arm]
        if not group:continue
        def col(k):return [float(x[k]) for x in group if x[k]!='']
        print(arm,len(group),'holds',min(col('hold')),median(col('hold')),max(col('hold')),
              'fastUP/mut/layout/create',*[sum(x>=4 for x in col(k)) for k in ['up','mutation','layout','create']],
              'avgFast',round(mean(col('fastShare')),2),'late',sum(col('late')),
              'medians',{k:round(median(col(k)),3) for k in ['layoutMs','upEnd','upSync','upGPU','upDisplay','commandDisplay','downCost','upCost'] if col(k)})
        print('means', {k:round(mean(col(k)),3) for k in ['upReceipt','upEnd','upSync','upGPU','gpuWait','upDisplay']},
              'p90',round(sorted(col('upDisplay'))[math.ceil(.9*len(group))-1],3))
        slow = [r for r in group if int(r['up'])<4]
        print('slow at receipt',len(slow),'fast by layout entry',sum(int(r['layout'])>=4 for r in slow))
if __name__=='__main__':
    if sys.argv[1]=='--replay':
        with (root/'evidence'/sys.argv[2]).open(newline='') as f:
            rows=list(csv.DictReader(f))
    else:
        rows=[]
        for number in sys.argv[1:]:
            data=list(extract(number))
            assert len(data)==12
            with (root/'build'/number/'hints.csv').open('w',newline='') as f:
                w=csv.DictWriter(f,fieldnames=data[0])
                w.writeheader()
                w.writerows(data)
            rows.extend(data)
    assert len(set(r['apk'] for r in rows))==1
    report(rows)
