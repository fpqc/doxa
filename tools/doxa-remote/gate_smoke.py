"""Run the same disposable v4 grant lifecycle natively and in a networkless ARM guest."""
import base64
import json
import os
from pathlib import Path
import shlex
import shutil
import struct
import subprocess
import sys
import tempfile

import remote_fixture as book
from gate_test import device, grant
from remote_fixture import encode, sha, uid


def run_guest(files, script):
    vm = Path(os.environ.get("DOXA_GATE_VM", Path.home() / ".doxa-2a/gate-vm"))
    for name, digest in (
        ("vmlinuz", "f67ad535a1b19295985d0266394d1c3a5620178a3ba61aca22cda1b6c1e27a2a"),
        ("busybox", "c162688974b9c56ecc9cfaaba2310f545a0bccca75752f5d84b79b6420f1d70b"),
    ):
        if not (vm / name).is_file() or sha((vm / name).read_bytes()) != digest:
            raise SystemExit(f"Missing or changed test {name}. Run bash prepare-gate-vm.sh.")

    for name in ("dev", "bin", "proc", "sys"):
        (files / name).mkdir()
    shutil.copy2(vm / "busybox", files / "bin/busybox")
    (files / "bin/sh").symlink_to("busybox")
    (files / "test").write_text(script)
    (files / "init").write_text("""#!/bin/sh
export PATH=/bin
/bin/busybox --install -s /bin
mount -t devtmpfs devtmpfs /dev
mount -t proc proc /proc
mount -t sysfs sysfs /sys
sh /test
poweroff -f
""")
    (files / "init").chmod(0o755)
    # The helper compares the gate inode with /proc/self/exe. Under qemu-user
    # the latter can be the emulator. Give each binary a real guest kernel.
    with tempfile.TemporaryDirectory() as dest:
        archive = Path(dest) / "initrd"
        names = [str(f.relative_to(files)) for f in sorted(files.rglob("*"))]
        with archive.open("wb") as out:
            subprocess.run(["cpio", "--quiet", "-o", "-H", "newc", "-R", "0:0"], cwd=files,
                           input="\n".join(names) + "\n", text=True, stdout=out, check=True)
        args = ["qemu-system-aarch64", "-machine", "virt", "-cpu", "cortex-a57", "-m", "512M",
                "-display", "none", "-nodefaults", "-nic", "none", "-serial", "stdio", "-monitor", "none",
                "-no-reboot", "-kernel", vm / "vmlinuz", "-initrd", archive,
                "-append", "console=ttyAMA0 quiet panic=-1"]
        return subprocess.check_output(args, text=True, stdin=subprocess.DEVNULL, timeout=60)


def exercise(binary, files, guest):
    prefix = Path("/") if guest else files
    gate = Path(".local/lib/doxa-remote/gate")
    (files / gate).parent.mkdir(parents=True)
    shutil.copyfile(binary, files / gate).chmod(0o700)
    root = prefix / "books"
    owner = uid()
    key = grant(owner)
    steps = []
    commands = ["set -eu", "mkdir books", "rootid=$(stat -c %d-%i books)"]

    def request(label, command, args, *, admin=False, body=b"", deny=False, legacy=None, **extra):
        i = len(steps)
        tag = uid()
        steps.append((label, tag if legacy is None else None, deny))
        query = dict(protocol="1.0", requestId=tag, command=command, args=args, libraryId=book.library, **extra)
        if legacy is not None:
            flags = legacy
            if command == "capabilities":
                del query["libraryId"]
        elif admin:
            query.update(root=str(root))
            if command != "init":
                query.update(expectedRootId="@ROOT@")
            flags = ["--admin"]
        else:
            flags = device(root, key)
        (files / f"in{i}").write_bytes(encode(query))
        (files / f"body{i}").write_bytes(body)
        # Only the guest knows the root ID. Finish the tiny frames there and
        # send the raw replies back in base64 so the serial console is lossless.
        if deny and legacy is None:
            commands.append("find books -type f -exec sha256sum {} + | sort >before")
        commands.extend([
            f'sed "s/@ROOT@/$rootid/" in{i} >header',
            'len=$(wc -c <header)',
            'test "$len" -lt 65536',
            r'printf "\\000\\000\\$(printf %03o $((len / 256)))\\$(printf %03o $((len % 256)))" >frame',
            f"cat header body{i} >>frame",
            "rc=0",
            f"{shlex.join([str(prefix / gate), *flags])} <frame >reply || rc=$?",
            f'echo "REPLY {i} $rc $(base64 <reply | tr -d \'\\n\')"',
        ])
        if legacy is not None:
            commands.extend(['test "$(find books -print)" = books', 'test "$(stat -c %d-%i books)" = "$rootid"'])
        elif deny:
            commands.extend(["find books -type f -exec sha256sum {} + | sort >after", "cmp before after"])

    # These requests were valid before retirement. CLI rejection must precede
    # reading the request ID or creating even a lock in the empty library.
    request("bare", "init", {}, legacy=[], deny=True, root=str(root), operationId=uid())
    request("root", "init", {}, legacy=["--root", str(root)], deny=True, operationId=uid())
    request("readonly", "capabilities", {}, legacy=["--read-only"], deny=True)
    request("root-readonly", "capabilities", {}, legacy=["--root", str(root), "--read-only"], deny=True)

    request("init", "init", dict(profileId=owner), admin=True)
    request("grant", "grant", key, admin=True)
    request("pending", "stat", {}, deny=True)
    request("activate", "activate", dict(key, expectedRevision=0, exclusive=True), admin=True)
    request("active", "stat", {})
    for kind, body in [("content", book.data), ("record", book.record)]:
        request(kind, "stage", dict(kind=kind, length=len(body), sha256=sha(body)), body=body,
                expectedAccessRevision=1, operationId=book.op)
    request("commit", "commit", dict(scope=book.scope), expectedAccessRevision=1, operationId=book.op)
    request("read", "read", book.ref)
    address = dict(kind="progress", bookHash=book.h, generationId=book.generation)
    row = dict(schema=3, libraryId=book.library, bookHash=book.h, generationId=book.generation,
               deviceId=uid(), sequence=1, updatedAtMillis=5, format="epub", locator=dict(page=17))
    progress = encode(dict(address, schema=4, libraryId=book.library, revision=1, profileId=owner,
                           payload=[row], payloadDigest=sha(encode([row]))))
    replace = dict(address, length=len(progress), sha256=sha(progress), expectedRevision=0, expectedDigest=None)
    request("replace", "replace", replace, body=progress, expectedAccessRevision=1)
    request("stale", "replace", replace, body=progress, expectedAccessRevision=1, deny=True)
    request("position", "read", address)
    request("final", "stat", {})

    script = "\n".join(commands) + "\n"
    if guest:
        out = run_guest(files, script)
    else:
        out = subprocess.check_output(["sh", "-c", script], cwd=files, text=True, timeout=15)
    seen = {}
    for line in out.splitlines():
        if not line.startswith("REPLY "):
            continue
        _, index, rc, value = line.split()
        assert int(index) == len(seen)
        label, tag, deny = steps[int(index)]
        reply = base64.b64decode(value, validate=True)
        length, = struct.unpack(">I", reply[:4])
        assert 0 < length <= 65536 and len(reply) >= 4 + length
        header = json.loads(reply[4:4 + length])
        assert header["requestId"] == tag and header["protocol"] == "1.0", header
        assert header["ok"] == (int(rc) == 0) == (not deny), (label, header)
        if tag is None:
            assert int(rc) == 1 and header["code"] == "DENIED", (label, header)
        if label == "stale":
            assert header["code"] == "STALE"
        if deny:
            assert "code" in header and "result" not in header
        assert reply[4 + length:] == {"read": book.data, "position": progress}.get(label, b"")
        seen[label] = header.get("result")
    assert len(seen) == len(steps), out[-500:]
    assert seen["init"]["schema"] == 4 and seen["activate"]["access"] == "gated"
    assert seen["active"]["revision"] == 0 and seen["final"]["revision"] == 2
    assert seen["replace"] == seen["position"] == dict(length=len(progress), sha256=sha(progress))
    assert seen["commit"]["state"] == "complete" and seen["commit"]["recordDigest"] == sha(book.record)


if __name__ == "__main__":
    if not __debug__ or len(sys.argv) != 3:
        raise SystemExit("Run python3 gate_smoke.py TARGET BINARY with assertions enabled")
    target, binary = sys.argv[1], Path(sys.argv[2])
    assert target in ("x86_64-unknown-linux-musl", "aarch64-unknown-linux-musl", "armv7-unknown-linux-musleabihf")
    with tempfile.TemporaryDirectory() as tmp:
        exercise(binary, Path(tmp), not target.startswith("x86_64"))
    print(f"{target} {sha(binary.read_bytes())} legacy CLI refused, v4 grant, refusal, publish, profile CAS and read OK")
