"""Check a locally assembled Libre release against the Android listing and packaged assets."""
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys
import zipfile


def require(condition, message):
    if not condition:
        raise ValueError(message)


# Review the origin and redistribution terms of any newly packaged native code.
ANDROID_LIBRARIES = {
    # Built here, including vendored libmobi.
    "liboffice_oxide_bridge.so", "libnative-lib.so", "libmobi.so",
    # AndroidX graphics, libarchive and PdfiumAndroid from Maven.
    "libandroidx.graphics.path.so", "libarchive-jni.so", "libpdfium.so", "libpdfiumandroid.so",
}
# ELF class and e_machine for the little-endian targets in this release.
ARM32, ARM64, X64 = (1, 40), (2, 183), (2, 62)
HELPERS = {"aarch64-unknown-linux-musl": ARM64, "armv7-unknown-linux-musleabihf": ARM32,
           "x86_64-unknown-linux-musl": X64}
HELPER_DIR = "assets/doxa-remote/"


def check_native_files(apk):
    names = apk.namelist()
    require(len(set(names)) == len(names), "Duplicate APK entries")
    abis = {"arm64-v8a": ARM64, "armeabi-v7a": ARM32}
    expected = {f"lib/{abi}/{lib}": arch for abi, arch in abis.items() for lib in ANDROID_LIBRARIES}
    expected.update({HELPER_DIR + name: arch for name, arch in HELPERS.items()})
    for info in apk.infolist():
        if info.is_dir():
            continue
        name = info.filename
        # Linux helper binaries have no filename extension.
        with apk.open(info) as entry:
            header = entry.read(20)
        if header.startswith(b"\x7fELF"):
            require(name in expected, f"Review new native binary: {name}")
            arch = expected.pop(name)
            require(len(header) == 20 and header[5] == 1 and
                    (header[4], int.from_bytes(header[18:20], "little")) == arch,
                    f"Wrong ELF architecture: {name}")
        elif name.startswith("lib/") or name.endswith(".so"):
            raise ValueError(f"Unexpected non-ELF native entry: {name}")
    require(not expected, f"Missing native binaries: {sorted(expected)}")


def check_helpers(apk):
    prefix = HELPER_DIR
    require(apk.getinfo(prefix + "manifest.json").file_size <= 16384, "Oversized helper manifest")
    manifest = json.loads(apk.read(prefix + "manifest.json"))
    protocols = [manifest[k] for k in ("protocol", "minProtocol", "maxProtocol")]
    require(type(manifest["schema"]) is int and manifest["schema"] == 4 and protocols == ["1.0"] * 3,
            "Unsupported helper schema or protocol")
    require(re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", manifest["version"]) and
            re.fullmatch(r"[a-f0-9]{64}", manifest["sourceDigest"]) and
            re.fullmatch(r"[a-f0-9]{40}", manifest["sourceRevision"]), "Invalid helper build identity")
    targets = manifest["targets"]
    require(targets.keys() == HELPERS.keys(), "Unexpected helper targets")
    require(apk.read(prefix + "NOTICES").strip(), "Missing helper notices")
    for name, entry in targets.items():
        size = apk.getinfo(prefix + name).file_size
        require(entry["target"] == name and entry["architecture"] == name.split("-")[0],
                f"Wrong helper architecture: {name}")
        require(type(entry["length"]) is int and 0 < size == entry["length"] <= 16_777_216,
                f"Wrong helper length: {name}")
        data = apk.read(prefix + name)
        require(hashlib.sha256(data).hexdigest() == entry["sha256"], f"Helper digest mismatch: {name}")
    require(len({v["sha256"] for v in targets.values()}) == len(HELPERS), "Duplicate helper binaries")


def check_notices(apk):
    root = Path(__file__).resolve().parents[2]
    licenses = root / "docs/licensing"
    files = {"README.md", "credits.md", "LICENSE", "LICENSE-CC0", "LICENSE-UNICODE",
             "APACHE-2.0.txt", "FONTS.txt", "native/README.md", "native/LGPL-3.0.txt",
             "native/GPL-3.0.txt", "jvm/README.md", "office/NOTICES.txt"}
    for group in ("native", "jvm"):
        files.update(item.relative_to(licenses).as_posix() for item in (licenses / group).rglob("*")
                     if item.is_file() and item.suffix in {".md", ".txt"})
    lock = root / "modules/office-oxide-bridge/Cargo.lock"
    lock_hash = hashlib.sha256(lock.read_bytes()).hexdigest()
    require(lock_hash in (licenses / "office/NOTICES.txt").read_text(encoding="utf-8"),
            "Regenerate the Office notices with tools/scripts/office_notices.py --write")
    entries = set(apk.namelist())
    for file in sorted(files):
        name = "assets/licensing/" + file
        require(name in entries, f"Missing notice: {file}")
        data = apk.read(name)
        require(data.strip() and data == (licenses / file).read_bytes(), f"Changed notice: {file}")
    require(apk.read(HELPER_DIR + "NOTICES").strip(), "Empty helper notices")


def check_release(directory, tools):
    metadata = json.loads((directory / "output-metadata.json").read_text())
    package = "io.github.fpqc.doxa.libre"
    require(metadata["applicationId"] == package and metadata["variantName"] == "libreRelease",
            "Expected the Libre release variant")
    output, = metadata["elements"]
    version = output["versionName"]
    code = output["versionCode"]
    path = directory / output["outputFile"]
    require(version.endswith("-libre"), "Expected the Libre version suffix")
    badging = subprocess.check_output([tools / "aapt2", "dump", "badging", path], text=True)
    require(badging.startswith(f"package: name='{package}' versionCode='{code}' versionName='{version}' "),
            "Compiled package or version disagrees with Gradle output")
    require("minSdkVersion:'35'" in badging.splitlines(), "Review the Android 15 listing requirement")
    require("application-debuggable" not in badging, "Debuggable release")
    subprocess.run([tools / "zipalign", "-c", "-P", "16", "4", path], check=True)
    with zipfile.ZipFile(path) as apk:
        check_native_files(apk)
        check_helpers(apk)
        check_notices(apk)

    listing = Path("fastlane/metadata/android/en-US")
    for file, limit in (("short_description.txt", 79), ("full_description.txt", 4000),
                        (f"changelogs/{code}.txt", 500)):
        text = (listing / file).read_text(encoding="utf-8").strip()
        require(0 < len(text) <= limit, f"Check listing length: {file}")
    print(package, version, code, hashlib.sha256(path.read_bytes()).hexdigest())


if __name__ == "__main__":
    check_release(Path("app/build/outputs/apk/libre/release"), Path(sys.argv[1]))
