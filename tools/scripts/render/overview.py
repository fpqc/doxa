"""Analyze a completed Fast pair trace after zero exit and matching queue SUCCESSFUL."""
import argparse
import csv
from io import StringIO
from math import ceil
from pathlib import Path
from statistics import median
import subprocess


def summarize(values):
    assert values
    ordered = sorted(values)
    return round(median(ordered), 3), round(ordered[ceil(.95 * len(values)) - 1], 3), round(max(ordered), 3)


def read(tp, path):
    query = Path(__file__).with_suffix('.sql')
    text = subprocess.check_output([tp, 'query', '--no-agent', '-f', query, path], text=True)
    rows = list(csv.DictReader(StringIO(text)))
    # Exclude edge requests whose 300 ms window was cut short, then require
    # alternating markers for every complete pair inside the trace.
    if rows and rows[0]['name'] == 'CC.exitOverview':
        rows.pop(0)
    rows = [r for r in rows if int(r['remaining_ns']) >= 300_000_000]
    assert rows, path
    for i, row in enumerate(rows):
        assert row['name'] == ('CC.enterOverview' if i % 2 == 0 else 'CC.exitOverview')
    path.with_suffix('.csv').write_text(text)
    return rows[:len(rows) // 2 * 2]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('trace_processor', type=Path)
    parser.add_argument('directory', type=Path, nargs='+')
    args = parser.parse_args()
    rows = []
    files = set()
    for directory in args.directory:
        for path in sorted(directory.glob('overview*.pftrace')):
            assert path.resolve() not in files
            files.add(path.resolve())
            sample = read(args.trace_processor, path)
            print(path, len(sample)//2, 'complete pairs')
            rows.extend(sample)
    assert len(rows) >= 400, f'Only {len(rows)//2} pairs'
    for name in ['CC.enterOverview', 'CC.exitOverview']:
        subset = [r for r in rows if r['name'] == name]
        print(name, len(subset), 'requests')
        for key in ['commit_ms', 'first_window_ms', 'displays', 'window_jank']:
            measured = [float(r[key]) for r in subset if r[key] not in ('', '[NULL]')]
            print(key, len(measured), 'median, p95, max', summarize(measured) if measured else 'unavailable')
        print('janky linked displays', sum(int(r['window_jank']) for r in subset), 'of', sum(int(r['displays']) for r in subset))
        print('without a linked display', sum(int(r['displays']) == 0 for r in subset))


if __name__ == '__main__':
    main()
