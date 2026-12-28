"""Check a locally assembled Libre release against the Android listing and packaged assets."""
import hashlib
import json
from pathlib import Path
import subprocess
import sys
import zipfile


def require(condition, message):
    if not condition:
        raise ValueError(message)


def check_helpers(apk):
    prefix = "assets/doxa-remote/"
    manifest = json.loads(apk.read(prefix + "manifest.json"))
    targets = manifest["targets"]
    require(set(targets) == {
        "aarch64-unknown-linux-musl", "armv7-unknown-linux-musleabihf", "x86_64-unknown-linux-musl",
    }, "Unexpected helper targets")
    require(apk.read(prefix + "NOTICES").strip(), "Missing helper notices")
    for name, entry in targets.items():
        data = apk.read(prefix + name)
        require(entry["target"] == name and len(data) == entry["length"], f"Wrong helper or length: {name}")
        require(hashlib.sha256(data).hexdigest() == entry["sha256"], f"Helper digest mismatch: {name}")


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
        files = set(apk.namelist())
        abis = {name.split("/")[1] for name in files if name.startswith("lib/") and name.endswith(".so")}
        require(abis == {"arm64-v8a", "armeabi-v7a"}, f"Unexpected ABIs: {abis}")
        for abi in abis:
            for lib in ("liboffice_oxide_bridge.so", "libnative-lib.so", "libpdfium.so"):
                require(f"lib/{abi}/{lib}" in files, f"Missing {lib} for {abi}")
        check_helpers(apk)

    listing = Path("fastlane/metadata/android/en-US")
    for file, limit in (("short_description.txt", 79), ("full_description.txt", 4000),
                        (f"changelogs/{code}.txt", 500)):
        text = (listing / file).read_text(encoding="utf-8").strip()
        require(0 < len(text) <= limit, f"Check listing length: {file}")
    print(package, version, code, hashlib.sha256(path.read_bytes()).hexdigest())


if __name__ == "__main__":
    check_release(Path("app/build/outputs/apk/libre/release"), Path(sys.argv[1]))
