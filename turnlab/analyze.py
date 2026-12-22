import csv
import sys
from pathlib import Path
from statistics import median

def report(folder):
    events = list(csv.DictReader((folder/'events.csv').read_text().splitlines()))
    lines = (folder/'frames.txt').read_text().splitlines()
    if any(e['event']=='delta' for e in events):
        import struct
        print("step  delta/consumed/actual pixels (last turn)    median scrollBy CPU ms")
        def px(e):
            return struct.unpack('f',struct.pack('i',int(e['value'])))[0]
        for step in range(sum(e["turn"]=="3" and e["event"]=="delta" for e in events)):
            cost=[]
            for t in range(3,int(events[-1]['turn'])+1):
                es=[e for e in events if int(e['turn'])==t]
                delta,taken,pos=[[e for e in es if e['event']==k][step] for k in ('delta','consumed','offset')]
                cost.append((int(taken['cpu'])-int(delta['cpu']))/1e6)
            print(step+1, round(px(delta),3), round(px(taken),3), pos['value'], round(median(cost),3))
        return
    header = next(s for s in lines if s.startswith('Flags,')).split(',')
    frames = [dict(zip(header,map(int,s.rstrip(',').split(',')))) for s in lines if s.startswith('0,')]
    rows = []
    callbacks = []
    draw_cpu = []
    assert len(events) < 60000, 'Event buffer filled. Reduce count or duration.'
    assert events
    start = 1 if '--warmups' in sys.argv else 3
    for turn in range(start, int(events[-1]['turn'])+1):
        es = [(e['event'], int(e['ns']), int(e['cpu']), int(e['value'])) for e in events if int(e['turn'])==turn]
        def first(name, moved=False):
            return next((e for e in es if e[0]==name and (not moved or e[3])), None)
        command = first('command')
        moved = first('offset', True)
        draw = first('draw', True)
        assert command and draw and first('end')[3]
        def dt(e, index=1):
            return (e[index]-command[index])/1e6 if e else None
        frame = next((f for f in frames if f['PerformTraversalsStart'] <= draw[1] <= f['SyncQueued']), None)
        def stamp(key):
            if frame and 0 < frame[key]-command[1] < 2e9:
                return (frame[key]-command[1])/1e6
        clock = [e for e in es if e[0]=='clock']
        middle = [e[1] for e in es if e[0]=='draw' and 100 <= dt(e) <= 600]
        gaps = [(b-a)/1e6 for a,b in zip(middle,middle[1:])]
        draw_cpu.append(dt(draw,2))
        row = [dt(first(k)) for k in ('launch','entry','wait','vsync','clock')]
        row += [dt(first("motion")),sum(e[1]<=moved[1] for e in clock) if moved else None,dt(moved),dt(moved,2),dt(first('observed')),dt(draw),
                stamp('FrameCompleted'),stamp('DisplayPresentTime'),median(gaps) if gaps else None,max(gaps, default=None)]
        rows.append(row)
        if first('up'):
            print('turn',turn,'UP to command (uptime ms)', command[3]-first('up')[3])
        if clock:
            offsets = [e for e in es if e[0] in ('offset','exit')]
            assert len(clock)==len(offsets)
            callbacks.append([(b[2]-a[2])/1e6 for a,b in zip(clock,offsets)])
            waits = [e for e in es if e[0]=='wait']
            spans = [(a,b) for a,b in zip(waits,clock) if moved and b[1]<=moved[1]]
            wall,cpu = [sum(b[i]-a[i] for a,b in spans)/1e6 for i in (1,2)]
            row.extend([wall,cpu] if moved else [None,None])
        else:
            row.extend([None,None])
    print(folder, 'ms since command, CPU through first rounded pixel, middle draw gaps')
    print('Median UI CPU through first rounded draw', round(median(draw_cpu),2))
    print(' id  launch   entry    wait   vsync   clock  motion  clocks   pixel     CPU observe    draw    done present     gap  maxGap waitSum waitCPU')
    def line(label, row):
        print(label, *[f'{v:7.2f}' if v is not None else '      -' for v in row])
    for i,r in enumerate(rows,start): line(f'{i:3}',r)
    line('med',[median(col) if None not in col else None for col in zip(*rows)])

    if callbacks:
        print('Median UI CPU ms inside callbacks 1-4', '(with read)' if moved else '(no read)',
              [round(median(c),2) for c in list(zip(*callbacks))[:4]])

for arg in sys.argv[1:]:
    if arg != '--warmups':
        report(Path(__file__).parent/'build'/arg)
