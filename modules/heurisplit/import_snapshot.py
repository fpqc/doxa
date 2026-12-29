"""Copy the exact CC0 Kotlin source from a reviewed Heurisplit Git object."""
from pathlib import Path
import re
import subprocess
import sys

dest = Path(__file__).resolve().parent
repo, revision = sys.argv[1:]
if not re.fullmatch("[0-9a-f]{40}", revision):
    raise SystemExit("Expected full commit hash")


def git(*args):
    return subprocess.check_output(["git", "-C", repo, *args])


files = git("ls-tree", "-r", "--name-only", revision, "--", "src/main/kotlin").decode().splitlines()
if not files or any(not f.endswith(".kt") or ".." in f for f in files):
    raise SystemExit("Review upstream source layout")
if any(p.relative_to(dest).as_posix() not in files for p in (dest/"src").rglob("*.kt")):
    raise SystemExit("Review removed upstream sources first")
for name in ["LICENSE", *files]:
    output = dest / name
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_bytes(git("show", revision + ":" + name))
# The same marked paragraphs used for parity in the upstream repository.
fixtures = git("ls-tree", "-r", "--name-only", revision, "--", "benchmark/fixtures").decode().splitlines()
rows = [Path(name).stem.encode() + b"\t" + line for name in fixtures
        for line in git("show", revision + ":" + name).splitlines() if line.strip()]
(dest.parents[1] / "app/src/androidTest/assets/heurisplit.tsv").write_bytes(b"\n".join(rows) + b"\n")
(dest / "REVISION").write_bytes((revision + "\n").encode())
