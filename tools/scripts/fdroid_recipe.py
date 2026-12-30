"""Generate a local fdroiddata draft from HEAD. Nothing is signed or submitted.

Use --release on a published tag to require the matching upstream signature.
"""
import argparse
from pathlib import Path
import re
import subprocess
import textwrap


# Public SHA-256 certificate fingerprint of the Libre release signer.
SIGNER = "93824c7ae883f7ddbf5ad059da4399fb5888db9de382d237431cfe29bb33857d"


def field(text, pattern):
    value, = re.findall(pattern, text, re.MULTILINE)
    return value


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--release", action="store_true",
                        help="pin the published GitHub APK and certificate for a tagged release")
    args = parser.parse_args()
    revision = subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip()

    def read(path):
        return subprocess.check_output(["git", "show", f"{revision}:{path}"], text=True)

    app = read("app/build.gradle.kts")
    workflow = read(".github/workflows/android-libre-fdroid-check.yml")
    read("tools/scripts/build_fdroid.sh")
    release = field(app, r'^ +versionName = "([\w.-]+)"$')
    version = release + "-libre"
    binary = signer = ""
    if args.release:
        tag = "v" + release
        tagged = subprocess.check_output(
            ["git", "tag", "--points-at", revision, "--list", tag], text=True
        ).strip()
        if tagged != tag:
            parser.error(f"Fetch tags and check that {tag} identifies HEAD")
        url = f"https://github.com/fpqc/doxa/releases/download/{tag}/Doxa-libre-{release}.apk"
        binary = f"    binary: {url}\n"
        signer = f"AllowedAPKSigningKeys: {SIGNER}\n\n"
    code = field(app, r'^ +versionCode = ([0-9]+)$')
    ndk = field(app, r'^val androidNdkVersion = "([0-9.]+)"$')
    renderer = field(read(".github/workflows/checks.yml"), r'^ +repository: fpqc/compose-content\n +ref: ([0-9a-f]{40})$')
    packages = field(workflow, r'^ +apt-get install -y --no-install-recommends ([a-z0-9 -]+)$')
    install = textwrap.fill("apt-get install -y --no-install-recommends " + packages,
                            width=81, initial_indent="      - ", subsequent_indent="        ",
                            break_on_hyphens=False)
    destination = Path("build/fdroid-release" if args.release else "build/fdroid-draft") / revision
    metadata = destination / "metadata/io.github.fpqc.doxa.libre.yml"
    srclib = destination / "srclibs/ComposeContent.yml"
    for path in (metadata, srclib):
        path.parent.mkdir(parents=True, exist_ok=True)
    srclib.write_text("""RepoType: git
Repo: https://github.com/fpqc/compose-content.git
""")
    metadata.write_text(f"""AntiFeatures:
  NonFreeNet:
    en-US: Optional AI and speech features use Gemini, Groq or Fish Audio.
Categories:
  - Reading
License: AGPL-3.0-only
WebSite: https://fpqc.github.io/
SourceCode: https://github.com/fpqc/doxa
IssueTracker: https://github.com/fpqc/doxa/issues

AutoName: Doxa

RepoType: git
Repo: https://github.com/fpqc/doxa.git

Builds:
  - versionName: {version}
    versionCode: {code}
    commit: {revision}
    sudo:
      - apt-get update
{install}
    output: app/build/outputs/apk/libre/release/app-libre-release-unsigned.apk
{binary}    srclibs:
      - ComposeContent@{renderer}
    rm:
      - docs/examples/Leviathan/Leviathan-provenance.zip
    prebuild:
      - mkdir -p third_party/compose-content
      - cp -R $$ComposeContent$$/renderer $$ComposeContent$$/LICENSE third_party/compose-content/
    build: bash tools/scripts/build_fdroid.sh
    ndk: {ndk}

{signer}AutoUpdateMode: None
UpdateCheckMode: None
CurrentVersion: {version}
CurrentVersionCode: {code}
""")
    print(metadata)
    print(srclib)


if __name__ == "__main__":
    main()
