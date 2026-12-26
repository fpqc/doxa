"""Exercise real helper processes. Never accepts a library path."""
import hashlib
import json
import os
from pathlib import Path
import signal
import struct
import subprocess as sp
import sys
import tempfile
import uuid

exe = sys.argv[1:]
assert exe and __debug__
sha = lambda b: hashlib.sha256(b).hexdigest()
encode = lambda x: json.dumps(x, sort_keys=True, separators=(",", ":")).encode()
uid = lambda: str(uuid.uuid4())
library, op = uid(), uid()
generation = str(uuid.UUID(bytes=os.urandom(16), version=4))
generation = generation[:14] + "7" + generation[15:]
data = b"synthetic" * 103
h = sha(data)
record = encode(dict(schema=3, libraryId=library, generationId=generation,
                     sha256=h, length=len(data), originalFilename="secret.epub",
                     importedAtMillis=3, format="epub", metadata={"title": "secret"},
                     provenance=dict(kind="local", id="opaque"), predecessorTombstoneDigest=None))
scope = dict(action="publish", sha256=h, length=len(data), generationId=generation,
             recordDigest=sha(record), predecessorTombstoneDigest=None, expectedRevision=0)
ref = dict(kind="content", sha256=h, generationId=generation)


def packet(cmd, args=None, body=b"", **extra):
    req = dict(protocol="1.0", requestId=uid(), command=cmd, args=args or {},
               root=str(root), libraryId=library)
    if cmd in ("init", "stage", "commit", "status", "event append", "delete", "cleanup"):
        req["operationId"] = op
    req.update(extra)
    b = encode(req)
    return struct.pack(">I", len(b)) + b + body


def invoke(b, error=False, flags=(), **env):
    p = sp.run(exe + list(flags), input=b, capture_output=True, timeout=10,
               env={**os.environ, **env})
    assert b"secret" not in p.stderr and b"secret" not in p.stdout[:4]
    size, = struct.unpack(">I", p.stdout[:4])
    header = json.loads(p.stdout[4:4+size])
    assert header["ok"] == (p.returncode == 0) == (not error), (p, header)
    return header.get("result", header), p.stdout[4+size:], p.stderr


def call(*a, **kw):
    return invoke(packet(*a, **kw))[0]


def setup(path):
    global root
    root = path
    root.mkdir()
    call("init")
    call("init")
    for kind, content in [("content", data), ("record", record)]:
        call("stage", dict(kind=kind, length=len(content), sha256=sha(content)), content)
    assert call("status", dict(scope=scope))["state"] == "verified"


def live():
    return root / "objects" / (h+"."+generation) / "content"


def check():
    assert sha(live().read_bytes()) == h
    assert call("hash", ref)["sha256"] == h
    assert invoke(packet("read", ref))[1] == data
    assert call("stat")["revision"] == 2
    assert call("scan")["entries"][0]["kind"] == "object"
    receipt = call("status", dict(scope=scope))
    assert receipt["state"] == "complete" and receipt["recordDigest"] == sha(record)
    assert receipt["predecessorTombstoneDigest"] is None
    assert call("commit", dict(scope=scope)) == receipt
    assert sha(live().read_bytes()) == h


def basic(base):
    setup(base / "normal")
    call("commit", dict(scope=scope))
    check()
    for b in [packet("stat", extra=True), packet("stat", requestId="../bad"),
              packet("stat", libraryId=uid()), packet("stat", protocol="2"),
              packet("stat", root=str(root)+"/../normal"), packet("stat", root="/\n"),
              packet("read", dict(ref, sha256="../file")), packet("stat")+b"x",
              packet("commit", dict(scope=dict(scope, length=0))),
              packet("stage", dict(kind="content", length=3, sha256=h), b"abc", operationId=uid())]:
        invoke(b, True)
    for body in [b"a", b"abcd"]:
        bad = uid()
        invoke(packet("stage", dict(kind="content", length=3, sha256=sha(b"abc")),
                      body, operationId=bad), True)
    invoke(packet("init"), True, ["--read-only"])
    outside = base / "outside"
    outside.write_bytes(b"secret")
    before = live().with_name("saved")
    live().rename(before)
    for make in [lambda: live().symlink_to(outside), lambda: live().hardlink_to(outside),
                 lambda: os.mkfifo(live()), lambda: live().symlink_to("/dev/zero")]:
        make()
        invoke(packet("read", ref), True)
        live().unlink()
    before.rename(live())
    assert outside.read_bytes() == b"secret"
    check()
    duplicate = uid()
    candidate = generation[:-1] + ("1" if generation[-1] == "0" else "0")
    other = encode(dict(json.loads(record), generationId=candidate))
    other_scope = dict(scope, generationId=candidate, recordDigest=sha(other))
    for kind, body in [("content", data), ("record", other)]:
        call("stage", dict(kind=kind, length=len(body), sha256=sha(body)), body, operationId=duplicate)
    for command in ("commit", "status", "commit"):
        result = call(command, dict(scope=other_scope), operationId=duplicate)
        assert result["state"] == "duplicate" and result["existingGenerationId"] == generation
    assert not (root/"objects"/(h+"."+candidate)).exists()
    assert call("stat")["revision"] == 2
    # Equal size does not establish equality. The helper must never repair a
    # damaged original by overwriting it with another upload.
    damaged = b"!" + data[1:]
    live().write_bytes(damaged)
    assert call("hash", ref)["sha256"] == sha(damaged)
    invoke(packet("commit", dict(scope=scope)), True)
    assert live().read_bytes() == damaged
    live().write_bytes(data)
    for _ in range(130):
        abandoned = root/"staging"/uid()
        abandoned.mkdir()
        (abandoned/"content").write_bytes(b"partial")
    first = call("scan")
    assert not first["final"] and len(first["entries"]) == 128
    page = dict(cursor=first["cursor"], revision=first["revision"])
    last = call("list", page)
    # Include the incomplete and duplicate stages deliberately retained above.
    expected = {sha(p.name.encode()) for p in (root/"staging").iterdir()}
    entries = first["entries"] + last["entries"]
    assert last["final"] and len(entries) == 1 + len(expected)
    assert {e["entryDigest"] for e in entries if e["kind"]=="leftover"} == expected
    invoke(packet("scan", dict(page, revision=0)), True)
    reply=sp.run(exe,input=packet("scan",dict(records=True,stream=True)),capture_output=True,check=True).stdout
    frames=[]
    while reply:
        n,=struct.unpack(">I",reply[:4])
        assert 0<n<=65536
        frames.append(json.loads(reply[4:4+n])["result"])
        reply=reply[4+n:]
    assert [x["final"] for x in frames]==[False,True]
    assert sum(len(x["entries"]) for x in frames)==len(entries)
    assert sha(live().read_bytes()) == h
    print("basic OK", exe, flush=True)


def recovery():
    rev = call("stat")["revision"]
    if rev == 1:
        invoke(packet("commit", dict(scope=scope, finalizeOnly=True)), True, ["--read-only"])
        for _ in range(2):
            call("commit", dict(scope=scope, finalizeOnly=True))
    elif rev == 0:
        call("commit", dict(scope=scope))
    assert call("stat")["revision"] == 2
    state = call("status", dict(scope=scope))["state"]
    if state == "complete":
        check()
    else:
        assert state == "aborted" and not live().exists()


def interrupt(b, i, mode):
    with sp.Popen(exe, stdin=sp.PIPE, stdout=sp.PIPE,
                  env={**os.environ, "DOXA_STOP": str(i)}) as p:
        p.stdin.write(b)
        p.stdin.close()
        try:
            assert os.WIFSTOPPED(os.waitpid(p.pid, os.WUNTRACED)[1])
            if mode == "busy":
                assert invoke(packet("stat"), True)[0]["code"] == "BUSY"
                p.kill()
            elif mode == "swap":
                root.rename(root.with_suffix(".held"))
                root.symlink_to(root.parent / "outside")
                p.send_signal(signal.SIGCONT)
                p.wait(timeout=5)
                root.unlink()
                root.with_suffix(".held").rename(root)
                assert (root.parent / "outside").read_bytes() == b"secret"
            elif mode == "kill":
                p.kill()
            else:
                if mode == "hup":
                    p.send_signal(signal.SIGHUP)
                else:
                    p.stdout.close()
                    p.send_signal(signal.SIGPIPE)
                p.send_signal(signal.SIGCONT)
            p.wait(timeout=5)
        finally:
            if p.poll() is None:
                p.kill()


def barriers(base):
    setup(base/"trace")
    trace = invoke(packet("commit", dict(scope=scope)), DOXA_TRACE="1")[2]
    names = [line.split()[1] for line in trace.decode().splitlines()]
    assert names.index("verified") < names.index("dirty") < names.index("receipt") < names.index("clean")
    print("commit barriers", len(names), flush=True)
    setup(base/"busy")
    interrupt(packet("commit", dict(scope=scope)), names.index("dirty"), "busy")
    for _ in range(2):
        result = call("commit", dict(scope=scope, finalizeOnly=True))
        assert result["beforeDirty"] and call("stat")["revision"] == 0
    setup(base/"swap")
    interrupt(packet("commit", dict(scope=scope)), names.index("dirty"), "swap")
    check()
    for i, name in enumerate(names):
        for mode in ("kill", "hup", "pipe", "fail"):
            if mode == "fail" and name not in ("file-sync", "dir-sync", "write"):
                continue
            setup(base/f"{mode}{i}")
            b = packet("commit", dict(scope=scope))
            if mode == "fail":
                invoke(b, True, DOXA_FAIL=str(i))
            else:
                interrupt(b, i, mode)
            recovery()
            if mode in ("pipe", "hup"):
                assert live().exists()
    for phase in ("marked-dirty", "receipt"):
        def prepare(path):
            setup(path)
            interrupt(packet("commit", dict(scope=scope)), names.index(phase), "kill")
        prepare(base/phase)
        trace = invoke(packet("commit", dict(scope=scope, finalizeOnly=True)), DOXA_TRACE="1")[2]
        for i in range(len(trace.splitlines())):
            prepare(base/f"{phase}{i}")
            interrupt(packet("commit", dict(scope=scope, finalizeOnly=True)), i, "kill")
            recovery()
    print("interrupted commits and cross-process recovery OK")


def stage_barriers(base):
    global root
    root = base/"stage-trace"
    root.mkdir()
    call("init")
    args = dict(kind="content", length=len(data), sha256=h)
    trace = invoke(packet("stage", args, data), DOXA_TRACE="1")[2]
    for i in range(len(trace.splitlines())):
        root = base/f"stage-{i}"
        root.mkdir()
        call("init")
        interrupt(packet("stage", args, data), i, "kill")
        assert not live().exists() and call("stat")["revision"] == 0
        assert all(x["kind"]=="leftover" for x in call("scan")["entries"])
    print("stage interruption barriers OK", len(trace.splitlines()))


def retired(base):
    setup(base/"delete")
    call("commit", dict(scope=scope))
    other = uid()
    delete = dict(scope, action="delete", expectedRevision=2)
    j = root / "operations" / other
    j.mkdir()
    (j/"intent.json").write_bytes(encode(dict(libraryId=library, operationId=other, scope=delete)))
    (root/"revision").write_bytes(b"\1"*3)
    life = root/"lifecycle"/h
    life.mkdir()
    t = encode(dict(libraryId=library, operationId=other, sha256=h, generationId=generation,
                    deviceId=uid(), eventId=uid(), acceptedAtMillis=3,
                    predecessorTombstoneDigest=None, recordDigest=sha(record)))
    (life/(sha(t)+".json")).write_bytes(t)
    for _ in range(2):
        result = call("commit", dict(scope=delete, finalizeOnly=True), operationId=other)
        assert result["state"] == "removalPending"
    assert live().read_bytes() == data and call("stat")["revision"] == 4
    invoke(packet("read", ref), True)
    invoke(packet("commit", dict(scope=scope)), True)
    print("tombstone recovery OK")


def run_suite(tmp):
    base = Path(tmp)
    basic(base)
    retired(base)
    if os.getenv("DOXA_MATRIX"):
        stage_barriers(base)
        barriers(base)


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as tmp:
        run_suite(tmp)
