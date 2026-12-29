"""K5 local process control. Supply a Linux helper binary, never a library path.

Use the same executable for v3 and the schema 4 Owner gate. Cold means no
projection, with OS caches uncontrolled. Warm stat checks the bundle token
only. A change forces a full refresh from the pre-publication token.
"""
import argparse
from hashlib import sha256
import json
import os
from pathlib import Path
import struct
import subprocess
import tempfile
import time
import uuid

from k5_native import book, encode, library, sizes


def digest(body):
    return sha256(body).hexdigest()


class Helper:
    def __init__(self, exe, root, schema):
        self.root = root
        self.schema = schema
        self.argv = [exe]
        self.env = os.environ.copy()
        self.metrics = {}
        root.mkdir()
        if schema == 3:
            initial = self.call("init", operation=str(uuid.uuid4()))
        else:
            import gate_test as gate

            gate.book.library = library
            key = gate.grant(str(uuid.uuid4()))
            profile = key["profileId"]
            initial = gate.call(exe, root, None, "init", dict(profileId=profile))
            assert not gate.call(exe, root, None, "grant", key)["active"]
            approval = dict(profileId=profile, grantId=key["grantId"],
                            fingerprint=key["fingerprint"], expectedRevision=0, exclusive=True)
            assert gate.call(exe, root, None, "activate", approval)["access"] == "gated"
            self.argv.extend(gate.device(root, key))
            self.env["SSH_ORIGINAL_COMMAND"] = "false"
            caps = self.call("capabilities")
            assert caps["schema"] == 4 and caps["active"] and caps["rootId"] == initial["rootId"]
            assert all(caps[k] == value for k, value in key.items())
            self.owner = dict(accessModel="users-v1", isOwner=True, role="manager", accessRevision=1)
            assert all(caps[k] == value for k, value in self.owner.items())
        assert initial["libraryId"] == library and initial["revision"] == 0
        self.root_id = initial["rootId"]

    def frames(self, command, args=None, operation=None, body=b""):
        request = dict(protocol="1.0", requestId=str(uuid.uuid4()), libraryId=library,
                       command=command, args=args or {})
        if self.schema == 3:
            request["root"] = str(self.root)
        if operation:
            request["operationId"] = operation
        if self.schema == 4 and command in ("stage", "commit"):
            request["expectedAccessRevision"] = self.owner["accessRevision"]
        header = encode(request)
        packet = struct.pack(">I", len(header)) + header + body
        reply = subprocess.run(self.argv, input=packet, env=self.env, capture_output=True, timeout=120)
        assert reply.returncode == 0, (command, reply.returncode, reply.stdout[:256])
        view = memoryview(reply.stdout)
        if self.metrics:
            self.metrics["calls"] += 1
            self.metrics["sent"] += len(packet)
            self.metrics["received"] += len(view)
            if command == "scan":
                self.metrics["scan_bytes"] = len(view)
        while view:
            length, = struct.unpack(">I", view[:4])
            assert 0 < length <= 65536 and len(view) >= length + 4
            frame = json.loads(bytes(view[4:4+length]))
            view = view[4+length:]
            assert frame["ok"] and frame["protocol"] == "1.0"
            assert frame["requestId"] == request["requestId"]
            if command == "scan":
                self.metrics["scan_frames"] += 1
                assert frame["result"]["final"] == (not view)
            yield frame["result"]

    def call(self, *args, **kwargs):
        result, = self.frames(*args, **kwargs)
        return result

    def stat(self, revision):
        expected = dict(libraryId=library, rootId=self.root_id, revision=revision)
        if self.schema == 4:
            expected.update(self.owner)
        assert self.call("stat") == expected

    def scan(self, expected, revision):
        self.stat(revision)
        count = 0
        last = ""
        for page in self.frames("scan", dict(records=True, stream=True)):
            assert page["revision"] == revision and 0 < len(page["entries"]) <= 128
            for row in page["entries"]:
                h = row["sha256"]
                assert h > last and row["kind"] == "object" and row["sidecars"] is False
                assert row["record"] == expected[h] and row["generationId"] == expected[h]["generationId"]
                if self.schema == 4:
                    assert row["hasMetadata"] is False
                last = h
                count += 1
            cursor = f"objects/{last}.{expected[last]['generationId']}"
            assert page["cursor"] == (None if page["final"] else cursor)
        assert count == len(expected)
        self.stat(revision)

    def publish(self, record, content):
        op = str(uuid.uuid4())
        raw = encode(record)
        for kind, data in (("content", content), ("record", raw)):
            self.call("stage", dict(kind=kind, length=len(data), sha256=digest(data)), op, data)
        scope = dict(action="publish", sha256=record["sha256"], length=len(content),
                     generationId=record["generationId"], recordDigest=digest(raw),
                     predecessorTombstoneDigest=None, expectedRevision=0)
        receipt = self.call("commit", dict(scope=scope), op)
        assert receipt["state"] == "complete" and receipt["recordDigest"] == digest(raw)
        assert receipt["operationId"] == op and receipt["scopeDigest"] == digest(encode(scope))

    def measure(self, books, repeat, phase, method, *args):
        self.metrics = dict(schema=self.schema, books=books, repeat=repeat, phase=phase,
                            calls=0, sent=0, received=0, scan_frames=0, scan_bytes=0)
        start = time.monotonic_ns()
        method(self, *args)
        self.metrics["ms"] = round((time.monotonic_ns() - start) / 1e6, 3)
        print(json.dumps(self.metrics), flush=True)


def compare(exe, path, n, repeats):
    helpers = [Helper(exe, path / f"v{schema}", schema) for schema in (3, 4)]
    expected = {}
    # Seed both stores exactly like k5_native, outside the timed interval.
    for i in range(n):
        record, content = book(i)
        h = record["sha256"]
        expected[h] = record
        for helper in helpers:
            bundle = helper.root / "objects" / (h + "." + record["generationId"])
            bundle.mkdir()
            (bundle / "record.json").write_bytes(encode(record))
            (bundle / "content").write_bytes(content)
    assert len(expected) == n
    for i in range(repeats):
        for helper in helpers[::1 if i % 2 == 0 else -1]:
            helper.measure(n, i + 1, "cold", Helper.scan, expected, 0)
            helper.measure(n, i + 1, "warm_stat", Helper.stat, 0)

    record, content = book(n)
    expected[record["sha256"]] = record
    assert len(expected) == n + 1
    for helper in helpers:
        helper.measure(n, 1, "publish", Helper.publish, record, content)
    for i in range(repeats):
        for helper in helpers[::-1 if i % 2 == 0 else 1]:
            helper.measure(n, i + 1, "changed", Helper.scan, expected, 2)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("helper", type=Path)
    parser.add_argument("--repeats", type=int, default=3)
    parser.add_argument("--sizes", type=int, nargs="+", default=sizes)
    args = parser.parse_args()
    if not __debug__ or args.repeats < 1 or not all(1 <= n <= max(sizes) for n in args.sizes):
        parser.error("Enable assertions, use positive repeats and sizes from 1 to 20000")
    with tempfile.TemporaryDirectory(prefix="k5-gate-", dir=Path.home()) as tmp:
        base = Path(tmp)
        exe = base / ".local/lib/doxa-remote/gate"
        exe.parent.mkdir(parents=True)
        exe.write_bytes(args.helper.read_bytes())
        exe.chmod(0o700)
        print(json.dumps(dict(helper_sha256=digest(exe.read_bytes()), repeats=args.repeats,
                              sizes=args.sizes)), flush=True)
        for n in args.sizes:
            with tempfile.TemporaryDirectory(dir=base) as fixture:
                compare(exe, Path(fixture), n, args.repeats)
