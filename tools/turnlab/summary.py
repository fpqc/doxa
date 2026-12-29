import csv,sys,statistics as st
from pathlib import Path
for n in sys.argv[1:]:
    d=Path('build')/n
    rows=list(csv.DictReader((d/'path.csv').open()))
    es=list(csv.DictReader((d/'events.csv').open()))
    for r in rows:
        sub=[e for e in es if e['turn']==r['turn']]
        change=next((e for e in sub if e['event']=='offset' and int(e['value'])),None)
        if change:
            r['clockNum']=sum(e['event']=='clock' and int(e['ns'])<=int(change['ns']) for e in sub)
        r['intercept']=next((e['value'] for e in sub if e['event']=='intercept'),'-')
    for group in sorted(set(r['intercept'] for r in rows)):
        rs=[r for r in rows if r['intercept']==group]
        print(n,group,len(rs),{k:round((sum if k.startswith('late') or k in ('long','lost','invalid') else st.median)(float(r[k]) for r in rs if r.get(k)!=''),2) for k in 'input recognize launch entry clockNum motion px draw drawCPU changeCPU available queue release p1 p8 p100 p1008 late1 late lateEnd lateAfter long lost invalid'.split() if any(r.get(k,'')!='' for r in rs)})
