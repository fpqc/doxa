from path import root,query
from statistics import median,mean
from collections import defaultdict,Counter
import csv,sys
groups=defaultdict(list)
for n in sys.argv[1:]:
 d=root/'build'/n
 read=lambda k:list(csv.DictReader((d/(k+'.csv')).open()))
 ss=query(d,'stages')
 detail=query(d,'detail')
 for row in read('paired'):
    t=row['turn']
    s=next(x for x in ss if x['id']==t)
    key='AndroidOwner:onMeasure' if int(row['defer']) else 'AndroidOwner:measureAndLayout'
    layout=next(x for x in detail if x['turn']==t and x['name']==key)
    groups[row['defer']].append(dict(start=float(layout['elapsed']),core=layout['core'],mhz=float(layout['mhz']),
       run=float(s['running']),runnable=float(s['runnable']),sleep=float(s['sleep']),blocked=float(s['blocked'])))
for k,rs in groups.items():
 print('defer',k,len(rs),Counter(r['core'] for r in rs),{key:round(median(r[key] for r in rs),3) for key in rs[0] if key!='core'})
