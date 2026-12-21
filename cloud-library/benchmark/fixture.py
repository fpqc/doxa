"""Stage copies under an empty local benchmark directory. Never modify source books."""
import hashlib
import json
from pathlib import Path
import sys
from zipfile import ZipFile

source, target = map(Path, sys.argv[1:])
books = sorted(source.glob("pg*.epub"), key=lambda p: (p.stat().st_size, p.name))
assert len(books) >= 500
target.mkdir(parents=True, exist_ok=False)
ids = []
total = 0
for i in range(500):
    book = books[(2 * i + 1) * len(books) // 1000]
    with ZipFile(book) as epub:
        assert epub.read("mimetype").strip() == b"application/epub+zip"
    data = book.read_bytes()
    key = hashlib.sha256(data).hexdigest()
    path = target / "books" / "doxa-v1" / key
    path.mkdir(parents=True)
    (path / "content").write_bytes(data)
    (path / "book.json").write_text(json.dumps(dict(
        id=key, name=book.name, title=book.stem, author="Project Gutenberg",
        format="EPUB", size=len(data))), encoding="utf8")
    ids.append(key)
    total += len(data)
manifest = ("\n".join(ids) + "\n").encode()
(target / "ids").write_bytes(manifest)
print(len(books), len(ids), total, hashlib.sha256(manifest).hexdigest())
