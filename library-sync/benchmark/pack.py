"""Build one immutable test pack from the v2 batch. Compare warm reads in the same process."""
from pathlib import Path
from hashlib import sha256
from time import perf_counter
from statistics import median
import struct
import sys

root = Path(sys.argv[1])
base = root / "books/batch/doxa-v2"
keys = (root / "batch.ids").read_text().splitlines()
assert len(keys) == len(set(keys)) == 500
paths = [base / "objects" / key[:2] / key[2:] for key in keys]
packs = base / "packs"
packs.mkdir()
index = bytearray()
temp = packs / "staging"
with temp.open("xb") as output:
    for key, path in zip(keys, paths):
        data = path.read_bytes()
        assert sha256(data).hexdigest() == key
        index.extend(bytes.fromhex(key) + struct.pack(">QQ", output.tell(), len(data)))
        output.write(data)
key = sha256(index).hexdigest()
pack = packs / (key + ".pack")
temp.rename(pack)
(packs / (key + ".idx")).write_bytes(index)
(root / "pack.id").write_text(key)
spans = list(struct.iter_unpack(">32sQQ", index))
print(key, len(index), pack.stat().st_size)

def read(indices, layout, gap=0):
    if layout == "loose":
        return sum(len(paths[i].read_bytes()) for i in indices), len(indices)
    runs = []
    for i in indices:
        _, start, size = spans[i]
        if runs and start - runs[-1][1] <= gap and start + size - runs[-1][0] <= 4*1024*1024:
            runs[-1][1] = start + size
        else:
            runs.append([start, start + size])
    total = 0
    with pack.open("rb") as f:
        for start, end in runs:
            f.seek(start)
            data = f.read(end-start)
            assert len(data) == end-start
            total += len(data)
    return total, len(runs)

for name, indices in [("all", range(500)), ("sparse", range(0, 500, 10))]:
    for mode, gap in [("loose", 0), ("packed", 0), ("packed", 1024*1024)]:
        read(indices, mode, gap)
        times = []
        for _ in range(5):
            before = perf_counter()
            size, runs = read(indices, mode, gap)
            times.append((perf_counter() - before)*1000)
        print(name, mode, gap, "bytes", size, "runs", runs, "median_ms", round(median(times), 2))
