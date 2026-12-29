import csv,statistics as st,sys
from pathlib import Path
root=Path(__file__).resolve().parent/'build'
for n in sys.argv[1:]:
    d=root/n
    read=lambda k:list(csv.DictReader((d/(k+'.csv')).open()))
    paths=read('path')
    detail=read('detail')
    rows=[]
    for p in paths:
        t=p['turn']
        s=[x for x in detail if x['turn']==t]
        def dur(prefix,lo=-100,hi=1000):
            return sum(float(x['ms']) for x in s if x['name'].startswith(prefix) and lo<=float(x['elapsed'])<hi)
        g=float(p['GpuCompleted'])
        r=dict(id=t,up=float(p.get('input','nan')),down=dur('dispatchInputEvent MotionEvent DOWN'),touch=dur('AndroidOwner:onTouch',hi=0),
               draw=float(p['draw']),rt=dur('DrawFrames '+p['vid']),gpu=g,present=float(p['p1']),after=float(p['p1'])-g,
               jit=dur('JIT compiling',0,float(p['draw'])),binder=dur('binder transaction',0,float(p['draw'])))
        if 'mutate' in p:
            a,b=map(float,(p['mutate'],p['mutated']))
            for name,pattern in [('layout','AndroidOwner:measureAndLayout'),('compose','Compose:recompose'),('apply','Compose:applyChanges')]:
                r[name]=dur(pattern,a,b)
        rows.append(r)
    print(n,{k:round(st.median(r[k] for r in rows),2) for k in rows[0] if k!='id'})
    if n=='2177':
        for r in sorted(rows,key=lambda r:r['present']):print(*[round(x,2) if type(x)==float else x for x in r.values()])
