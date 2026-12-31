"""Publication crash matrix for the fault-test gate. All stores are disposable."""
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile

import remote_fixture as book
from gate_test import call, stage
from link_test import Fixture, packet, public


class Upload:
    def __init__(self, f, duplicate=False):
        self.f = f
        self.op = book.uid()
        self.record = book.record
        self.scope = book.scope
        if duplicate:
            generation = book.v7()
            self.record = book.encode(dict(json.loads(book.record), generationId=generation))
            self.scope = dict(book.scope, generationId=generation, recordDigest=book.sha(self.record))

    def request(self, kind):
        if kind == "stage":
            return packet("stage", dict(kind="content", length=len(book.data), sha256=book.h),
                          operationId=self.op, expectedAccessRevision=1) + book.data
        args = dict(scope=self.scope)
        if kind == "finalize":
            args["finalizeOnly"] = True
        return packet("commit", args, operationId=self.op, expectedAccessRevision=1)

    def trace(self, kind):
        p = subprocess.run([self.f.gate, *self.f.issuer], input=self.request(kind),
                           env=dict(os.environ, DOXA_TRACE="1", SSH_ORIGINAL_COMMAND="false"),
                           capture_output=True, timeout=10, check=True)
        points = [line.split()[1] for line in p.stderr.decode().splitlines()]
        assert points, "requires fault-tests"
        return points

    def stop(self, kind, i):
        self.f.invoke(self.f.issuer, self.request(kind), stop=i)

    def prepare(self):
        for kind, raw in (("content", book.data), ("record", self.record)):
            stage(self.f.gate, self.f.root, self.f.owner, self.op, kind, raw)
        assert self.send("status")["state"] == "verified"

    def send(self, command, **extra):
        return call(self.f.gate, self.f.root, self.f.owner, command,
                    dict(scope=self.scope, **extra), operation=self.op)

    def check(self, state):
        proof = self.send("status")
        assert proof["state"] == state, proof
        if state == "duplicate":
            assert proof["existingGenerationId"] == book.generation
            assert proof["existingRecordDigest"] == book.sha(book.record)
        assert proof == self.send("commit")
        verify(self.f, True)


def verify(f, live):
    result = call(f.gate, f.root, f.owner, "scan", dict(records=True))
    assert result["final"] and result["revision"] in ((2,) if live else (0, 2))
    records = [x["record"] for x in result["entries"] if "record" in x]
    assert records == ([json.loads(book.record)] if live else [])
    if live:
        call(f.gate, f.root, f.owner, "read", book.ref, raw=book.data)


def missing_stage(base, keys, point):
    # A missing destination cannot prove an abort if the staged bytes are also gone.
    f = Fixture(base, sys.argv[1], keys)
    u = Upload(f)
    u.prepare()
    u.stop("commit", point)
    path = f.root / "staging" / u.op
    held = base / "held"
    path.rename(held)
    assert u.send("status")["state"] == "indeterminate"
    call(f.gate, f.root, f.owner, "commit", dict(scope=u.scope, finalizeOnly=True),
         operation=u.op, deny=True)
    assert not (f.root / "operations" / u.op / "receipt.json").exists()
    assert u.send("status")["state"] == "indeterminate"
    held.rename(path)
    assert u.send("commit", finalizeOnly=True)["state"] == "aborted"
    verify(f, False)


def exercise(base, keys, kind, phase=None):
    def setup(index):
        f = Fixture(base / str(index), sys.argv[1], keys)
        if kind == "duplicate":
            winner = Upload(f)
            winner.prepare()
            winner.send("commit")
        u = Upload(f, kind == "duplicate")
        if kind != "stage":
            u.prepare()
        if phase is not None:
            u.stop("commit", phase)
        return u

    points = setup("reference").trace(kind)
    for i in range(len(points)):
        u = setup(i)
        u.stop(kind, i)
        if kind == "stage":
            verify(u.f, False)
            # No intent exists yet. Staging uses exclusive creation, so leave
            # the incomplete attempt untouched and start a fresh operation.
            u = Upload(u.f)
            u.prepare()
        status = u.send("status")
        if kind == "duplicate":
            assert status["state"] in ("verified", "duplicate")
            u.send("commit")
            u.check("duplicate")
            continue
        if kind == "finalize" or status["state"] in ("published", "indeterminate"):
            proof = u.send("commit", finalizeOnly=True)
            if proof["state"] == "aborted":
                assert proof == u.send("status")
                verify(u.f, False)
                continue
        else:
            u.send("commit")
        u.check("complete")
    print(kind, phase if phase is not None else "", len(points), "interruption points passed")
    return points


if __name__ == "__main__":
    assert len(sys.argv) == 2 and __debug__
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        keys = [public(root, str(i)) for i in range(2)]
        exercise(root / "stage", keys, "stage")
        points = exercise(root / "commit", keys, "commit")
        missing_stage(root / "missing", keys, points.index("marked-dirty"))
        exercise(root / "duplicate", keys, "duplicate")
        for phase in ("marked-dirty", "receipt"):
            exercise(root / phase, keys, "finalize", points.index(phase))
