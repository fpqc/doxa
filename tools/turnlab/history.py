from pathlib import Path
import statistics as st
for test in (1958,1974):
    starts=[]
    for f in (Path(__file__).resolve().parents[1]/'build/fast').glob(f'edge{test}-*.txt'):
        for pair in f.read_text().split('ENDPAIR')[:3]:
            lines=max(pair.split('---PROFILEDATA---')[1::2],key=len).strip().splitlines()
            prev=0
            turns=[]
            for line in lines[1:]:
                r=dict(zip(lines[0].split(','),map(int,line.strip(',').split(','))))
                if r['IntendedVsync']-prev>100e6:
                    turns.append(((r['FrameCompleted']-r['IntendedVsync'])/1e6,r['FrameCompleted']>r['FrameDeadline']))
                prev=r['IntendedVsync']
            starts.extend(turns[-2:])
    print(test,len(starts),st.median(x for x,y in starts),sum(y for x,y in starts))
