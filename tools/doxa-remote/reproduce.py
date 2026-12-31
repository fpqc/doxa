"""A4. Run from tools/doxa-remote with prepared frozen registry and Rust targets."""
from hashlib import sha256
from pathlib import Path
import os
import json
import shutil
import subprocess as sp
import tempfile
import tomllib
import sys

sys.dont_write_bytecode = True
os.environ["PYTHONDONTWRITEBYTECODE"] = "1"
os.environ.pop("DOXA_MATRIX",None)

assert __debug__
targets = {
    "x86_64-unknown-linux-musl": "Advanced Micro Devices X86-64",
    "aarch64-unknown-linux-musl": "AArch64",
    "armv7-unknown-linux-musleabihf": "ARM",
}
source = Path.cwd()
cache = Path(os.environ.get("CARGO_HOME", Path.home()/".cargo"))
rust = sp.check_output(["rustc","-Vv"], text=True)
assert "4fe83d837d4fb63f0c49e9bf5c74ea07cb8ced25" in rust
# Pin compiler inputs and reproduced binaries. Distribution builds need no Git history.
package_revision = "d0ac3bc6e5f51f1b07f833d108285a10c36aab5d"
package_digest = "13f9044d284244ed41769280f5d9ace3ede8b7241c26321dc53aa049b89b317e"
manifests = ("Cargo.lock", "Cargo.toml", ".cargo/config.toml", "canonical-vectors.json")


def compiler_inputs():
    return [Path(s) for s in manifests] + sorted(Path("src").rglob("*.rs"))


def digest(path):
    return sha256(path.read_bytes()).hexdigest()


def build_id():
    return sha256("".join(f"{p} {digest(p)}\n" for p in inputs).encode()).hexdigest()


def space(directory):
    for path in [directory, Path("/mnt/y")]:
        if path.exists():
            available = shutil.disk_usage(path).free
            print(path, available // 2**30, "GiB free", flush=True)
            if available < 4 * 2**30:
                raise SystemExit("Insufficient build space")


def audit(directory):
    info = json.loads(sp.check_output(["cargo","metadata","--format-version","1","--frozen"]))
    notices = []
    for p in info["packages"]:
        if not p["source"]:
            continue
        license_file = "LICENSE-MIT"
        if p["name"] == "subtle" and p["license"] == "BSD-3-Clause":
            license_file = "LICENSE"
        else:
            assert p["license"] in {"MIT OR Apache-2.0","Apache-2.0 OR MIT","MIT","Unlicense OR MIT",
                                    "MIT/Apache-2.0","(MIT OR Apache-2.0) AND Unicode-3.0"}
        assert not p["links"]
        parent = Path(p["manifest_path"]).parent
        notices.append(f"{p['name']} {p['version']}\n")
        notices.append((parent/license_file).read_text())
        if "Unicode-3.0" in p["license"]:
            notices.append((parent/"LICENSE-UNICODE").read_text())
    (directory/"NOTICES").write_text("\n".join(notices))
    for p in tomllib.loads(Path("Cargo.lock").read_text())["package"]:
        if "checksum" in p:
            crate = f"{p['name']}-{p['version']}.crate"
            assert any(digest(x)==p["checksum"] for x in (cache/"registry/cache").glob("*/"+crate))


def build(base, identity, test=True):
    cwd = base/"source"
    home = base/"cargo"
    for f in inputs:
        (cwd/f).parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(f,cwd/f)
    for name in ("index","cache"):
        shutil.copytree(cache/"registry"/name,home/"registry"/name)
    env = {k:os.environ[k] for k in ("PATH","RUSTUP_HOME","LD_LIBRARY_PATH","LIBRARY_PATH","RUSTUP_TOOLCHAIN") if k in os.environ}
    env.update(HOME=str(base), CARGO_HOME=str(home), CARGO_TARGET_DIR=str(base/"target"),
               CARGO_NET_OFFLINE="true", SOURCE_DATE_EPOCH="0", LC_ALL="C", TZ="UTC",
               CARGO_INCREMENTAL="0", DOXA_BUILD=identity,
               RUSTFLAGS=f"--remap-path-prefix={base}=/build -C target-feature=+crt-static")
    files = {}
    for target,machine in targets.items():
        print(f"{base.name} | {target}", flush=True)
        space(base)
        sp.run(["cargo","build","--frozen","--release","--target",target],cwd=cwd,env=env,check=True)
        binary = base/"target"/target/"release/doxa-remote"
        elf = sp.check_output(["readelf","-hld",binary],text=True)
        assert machine in elf and "INTERP" not in elf and "NEEDED" not in elf
        if machine=="ARM":
            assert "hard-float ABI" in elf
        prefix = {"ARM":["qemu-arm"],"AArch64":["qemu-aarch64"]}.get(machine,[])
        if test:
            sp.run([*prefix,binary,"--version"],check=True,stdout=sp.DEVNULL)
            if target == "x86_64-unknown-linux-musl":
                for suite in ("command_matrix", "gate_io_test", "gate_test", "gate_delete_test"):
                    sp.run(["python3", suite + ".py", binary], check=True)
            sp.run(["python3","gate_smoke.py",target,binary],check=True)
        files[target] = dict(sha256=digest(binary),length=binary.stat().st_size)
    manifest = dict(sourceDigest=identity, compiler=rust, protocol="1.0", version="0.1.0", targets=files)
    (base/"manifest.json").write_text(json.dumps(manifest,sort_keys=True,indent=2)+"\n")


with tempfile.TemporaryDirectory() as tmp:
    base=Path(tmp)
    space(base)
    inputs = compiler_inputs()
    identity=build_id()
    if sys.argv[1:] == ["--package"] and identity != package_digest:
        raise SystemExit("Libre helper sources have changed. Reproduce and review all three targets before updating the pins.")
    audit(base)
    if sys.argv[1:] == ["--package"]:
        # Only the compiler inputs and exact release binaries accepted in A4.
        expected = {
            "x86_64-unknown-linux-musl":"fdfe8f6ef882ba03e031baf957f9bc64f81ee84779d55e68e92aa1c4cb5723c5",
            "aarch64-unknown-linux-musl":"52f9c54fa641d17eb9774906518825fa5fefb5b8826358b2e0ac6e361246b87d",
            "armv7-unknown-linux-musleabihf":"b66a873517ee99135e25c1b5f96e7510d9bd3d70b5043cb5e5a1e0b642a4e818",
        }
        build(base,identity,test=False)
        assert identity == build_id()
        out = source.parents[1]/"app/build/generated/doxaRemote/assets/doxa-remote"
        out.mkdir(parents=True,exist_ok=True)
        manifest=json.loads((base/"manifest.json").read_text())
        for target,meta in manifest["targets"].items():
            assert meta["sha256"] == expected[target], f"Unexpected binary digest for {target}"
            meta.update(architecture=target.split("-")[0],target=target)
            shutil.copyfile(base/"target"/target/"release/doxa-remote",out/target)
            assert digest(out/target)==expected[target]
        manifest.update(sourceRevision=package_revision,
                        minProtocol="1.0",maxProtocol="1.0",schema=4)
        shutil.copyfile(base/"NOTICES",out/"NOTICES")
        (out/"manifest.json").write_text(json.dumps(manifest,sort_keys=True,indent=2)+"\n")
        sys.exit(0)
    one,two=base/"first",base/"different-path"
    for path in (one,two):
        assert identity==build_id()
        build(path,identity)
    assert identity==build_id()
    assert (one/"manifest.json").read_bytes()==(two/"manifest.json").read_bytes()
    for t in targets:
        p=Path("target")/t/"release/doxa-remote"
        assert (one/p).read_bytes()==(two/p).read_bytes()
    print((one/"manifest.json").read_text())
