"""Stage the v2 transfer fixture and two metadata-only discovery fixtures."""
import csv
import gzip
import hashlib
import json
from pathlib import Path
import subprocess
import sys
import uuid

batch_only = sys.argv[5:] == ['--batch-only']
source, target, jar, java = map(Path, sys.argv[1:5])
tap = sys.argv[5:6] == ["--tap"]
books = [] if tap else sorted((source / "epub").glob("pg*.epub"), key=lambda p: (p.stat().st_size, p.name))
assert tap or 500 <= len(books) <= 20000
target.mkdir(parents=True, exist_ok=False)

def fixture(name, rows):
    library = str(uuid.uuid4())
    base = target / "books" / name / "doxa-v2"
    snapshots = base / "catalog" / "snapshots"
    snapshots.mkdir(parents=True)
    (base / "catalog" / "changes").mkdir()
    records = [dict(uuid=str(uuid.uuid5(uuid.UUID(library), b["id"])), revision=b["id"], book=b) for b in rows]
    data = json.dumps(dict(library=library, records=records, applied=[]), ensure_ascii=False).encode()
    packed = subprocess.run([java, "-cp", jar, Path(__file__).with_name("Pack.java")],
                            input=data, stdout=subprocess.PIPE, check=True).stdout
    key = hashlib.sha256(packed).hexdigest()
    for prefix in ("", "backup-"):
        (snapshots / (prefix + key + ".json.zst")).write_bytes(packed)
    (base / "library.json").write_text(json.dumps(dict(schema=2, library=library, base=key)))
    ids = "".join(b["id"]+"\n" for b in rows).encode()
    (target / (name + ".ids")).write_bytes(ids)
    print(name, len(rows), len(data), len(packed), hashlib.sha256(ids).hexdigest(), flush=True)

if tap:
    import shutil
    assert len(sys.argv) == 10
    rows = []
    for label, path in zip(("Small", "Medium", "Large", "Arc"), map(Path, sys.argv[6:])):
        with path.open("rb") as f:
            key = hashlib.file_digest(f, "sha256").hexdigest()
        obj = target / "books/tap/doxa-v2/objects" / key[:2] / key[2:]
        obj.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(path, obj)
        rows.append(dict(id=key, name=label + ".epub", title=label, author="Benchmark",
                         format="EPUB", size=path.stat().st_size))
        print(label, path.name, path.stat().st_size, key)
    assert len(set(b["id"] for b in rows)) == 4
    fixture("tap", rows)
    sys.exit(0)

with gzip.open(source / "catalog.gz", "rt", encoding="utf-8-sig") as f:
    catalog = {row["Text#"]: row for row in csv.DictReader(f) if row["Type"] == "Text"}

def entry(n, key, size):
    row = catalog.get(n, {})
    return dict(id=key, name="pg"+n+".epub", title=row.get("Title") or "pg"+n,
                author=row.get("Authors") or "Project Gutenberg", format="EPUB", size=size)

selected = {(2*i+1)*len(books)//1000 for i in range(500)}
small, full = [], []
for i, p in enumerate(books):
    if batch_only and i not in selected:
        continue
    n = p.stem[2:]
    data = p.read_bytes()
    key = hashlib.sha256(data).hexdigest()
    full.append(entry(n, key, len(data)))
    catalog.pop(n, None)
    if i in selected:
        obj = target / "books" / "batch" / "doxa-v2" / "objects" / key[:2] / key[2:]
        obj.parent.mkdir(parents=True, exist_ok=True)
        obj.write_bytes(data)
        small.append(dict(id=key, name=p.name, title=p.stem, author="Project Gutenberg", format="EPUB", size=len(data)))
assert len(set(b["id"] for b in full)) == len(full)
fixture("batch", small)
if batch_only:
    sys.exit(0)
fixture("full", full)
for n in list(catalog)[:20000-len(full)]:
    full.append(entry(n, hashlib.sha256(("placeholder:"+n).encode()).hexdigest(), 1))
fixture("scale", full)
