"""Print an exact, reviewable Gradle patch. Never change the working tree."""
import argparse
from concurrent.futures import ThreadPoolExecutor
import difflib
from pathlib import Path
import re
import sys
import tomllib
from urllib.request import urlopen
import xml.etree.ElementTree as ET

# Deliberately allowlist families. Native tools and SDK changes need their own setup.
GROUPS = {
    "compose": ("bom", "composeMultiplatform", "material3", "materialKolor",
                "activityCompose", "lifecycleRuntimeKtx", "navigation"),
    "android": ("coreKtx", "credentials", "work", "media3", "litert", "room", "paging", "jsoup",
                "profileInstaller", "appcompat", "documentFile", "browser",
                "commonmark", "mammoth", "chardet", "pdfium", "libarchive", "coil"),
    "kotlin": ("kotlinxCoroutines", "kotlinxSerialization"),
    "ssh": ("jsch", "bouncycastle", "sshd"),
    "tests": ("robolectric", "junitVersion", "espressoCore", "mockk", "googleTruth"),
    "build": ("agp", "kotlin", "ksp"),
}
MODULES = {
    "bom": "androidx.compose:compose-bom",
    "agp": "com.android.tools.build:gradle",
    "kotlin": "org.jetbrains.kotlin:kotlin-gradle-plugin",
    "ksp": "com.google.devtools.ksp:symbol-processing-gradle-plugin",
    "composeMultiplatform": "org.jetbrains.compose:compose-gradle-plugin",
}
CATALOG = "gradle/libs.versions.toml"
PROPERTIES = "gradle.properties"


def version_key(value, preview):
    # An allowlist also ensures registry output cannot inject Gradle syntax.
    match = re.fullmatch(r"(\d+)\.(\d+)(?:\.(\d+))?(?:-(alpha|beta|rc)(?:\.?(\d+))?)?", value, re.I | re.ASCII)
    if not match or (match[4] and not preview):
        return None
    stage = ("alpha", "beta", "rc", "stable").index((match[4] or "stable").lower())
    return int(match[1]), int(match[2]), int(match[3] or 0), stage, int(match[5] or 0)


def versions(module):
    group, artifact = module.split(":")
    base = ("https://dl.google.com/dl/android/maven2" if group == "com.google.ai.edge.litert" or group.startswith(("androidx.", "com.android."))
            else "https://repo.maven.apache.org/maven2")
    url = f"{base}/{group.replace('.', '/')}/{artifact}/maven-metadata.xml"
    with urlopen(url, timeout=30) as response:
        root = ET.fromstring(response.read(2_000_000))
    return {node.text for node in root.findall("./versioning/versions/version") if node.text}


def coordinates(catalog, name):
    modules = {MODULES[name]} if name in MODULES else set()
    for dep in catalog["libraries"].values():
        if dep.get("version") == {"ref": name}:
            modules.add(dep.get("module") or f"{dep['group']}:{dep['name']}")
    if not modules:
        raise ValueError(f"Missing dependency for {name}")
    return sorted(modules)


def candidates(files, names, preview=False, fetch=versions):
    catalog = tomllib.loads(files[CATALOG])
    output = dict(files)
    families = {name: coordinates(catalog, name) for name in names}
    artifacts = sorted({module for modules in families.values() for module in modules})
    with ThreadPoolExecutor(max_workers=4) as pool:
        published = dict(zip(artifacts, pool.map(fetch, artifacts)))
    for name, modules in families.items():
        # Gradle resolves a single literal version for every alias sharing this pin.
        available = set.intersection(*(published[module] for module in modules))
        path = PROPERTIES if name == "bom" else CATALOG
        if name == "bom":
            pattern = r"^(bom=)([^\s]+)$"
        else:
            pattern = rf'^({name} = ")([^"]+)"'
        matches = list(re.finditer(pattern, output[path], re.M))
        if len(matches) != 1:
            raise ValueError(f"Expected one {name} pin in {path}")
        match = matches[0]
        current = match[2]
        baseline = version_key(current, True)
        choices = [(key, v) for v in available if (key := version_key(v, preview))]
        if not baseline or not choices:
            raise ValueError(f"Unrecognized pin or no common versions for {name}: {modules}")
        key, latest = max(choices)
        if key > baseline:
            print(f"{name}  {current} -> {latest}", file=sys.stderr)
            start, end = match.span(2)
            output[path] = output[path][:start] + latest + output[path][end:]
    return output


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--group", choices=["all", *GROUPS], default="all")
    parser.add_argument("--preview", action="store_true", help="Include alpha, beta and RC versions")
    args = parser.parse_args()
    names = [name for group, keys in GROUPS.items() if args.group in ("all", group) for name in keys]
    files = {path: Path(path).read_text() for path in (CATALOG, PROPERTIES)}
    changed = candidates(files, names, args.preview)
    for path, content in files.items():
        sys.stdout.writelines(difflib.unified_diff(
            content.splitlines(True), changed[path].splitlines(True), "a/" + path, "b/" + path))


if __name__ == "__main__":
    main()
