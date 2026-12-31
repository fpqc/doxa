"""Regenerate or verify Office bridge notices from Cargo's local archive cache.

Run cargo fetch --locked in modules/office-oxide-bridge first (all targets).
Then run python3 tools/scripts/office_notices.py --write and review the diff.
Use --check for a byte-for-byte comparison. Python 3.11+, no network access.
"""
import argparse
import hashlib
import os
from pathlib import Path
import tarfile
import tomllib

ROOT = Path(__file__).resolve().parents[2]
BRIDGE = ROOT / "modules/office-oxide-bridge"
OUTPUT = ROOT / "docs/licensing/office/NOTICES.txt"
CACHE = Path(os.environ.get("CARGO_HOME", Path.home() / ".cargo")) / "registry/cache"
REGISTRY = "registry+https://github.com/rust-lang/crates.io-index"
NOTICE_NAMES = ("license", "unlicense", "copying", "notice", "copyright", "authors", "patent")


def read_crate(package):
    name, version = package["name"], package["version"]
    key = f"{name}-{version}"
    if package["source"] != REGISTRY:
        raise SystemExit(f"Review non-crates.io dependency {key}")
    for path in sorted(CACHE.glob(f"*/{key}.crate")):
        with path.open("rb") as source:
            if hashlib.file_digest(source, "sha256").hexdigest() != package["checksum"]:
                continue
            source.seek(0)
            with tarfile.open(fileobj=source, mode="r:gz") as archive:
                # Read members directly. No archive paths are written to disk.
                def text(member):
                    return archive.extractfile(member).read().decode("utf-8-sig")

                info = tomllib.loads(text(key + "/Cargo.toml"))["package"]
                if (info["name"], info["version"]) != (name, version) or not info.get("license"):
                    raise SystemExit(f"Review package manifest for {key}")
                docs = {}
                for item in sorted(archive.getmembers(), key=lambda entry: entry.name):
                    if not item.isfile() or Path(item.name).parent != Path(key):
                        continue
                    filename = Path(item.name).name
                    if filename.lower().startswith(NOTICE_NAMES):
                        body = "\n".join(line.rstrip() for line in text(item).splitlines()).strip("\n")
                        if not body:
                            raise SystemExit(f"Empty license or notice in {item.name}")
                        docs[filename] = body
                if not any(f.lower().startswith(("licen", "copying", "authors")) for f in docs):
                    raise SystemExit(f"Review missing license text for {key}")
                return info["license"], docs
    raise SystemExit(f"No checksum-matching {key}.crate in {CACHE}. Run cargo fetch --locked for the bridge.")


def generate():
    lock = (BRIDGE / "Cargo.lock").read_bytes()
    bridge = tomllib.loads((BRIDGE / "Cargo.toml").read_text())["package"]
    index = [
        "Doxa • Office document reader",
        "",
        f'{bridge["name"]} {bridge["version"]} ({bridge["license"]})',
        "https://github.com/fpqc/doxa/tree/Doxa/modules/office-oxide-bridge",
        f"Cargo.lock SHA-256  {hashlib.sha256(lock).hexdigest()}",
        "",
        "This index covers all locked third-party crates, including build tools",
        "and platform-specific crates that may be absent from a particular APK.",
        "License declarations come from the published crate manifests. Numbers",
        "refer to the texts below. Identical texts are printed once.",
        "",
    ]
    texts = {}
    for package in tomllib.loads(lock.decode())["package"]:
        name, version = package["name"], package["version"]
        if "source" not in package and (name, version) == (bridge["name"], bridge["version"]):
            continue
        license_id, docs = read_crate(package)
        index += [f"{name} {version}  •  {license_id}", f"https://crates.io/crates/{name}/{version}"]
        for filename, body in docs.items():
            number = texts.setdefault(body, len(texts) + 1)
            index.append(f"  [{number}] {filename}")
        index.append("")
    for body, number in texts.items():
        index.extend([f"===== [{number}] =====", "", body, ""])
    return "\n".join(index).encode()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--write", action="store_true")
    mode.add_argument("--check", action="store_true")
    args = parser.parse_args()
    generated = generate()
    if args.write:
        OUTPUT.parent.mkdir(parents=True, exist_ok=True)
        OUTPUT.write_bytes(generated)
    elif not OUTPUT.is_file() or OUTPUT.read_bytes() != generated:
        raise SystemExit("Office notices are stale. Run tools/scripts/office_notices.py --write.")
    print(OUTPUT.relative_to(ROOT), hashlib.sha256(generated).hexdigest())
