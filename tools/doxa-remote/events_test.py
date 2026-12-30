"""Stage 2b synthetic libraries only. Pass an executable, optionally prefixed by QEMU."""
from pathlib import Path
import json
import os
import tempfile

import test as t
from test import uid, encode, sha, call, packet, invoke

def v7():
    s = uid()
    return s[:14] + "7" + s[15:]

dev = uid()
book = dict(sha256=t.h, generationId=t.generation)
binding = dict(schema=3, libraryId=t.library, bookHash=t.h,
               generationId=t.generation, deviceId=dev)

def fresh(path):
    t.setup(path)
    call("commit", dict(scope=t.scope))

def event(n, **kw):
    e = dict(binding, eventId=v7(), itemId=v7(), createdAtMillis=10, updatedAtMillis=10,
             kind="visibility", sequence=n, payload=dict(hidden=True))
    e.update(kw)
    return dict(event=e, digest=sha(encode(e)))

def env(rows, prev=None, ordinal=0, seal=None, kind="batch"):
    return dict(binding, kind=kind, previousBatch=prev, ordinal=ordinal, previousSealed=seal,
                firstSequence=rows[0]["event"]["sequence"], lastSequence=rows[-1]["event"]["sequence"],
                events=rows)

def stage(batch):
    b = encode(batch)
    op = uid()
    call("stage",dict(kind="segment",sha256=sha(b),length=len(b)),b,operationId=op)
    scope = dict(book, action="append",deviceId=dev,segmentDigest=sha(b),
                 expectedRevision=call("stat")["revision"])
    return op,scope

def append(batch, bad=False):
    op,scope = stage(batch)
    args = dict(scope=scope)
    invoke(packet("event append",args,operationId=op),bad)
    if not bad:
        assert call("event append",args,operationId=op)["state"]=="complete"
        assert call("status",args,operationId=op)["state"]=="complete"
        read = dict(book,deviceId=dev,kind="segment",segmentDigest=scope["segmentDigest"])
        assert invoke(packet("read",read))[1]==encode(batch)
    return scope["segmentDigest"]

def position(n):
    v=dict(binding, sequence=n, updatedAtMillis=200, format="epub",locator={"page":n})
    return dict(position=v,previousSequence=n-1)

def immutable(base):
    fresh(base/"events")
    rows=[event(1),event(2)]
    first=append(env(rows))
    assert [x["kind"] for x in call("scan")["entries"]]==["object"]
    append(env([event(4)],first),True)
    append(dict(env([event(3)],first),lastSequence=4),True)
    append(env([event(3,eventId=rows[0]["event"]["eventId"])],first),True)
    append(env([dict(event(3),digest="0"*64)],first),True)
    append(env([event(3)],"0"*64),True)
    append(env([event(3,kind="note",payload={})],first),True)
    note=v7()
    second=v7()
    item=v7()
    def linked(n,key,ref):
        return event(n,kind="note",itemId=item,eventId=key,
                     payload=dict(versionId=key,text="x",supersedes=[ref]))
    append(env([linked(3,note,second),linked(4,second,note)],first),True)
    append(env([event(3,kind="note",eventId=note,payload=dict(versionId=note,text="x",supersedes=[v7()]))],first),True)
    append(env([event(3,kind="metadata",payload=dict(origin="fake",fields={"title":"t"}))],first),True)
    append(env([event(3,updatedAtMillis=0)],first),True)
    append(env([event(3,kind="note",eventId=note,payload=dict(versionId=note,text="x"*262144,supersedes=[]))],first),True)
    append(env([event(i) for i in range(3,516)],first),True)
    append(env([event(1),event(2)],first,kind="sealed"),True)
    seal=append(env(rows,first,kind="sealed"))
    append(env([event(3)],first),True)
    append(env([event(3)],None,1,"0"*64),True)
    third=event(3,kind="note",eventId=note,payload=dict(versionId=note,text="hello",supersedes=[]))
    append(env([third],None,1,seal))
    assert len(call("event list",dict(book,afterSequence=2))["entries"])==1
    assert len(call("event list",book)["entries"])==3
    current=t.root/"sidecars"/t.h/t.generation/dev
    old=next((current/"tails"/"0").iterdir())
    old.write_bytes(b"{}")
    invoke(packet("event list",book),True)
    print("batch, seal, references, limits, replay and altered history OK",flush=True)

def slots(base):
    fresh(base/"slots")
    before=sorted((t.root/"operations").rglob("*"))
    def put(n):
        return packet("commit",position(n),operationId=uid())
    invoke(put(1))
    invoke(put(1))
    bad=position(1)
    bad["position"]["locator"]={"page":99}
    invoke(packet("commit",bad),True)
    invoke(put(3),True)
    if os.getenv("DOXA_MATRIX"):
        trace=invoke(put(2),DOXA_TRACE="1")[2]
        index=next(i for i,l in enumerate(trace.splitlines()) if l.endswith(b"position-replace"))
        invoke(put(3),True,DOXA_FAIL=str(index))
    else:
        invoke(put(2))
    invoke(put(1),True)
    assert invoke(packet("read",dict(book,deviceId=dev,kind="position")))[1]==encode(position(2)["position"])
    assert before==sorted((t.root/"operations").rglob("*"))
    assert call("stat")["revision"]==2
    assert call("event list",book)["entries"]==[]
    positions=call("event list",dict(book,positions=True))["entries"]
    assert len(positions)==1 and positions[0]["deviceId"]==dev and positions[0]["lastSequence"]==2
    entry=call("scan",dict(records=True))["entries"][0]
    assert entry["record"]["sha256"]==book["sha256"] and entry["sidecars"] is True
    print("position monotonicity, replay and isolation OK",flush=True)


def catalogs(base):
    fresh(base/"catalog")
    rev=call("stat")["revision"]
    args=dict(kind="catalog",slot="current",expectedRevision=rev)
    def publish(data):
        op=uid()
        ref=dict(kind="catalog",sha256=sha(data),length=len(data))
        call("stage",ref,data,operationId=op)
        return packet("commit",dict(ref,expectedRevision=rev),operationId=op)
    first=publish(b"one")
    invoke(first)
    invoke(first)
    second=publish(b"two")
    assert invoke(packet("read",args))[1]==b"one"
    invoke(second)
    assert invoke(packet("read",args))[1]==b"two"
    assert call("stat")["revision"]==rev
    invoke(packet("read",dict(args,slot="../lock")),True)
    alt=t.root/"catalog"/"alternate"
    alt.write_bytes(b"from SFTP")
    assert invoke(packet("read",dict(args,slot="alternate")))[1]==b"from SFTP"
    next_job=publish(b"stale")
    with (t.root/"revision").open("ab") as f: f.write(b"00")
    invoke(next_job,True)
    assert (alt.parent/"current").read_bytes()==b"two"
    print("atomic catalog replacement, replay, fallback slot and stale commit OK",flush=True)

def pagination(base):
    fresh(base/"pages")
    d=t.root/"sidecars"/t.h/t.generation/dev/"tails"/"0"
    d.mkdir(parents=True)
    prev=None
    expected=[]
    for n in range(1,131):
        b=encode(env([event(n)],prev))
        prev=sha(b)
        expected.append(prev)
        (d/f"{n}-{n}-{prev}.json").write_bytes(b)
    page=call("event list",book)
    assert len(page["entries"])<=128 and not page["final"]
    args=dict(book,cursor=page["cursor"],revision=page["revision"])
    invoke(packet("event list",dict(args,revision=0)),True)
    invoke(packet("event list",dict(args,afterSequence=2)),True)
    last=call("event list",args)
    assert last["final"] and [e["sha256"] for e in page["entries"]+last["entries"]]==expected
    m=manifest()
    op=m["scope"]["operationId"]
    b=encode(m["scope"])
    call("stage",dict(kind="manifest",sha256=sha(b),length=len(b)),b,operationId=op)
    result=call("delete",dict(manifestDigest=sha(b),confirmation=sha(b)),operationId=op)
    assert result["state"]=="tombstoned"
    print("event pagination and staged manifest OK",flush=True)

def manifest(action="delete",dead=None):
    op=uid()
    stat=call("stat")
    files={}
    for ns in ["objects","sidecars"]:
        root=t.root/ns/(t.h+"."+t.generation) if ns=="objects" else t.root/ns/t.h/t.generation
        for f in root.rglob("*"):
            if f.is_file():
                b=f.read_bytes()
                files[ns+"/"+str(f.relative_to(root))]=dict(length=len(b),sha256=sha(b))
    record=sha(t.record)
    tomb=dead or dict(book,libraryId=t.library,deviceId=dev,eventId=v7(),acceptedAtMillis=50,
                      operationId=op,recordDigest=record,predecessorTombstoneDigest=None)
    scope=dict(book,action=action,rootId=stat["rootId"],operationId=op,libraryId=t.library,
               expectedRevision=stat["revision"],recordDigest=record,tombstone=tomb,
               localEffects=[],retained=[],files=files)
    return dict(scope=scope,confirmation=sha(encode(scope)))

def destructive(m,bad=False,**kw):
    s=m["scope"]
    return invoke(packet(s["action"],m,operationId=s["operationId"]),bad,**kw)

def deletion(base):
    fresh(base/"retire")
    batch=env([event(1)])
    append(batch)
    m=manifest()
    destructive(dict(m,confirmation="0"*64),True)
    destructive(manifest("cleanup"),True)
    call("commit",position(1))
    destructive(m,True)
    assert t.live().read_bytes()==t.data
    m=manifest()
    result=destructive(m)[0]
    assert result["state"]=="tombstoned" and not t.live().exists()
    assert destructive(m)[0]==result
    invoke(packet("read",t.ref),True)
    invoke(packet("commit",dict(scope=t.scope)),True)
    invoke(packet("commit",position(2)),True)
    d=t.root/"sidecars"/t.h/t.generation/dev
    (d/"position.json").write_bytes(encode(dict(position(2)["position"],updatedAtMillis=9999999999999)))
    b=encode(batch)
    (d/"tails"/"0"/f"1-1-{sha(b)}.json").write_bytes(b)
    assert any(e["kind"]=="leftover" and e.get("generationId")==t.generation for e in call("scan")["entries"])
    invoke(packet("event list",book),True)
    tomb=m["scope"]["tombstone"]
    cleanup=manifest("cleanup",tomb)
    destructive(dict(cleanup,confirmation=None),True)
    assert (d/"position.json").exists()
    def add_again(pred,fail):
        op=uid()
        g=v7()
        rec=encode(dict(json.loads(t.record),generationId=g,predecessorTombstoneDigest=pred))
        for kind,body in [("content",t.data),("record",rec)]:
            call("stage",dict(kind=kind,sha256=sha(body),length=len(body)),body,operationId=op)
        scope=dict(t.scope,expectedRevision=call("stat")["revision"],recordDigest=sha(rec),
                   generationId=g,predecessorTombstoneDigest=pred)
        invoke(packet("commit",dict(scope=scope),operationId=op),fail)
        return g
    heads = [e["digest"] for e in call("scan")["entries"] if e["kind"] == "lifecycle" and e["head"]]
    assert heads == [sha(encode(tomb))]
    add_again(None,True)
    add_again("0"*64,True)
    g=add_again(sha(encode(tomb)),False)
    add_again(sha(encode(tomb)),True)
    assert call("event list",dict(book,generationId=g))["entries"]==[]
    assert invoke(packet("read",dict(t.ref,generationId=g)))[1]==t.data
    # An unlinked live generation and a fork both quarantine this hash.
    rogue=t.root/"objects"/(t.h+"."+v7())
    rogue.mkdir()
    invoke(packet("scan"),True)
    rogue.rmdir()
    fork=encode(dict(tomb,generationId=v7(),eventId=v7()))
    link=t.root/"lifecycle"/t.h/(sha(fork)+".json")
    link.write_bytes(fork)
    invoke(packet("read",dict(t.ref,generationId=g)),True)
    link.unlink()
    destructive(cleanup,True)
    cleanup=manifest("cleanup",tomb)
    assert destructive(cleanup)[0]["state"]=="complete"
    assert not (d/"position.json").exists()
    assert invoke(packet("read",dict(t.ref,generationId=g)))[1]==t.data
    print("delete, retained late writes, new generation and scoped cleanup OK",flush=True)

def readonly(base):
    fresh(base/"restricted")
    flags=["--root",str(t.root),"--read-only"]
    def request(cmd,args,deny=False):
        msg=json.loads(packet(cmd,args)[4:])
        del msg["root"]
        if cmd in ("version","capabilities"):
            del msg["libraryId"]
        b=encode(msg)
        invoke(len(b).to_bytes(4,"big")+b,deny,flags,SSH_ORIGINAL_COMMAND="ignored")
    def tree():
        return {p:(p.read_bytes() if p.is_file() else None) for p in t.root.rglob("*")}
    before=tree()
    for cmd,args in [("stat",{}),("list",{}),("scan",{}),("version",{}),("capabilities",{}),
                     ("status",dict(scope=t.scope)),("hash",t.ref),("read",t.ref),("event list",book)]:
        request(cmd,args)
    for cmd in ["init","stage","commit","event append","delete","cleanup","uninstall","policy"]:
        request(cmd,{},True)
    invoke(packet("stat"),True,flags)
    assert tree()==before
    print("read-only allowlist and root binding OK",flush=True)

def faults(base):
    for kind in ["batch","sealed","delete"]:
        def prepare(path):
            fresh(path)
            rows=[event(1)]
            if kind=="delete":
                m=manifest()
                s=m["scope"]
                return packet("delete",m,operationId=s["operationId"]),s["operationId"],s
            prev=append(env(rows)) if kind=="sealed" else None
            op,s=stage(env(rows,prev,kind=kind))
            return packet("event append",dict(scope=s),operationId=op),op,s
        b,_,_=prepare(base/f"trace{kind}")
        trace=invoke(b,DOXA_TRACE="1")[2]
        for i,line in enumerate(trace.splitlines()):
            name=line.split()[1]
            if name not in (b"dirty",b"marked-dirty",b"batch",b"seal",b"event-published",b"tombstoned",b"unlink",b"receipt",b"marked-clean"):
                continue
            b,op,s=prepare(base/f"{kind}{i}")
            if name==b"unlink":
                assert invoke(b,DOXA_FAIL=str(i))[0]["state"]=="removalPending"
                invoke(packet("read",t.ref),True)
                assert destructive(manifest("cleanup",s["tombstone"]))[0]["state"]=="complete"
                continue
            t.interrupt(b,i,"kill")
            survived = t.live().exists()
            for _ in range(2):
                out=call("commit",dict(scope=s,finalizeOnly=True),operationId=op)
            assert call("stat")["revision"]%2==0
            if kind=="delete":
                assert t.live().exists() == survived
                if survived:
                    assert t.live().read_bytes() == t.data
                invoke(packet("read",t.ref),out["state"]!="aborted")
            else:
                assert len(call("event list",book)["entries"])==(kind=="sealed")+(out["state"]=="complete")
    print("interrupted batches, seals, deletion and failed unlink OK",flush=True)

def recovery_faults(base):
    # A handler may finalize the exact retirement but never inherit unlink authority.
    def prepare(path,kind):
        fresh(path)
        if kind == "retain":
            (t.live().parent/"record.json").unlink()
            (t.root/"operations"/t.op/"receipt.json").unlink()
            m=manifest()
            m["scope"].update(retained=["generation"], files={})
            m["confirmation"]=sha(encode(m["scope"]))
        else:
            m=manifest()
            if kind=="cleanup":
                trace=delete_trace
                unlink=next(i for i,line in enumerate(trace) if line.split()[1]==b"unlink")
                assert destructive(m,DOXA_FAIL=str(unlink))[0]["state"]=="removalPending"
                m=manifest("cleanup",m["scope"]["tombstone"])
        s=m["scope"]
        return packet(s["action"],m,operationId=s["operationId"]),s
    for kind in ("ordinary","cleanup","retain"):
        b,s=prepare(base/f"newtrace-{kind}",kind)
        trace=invoke(b,DOXA_TRACE="1")[2].splitlines()
        if kind=="ordinary":
            delete_trace=trace
        for i,line in enumerate(trace):
            phase=line.split()[1]
            if phase not in (b"dirty",b"marked-dirty",b"tombstoned",b"unlink",b"receipt",b"marked-clean"):
                continue
            b,s=prepare(base/f"new-{kind}-{i}",kind)
            t.interrupt(b,i,"kill")
            remaining=manifest()["scope"]["files"]
            for _ in range(2):
                result=call("commit",dict(scope=s,finalizeOnly=True),operationId=s["operationId"])
                assert call("stat")["revision"]%2==0
                assert manifest()["scope"]["files"]==remaining
            if kind=="retain":
                assert t.live().read_bytes()==t.data
                assert result["state"] in ("retained","aborted")
                invoke(packet("read",t.ref),result["state"]=="retained")
            if kind=="cleanup":
                invoke(packet("read",t.ref),True)
    print("interrupted retirement, unlink and explicit cleanup OK",flush=True)

with tempfile.TemporaryDirectory() as tmp:
    base=Path(tmp)
    immutable(base)
    slots(base)
    pagination(base)
    catalogs(base)
    readonly(base)
    deletion(base)
    if os.getenv("DOXA_MATRIX"):
        faults(base)
        recovery_faults(base)
