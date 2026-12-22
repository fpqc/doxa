from present import read_capture
from pathlib import Path
import csv,sys,statistics as st
for n in sys.argv[1:]:
 d=Path('build')/n
 fs,groups=read_capture(d)
 sf={int(r['vid']):int(r['shown']) for r in csv.DictReader((d/'display.csv').open())}
 errors=[]
 for vid,f in fs.items():
    p=f['DisplayPresentTime']
    if vid in sf and f['SyncQueued']<p<f['SyncQueued']+300e6:errors.append((sf[vid]-p)/1e6)
 print(n,len(sf),len(errors),[round(x,3) for x in (min(errors),st.median(errors),max(errors))] if errors else '-')
 for t,es in groups.items():
    if t<3:continue
    a=next(w for k,w,c,v in es if k=='command')
    shots=[]
    for k,w,c,v in es:
        if k!='draw':continue
        f=next((f for f in fs.values() if f['PerformTraversalsStart']<=w<=f['SyncQueued']),None)
        if not f:continue
        vid=f['FrameTimelineVsyncId']
        shown=sf.get(vid)
        incoming=[u for k,b,c,u in es if k=='incoming' and w<=b<=f['SyncQueued']]
        shots.append((v,round((shown-a)/1e6,1) if shown else None,int(f['FrameCompleted']>f['FrameDeadline']),incoming))
    print(t,len(shots),shots[-4:], 'noSF', [x[0] for x in shots if not x[1]],'wrong',sum(v!=inc[-1] for v,p,l,inc in shots if inc and abs(v)<1008))
