"""Window presentation proxy for Fast, after a successful 12-pair queue run."""
import argparse
import csv
from io import StringIO
from math import ceil
from pathlib import Path
import re
from statistics import median
import subprocess


def stats(values):
    ordered = sorted(values)
    return [round(v, 2) for v in (median(values), ordered[ceil(.95 * len(values)) - 1],
                                   ordered[ceil(.99 * len(values)) - 1], max(values))]


def analyze(tp, directory, mode):
    gfx = (directory / (mode + '.txt')).read_text()
    pid = int(re.search(r'pid (\d+) \[io.github.fpqc.doxa.fast\]', gfx)[1])
    releases = f"""
    WITH releases AS (
      SELECT s.ts AS up FROM slice s JOIN thread_track t ON t.id=s.track_id
      JOIN thread th USING(utid)
      WHERE th.tid={pid} AND s.name LIKE 'dispatchInputEvent MotionEvent UP %'
    )"""
    sql = releases + """, frames AS (
      SELECT a.ts AS started,d.ts+d.dur AS presented
      FROM actual_frame_timeline_slice a JOIN actual_frame_timeline_slice d
        ON d.display_frame_token=a.display_frame_token AND d.surface_frame_token IS NULL
      WHERE a.layer_name LIKE '%io.github.fpqc.doxa.fast/io.github.fpqc.doxa.MainActivity#%'
        AND d.dur>0 AND a.dur>0 AND a.present_type NOT LIKE '%Dropped%'
        AND d.present_type NOT LIKE '%Dropped%'
    )
    SELECT DISTINCT up, presented FROM releases LEFT JOIN frames
      ON started>=up AND presented BETWEEN up AND up+600000000
    ORDER BY up,presented
    """
    output = subprocess.check_output([tp, 'query', '--no-agent', directory / (mode + '.pftrace'), sql], text=True)
    turns = {}
    for row in csv.DictReader(StringIO(output)):
        turns.setdefault(int(row['up']), []).append(int(row['presented']))
    assert len(turns) == 24 and all(len(v) > 1 for v in turns.values()), mode
    assert all(b - a > 600_000_000 for a, b in zip(turns, list(turns)[1:]))
    first = [(v[0]-up)/1e6 for up, v in turns.items()]
    intervals = [(b-a)/1e6 for v in turns.values() for a,b in zip(v,v[1:])]
    print(mode, 'release to window', stats(first), 'interval', stats(intervals),
          'gfxinfo', re.search(r'Janky frames: (\d+)', gfx)[1], '/',
          re.search(r'Total frames rendered: (\d+)', gfx)[1])

    markers = ('postAndWait', 'AndroidOwner:draw', 'Compose:recompose',
               'AndroidOwner:measureAndLayout', 'TextAnnotatedStringNode:measure',
               'Constructing StaticLayout')
    sql = releases + f"""
    SELECT s.name AS marker, s.dur / 1e6 AS ms FROM slice s
    JOIN thread_track t ON t.id=s.track_id JOIN thread th USING(utid)
    JOIN releases ON s.ts BETWEEN up+80000000 AND up+300000000
    WHERE th.tid={pid} AND s.dur>=0 AND s.name IN {markers}
    """
    output = subprocess.check_output([tp, 'query', '--no-agent', directory / (mode + '.pftrace'), sql], text=True)
    slices = list(csv.DictReader(StringIO(output)))
    for name in markers:
        durations = [float(row['ms']) for row in slices if row['marker'] == name]
        print(name, len(durations), stats(durations) if durations else '')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('trace_processor', type=Path)
    parser.add_argument('directory', type=Path)
    args = parser.parse_args()
    print('Milliseconds: median, p95, p99, max')
    for mode in ('standard', 'Slide', 'Classic', 'Rolling'):
        analyze(args.trace_processor, args.directory, mode)
