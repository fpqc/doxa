"""Disposable loopback OpenSSH server for CloudVaultStorageTest.deviceEnrollment.

Supply the packaged x86_64 helper path. Read one JSON config from stdout.
Send the single generated device line on stdin, then "revoke", then EOF.
Only the public key and UUID are taken from the line. Construct the forced
command independently and refuse any differing prefix before authorizing it.
"""
import base64
import json
from pathlib import Path
import re
import sys
import tempfile
import uuid

from ssh_fixture import server, sftp_server
import test as t


def exercise(base):
    binary = Path(t.exe[0]).resolve()
    assert binary.name == "x86_64-unknown-linux-musl"
    payload = binary.read_bytes()
    path = base / ".local/lib/doxa-remote" / t.sha(payload) / "doxa-remote"
    path.parent.mkdir(parents=True)
    path.write_bytes(payload)
    path.chmod(0o700)
    t.exe = [str(path)]
    t.record = t.encode(dict(json.loads(t.record), format="EPUB", originalFilename="test.epub"))
    t.scope["recordDigest"] = t.sha(t.record)
    plain = "--sftp" in sys.argv
    (base / "volume").mkdir()
    t.setup(base / "volume" / "books")
    t.call("commit", dict(scope=t.scope))
    with (sftp_server(base) if plain else server(base, "false")) as config:
        auth = base / ("client.pub" if plain else "authorized")
        auth.write_text("")
        print(json.dumps(dict(config, root="/books" if plain else str(t.root), launcher="sftp" if plain else str(path), library=t.library)), flush=True)
        line = sys.stdin.readline(8193).strip()
        if not line:
            return
        prefix = f'restrict,command="{path} --root {t.root}" ecdsa-sha2-nistp256 '
        if plain:
            prefix = 'restrict,command="internal-sftp" ecdsa-sha2-nistp256 '
        assert line.startswith(prefix)
        public, tag = line[len(prefix):].split(" ")
        assert re.fullmatch(r"doxa-device-[a-f0-9-]{36}", tag)
        assert uuid.UUID(tag[12:]).version == 4
        assert len(base64.b64decode(public, validate=True)) == 104
        if plain:
            prefix = "ecdsa-sha2-nistp256 "
        auth.write_text(prefix + public + " " + tag + "\n")
        print("linked", flush=True)
        if sys.stdin.readline().strip() == "revoke":
            auth.write_text("")
            print("revoked", flush=True)
            sys.stdin.readline()
        assert t.live().read_bytes() == t.data


if __name__ == "__main__":
    with tempfile.TemporaryDirectory(dir=Path.home(), prefix="doxa-test-grant-") as tmp:
        exercise(Path(tmp))
