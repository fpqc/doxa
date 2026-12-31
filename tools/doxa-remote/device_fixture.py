"""Disposable personal SFTP server for CloudVaultStorageTest.deviceEnrollment.

Start with the packaged x86_64 helper and --sftp. Send the public line on
stdin, then "revoke". Repeat for a replacement device after key loss, or
use --admin to exercise the Owner prompt. No helper command is granted.
For a v4 restricted Reader login use pixel_test.py instead.
"""
import base64
import json
from pathlib import Path
import sys
import tempfile
import uuid

import remote_fixture as book
from pixel_store import seed
from ssh_fixture import sftp_server


def exercise(base):
    assert "--sftp" in sys.argv and set(sys.argv[2:]) <= {"--sftp", "--admin"}
    admin = "--admin" in sys.argv
    _, _, _, bundle = seed(base, "books")
    with sftp_server(base) as config:
        auth = base / "client.pub"
        auth.write_text("")
        print(json.dumps(dict(config, root="/books", launcher="sftp", library=book.library)), flush=True)
        previous = None
        for _ in range(1 if admin else 2):
            line = sys.stdin.readline(8193).strip()
            if not line:
                break
            prefix = "restrict " if admin else 'restrict,command="internal-sftp" '
            algo = "ecdsa-sha2-nistp256 "
            assert line.startswith(prefix + algo)
            public, tag = line[len(prefix + algo):].split(" ")
            label = "doxa-full-" if admin else "doxa-device-"
            assert tag.startswith(label) and uuid.UUID(tag[len(label):]).version == 4
            blob = base64.b64decode(public, validate=True)
            assert len(blob) == 104 and public != previous
            previous = public
            auth.write_text(algo + public + " " + tag + "\n")
            print("linked", flush=True)
            if sys.stdin.readline().strip() != "revoke":
                break
            auth.write_text("")
            print("revoked", flush=True)
        assert (bundle / "content").read_bytes() == book.data


if __name__ == "__main__":
    with tempfile.TemporaryDirectory(dir=Path.home(), prefix="doxa-test-grant-") as tmp:
        exercise(Path(tmp))
