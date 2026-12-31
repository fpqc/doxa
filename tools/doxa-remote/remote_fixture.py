"""Shared synthetic book and wire fixtures. No argv, executable or store required."""
import hashlib
import json
import struct
import uuid


def sha(data):
    return hashlib.sha256(data).hexdigest()


def encode(value, *, ensure_ascii=True):
    return json.dumps(value, ensure_ascii=ensure_ascii, sort_keys=True, separators=(",", ":")).encode()


def frame(header, body=b""):
    return struct.pack(">I", len(header)) + header + body


def uid():
    return str(uuid.uuid4())


def v7():
    # Version bits only. Tests that need ordered IDs supply their own sequence.
    value = uid()
    return value[:14] + "7" + value[15:]


library, op = uid(), uid()
generation = v7()
data = b"synthetic" * 103
h = sha(data)
record = encode(dict(schema=3, libraryId=library, generationId=generation,
                     sha256=h, length=len(data), originalFilename="secret.epub",
                     importedAtMillis=3, format="epub", metadata={"title": "secret"},
                     provenance=dict(kind="local", id="opaque"), predecessorTombstoneDigest=None))
scope = dict(action="publish", sha256=h, length=len(data), generationId=generation,
             recordDigest=sha(record), predecessorTombstoneDigest=None, expectedRevision=0)
ref = dict(kind="content", sha256=h, generationId=generation)
