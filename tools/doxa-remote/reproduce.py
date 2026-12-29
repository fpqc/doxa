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
# The Libre client still speaks schema 3 while the working tree develops schema 4.
package_revision = "8b520cf39e2ab3efe65573ce0c08d3a5b3f2324d"
package_digest = "ca847d9700d6ec50761ddf1af1c6b76a3a625d7387d791c61e397dd54c00c895"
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
            sp.run(["python3","test.py",*prefix,binary],check=True)
            sp.run(["python3","events_test.py",*prefix,binary],check=True)
        files[target] = dict(sha256=digest(binary),length=binary.stat().st_size)
    manifest = dict(sourceDigest=identity, compiler=rust, protocol="1.0", version="0.1.0", targets=files)
    (base/"manifest.json").write_text(json.dumps(manifest,sort_keys=True,indent=2)+"\n")


with tempfile.TemporaryDirectory() as tmp:
    base=Path(tmp)
    space(base)
    inputs = compiler_inputs()
    if sys.argv[1:] == ["--package"] and build_id() != package_digest:
        print(f"Libre schema 3 uses pinned helper sources at {package_revision}", flush=True)
        pinned = base/"pinned"
        pinned.mkdir()
        try:
            archive = sp.check_output(
                ["git", "--no-replace-objects", "archive", package_revision, "src", *manifests],
                env=dict(os.environ, GIT_ALLOW_PROTOCOL="", GIT_NO_LAZY_FETCH="1"),
            )
        except (OSError, sp.CalledProcessError) as error:
            raise SystemExit(f"Libre packaging needs the local Git commit {package_revision}. Use a full checkout.") from error
        sp.run(["tar", "-x", "-C", pinned], input=archive, check=True)
        os.chdir(pinned)
        inputs = compiler_inputs()
    identity=build_id()
    if sys.argv[1:] == ["--package"] and identity != package_digest:
        raise SystemExit("The pinned Libre helper source digest does not match")
    audit(base)
    if sys.argv[1:] == ["--package"]:
        # Only the compiler inputs and exact release binaries accepted in A4.
        expected = {
            "x86_64-unknown-linux-musl":"7787e0b0b99cac10d1e61bf785f0666a9e19433e0e71c31a7b652848bde86c11",
            "aarch64-unknown-linux-musl":"157d4e165f40cbe035dd18fabbd8a8ec1fc1b621195f0bc1196701ebf0a01566",
            "armv7-unknown-linux-musleabihf":"e5b920a516b96bcfb32b9694fe12ccb95b6fb40313f917b0b9dd674ad6fa0afa",
        }
        build(base,identity,test=False)
        assert identity == build_id()
        out = source.parents[1]/"app/build/generated/doxaRemote/assets/doxa-remote"
        out.mkdir(parents=True,exist_ok=True)
        manifest=json.loads((base/"manifest.json").read_text())
        for target,meta in manifest["targets"].items():
            assert meta["sha256"] == expected[target]
            meta.update(architecture=target.split("-")[0],target=target)
            shutil.copyfile(base/"target"/target/"release/doxa-remote",out/target)
            assert digest(out/target)==expected[target]
        manifest.update(sourceRevision=package_revision,
                        minProtocol="1.0",maxProtocol="1.0",schema=3)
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
