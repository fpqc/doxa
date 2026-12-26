"""K5 disk control. Run only with the packaged v3 test helper, no library argument."""
import struct
import subprocess
import sys
import tempfile
import time
import uuid
from pathlib import Path
from hashlib import sha256
import json

sizes = (100, 1000, 5000, 20000)
library = "a03cc016-3ea1-47ea-a05b-85dd5b9d23b2"

def book(i):
    data = f"test-{i}".encode()
    h = sha256(data).hexdigest()
    g = str(uuid.UUID(int=(0x01963925234b70008000000000000000+i)))
    return dict(schema=3, libraryId=library, generationId=g, sha256=h,
                length=len(data), originalFilename=f"book{i}.epub", format="EPUB",
                importedAtMillis=1800000000000, metadata={"title":f"Book {i}"},
                provenance={"kind":"local","id":h}, predecessorTombstoneDigest=None), data

def encode(obj):
    return json.dumps(obj,sort_keys=True,separators=(",",":")).encode()

def control(root):
    import test as t
    t.library,t.root=library,root
    root.mkdir()
    t.call("init")
    expected={}
    for n in sizes:
        for i in range(len(expected),n):
            r,body=book(i)
            path=root/"objects"/(r["sha256"]+"."+r["generationId"])
            path.mkdir()
            (path/"record.json").write_bytes(encode(r))
            (path/"content").write_bytes(body)
            expected[r["sha256"]]=r
        start=time.monotonic()
        rev=t.call("stat")["revision"]
        request=t.packet("scan",dict(records=True,stream=True))
        result=subprocess.check_output(t.exe,input=request,timeout=120)
        view=memoryview(result)
        rows={}
        pages=0
        last=""
        while view:
            size,=struct.unpack(">I",view[:4])
            assert 0<size<=65536
            frame=json.loads(bytes(view[4:4+size]))
            view=view[4+size:]
            assert frame["ok"] and frame["requestId"]==json.loads(request[4:])["requestId"]
            page=frame["result"]
            assert page["revision"]==rev and len(page["entries"])<=128
            pages+=1
            for row in page["entries"]:
                assert row["kind"]=="object" and row["sha256"] not in rows
                rows[row["sha256"]]=row["record"]
            assert page["final"]==(not view)
            if view:
                assert page["cursor"]>last
                last=page["cursor"]
        assert rev==t.call("stat")["revision"] and rows==expected
        print("RUST",n,pages,len(result),round(1000*(time.monotonic()-start),1),flush=True)

if __name__=="__main__":
    assert __debug__ and len(sys.argv)==2
    path=Path(__file__).resolve().parents[2]/"app/build/generated/doxaRemote/assets/doxa-remote"
    exe=path/"x86_64-unknown-linux-musl"
    assert Path(sys.argv[1]).resolve()==exe
    assert sha256(exe.read_bytes()).hexdigest()==json.loads((path/"manifest.json").read_bytes())["targets"][exe.name]["sha256"]
    with tempfile.TemporaryDirectory(prefix="k5-native-",dir=Path.home()) as tmp:
        local=Path(tmp)/"helper"
        local.write_bytes(exe.read_bytes())
        local.chmod(0o700)
        sys.argv[1]=str(local)
        control(Path(tmp)/"library")
