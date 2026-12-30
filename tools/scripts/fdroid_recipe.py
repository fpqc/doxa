"""Generate an unsigned F-Droid draft from committed inputs. Never submits or signs.

Run python3 tools/scripts/fdroid_recipe.py from the Doxa root. Review both files in
build/fdroid-draft/<commit>/ before trying fdroid lint, scanner and build in
a disposable fdroiddata checkout. Select signing and update policies separately.
"""
from pathlib import Path
import re
import subprocess
import textwrap


def field(text, pattern):
    value, = re.findall(pattern, text, re.MULTILINE)
    return value


def main():
    revision = subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip()

    def read(path):
        return subprocess.check_output(["git", "show", f"{revision}:{path}"], text=True)

    app = read("app/build.gradle.kts")
    workflow = read(".github/workflows/android-libre-fdroid-check.yml")
    read("tools/scripts/build_fdroid.sh")
    version = field(app, r'^ +versionName = "([\w.-]+)"$') + "-libre"
    code = field(app, r'^ +versionCode = ([0-9]+)$')
    ndk = field(app, r'^val androidNdkVersion = "([0-9.]+)"$')
    renderer = field(read(".github/workflows/checks.yml"), r'^ +repository: fpqc/compose-content\n +ref: ([0-9a-f]{40})$')
    packages = field(workflow, r'^ +apt-get install -y --no-install-recommends ([a-z0-9 -]+)$')
    install = textwrap.fill("apt-get install -y --no-install-recommends " + packages,
                            width=81, initial_indent="      - ", subsequent_indent="        ",
                            break_on_hyphens=False)
    destination = Path("build/fdroid-draft") / revision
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
    srclibs:
      - ComposeContent@{renderer}
    rm:
      - docs/examples/Leviathan/Leviathan-provenance.zip
    prebuild:
      - mkdir -p third_party/compose-content
      - cp -R $$ComposeContent$$/renderer $$ComposeContent$$/LICENSE third_party/compose-content/
    build: bash tools/scripts/build_fdroid.sh
    ndk: {ndk}

AutoUpdateMode: None
UpdateCheckMode: None
CurrentVersion: {version}
CurrentVersionCode: {code}
""")
    print(metadata)
    print(srclib)


if __name__ == "__main__":
    main()
