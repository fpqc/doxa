"""Seed only synthetic schema 4 stores for the loopback Android tests."""
import json
from pathlib import Path
import subprocess
import sys

import remote_fixture as book
from gate_test import call, grant
from role_test import assignment


def seed(base, name, payload=book.data):
    binary = Path(sys.argv[1]).resolve()
    assert binary.name == "x86_64-unknown-linux-musl"
    manifest = json.loads((binary.parent / "manifest.json").read_bytes())
    gate = base / ".local/lib/doxa-remote/gate"
    gate.parent.mkdir(parents=True)
    gate.write_bytes(binary.read_bytes())
    assert book.sha(gate.read_bytes()) == manifest["targets"][binary.name]["sha256"]
    gate.chmod(0o700)
    root = base / "volume" / name
    root.mkdir(parents=True, exist_ok=False)
    profile = book.uid()
    state = call(gate, root, None, "init", dict(profileId=profile))
    assert state["schema"] == 4 and state["access"] == "personal"
    # A fresh personal library, populated before either transport is opened.
    h = book.sha(payload)
    bundle = root / "objects" / f"{h}.{book.generation}"
    bundle.mkdir()
    record = dict(json.loads(book.record), format="EPUB", originalFilename="fixture.epub",
                  sha256=h, length=len(payload))
    (bundle / "record.json").write_bytes(book.encode(record))
    (bundle / "content").write_bytes(payload)
    return gate, root, state, bundle


def enroll(base, gate, root, state, role):
    """Use the real managed grant writer. Only the disposable reading key goes to the phone."""
    root_id = state["rootId"]

    def admin(action, args):
        return call(gate, root, None, action, args, expectedRootId=root_id)

    owner = grant(state["profileId"])
    admin("grant", owner)
    assert admin("activate", dict(owner, expectedRevision=0, exclusive=True))["access"] == "gated"
    admin("enable links", dict(profileId=owner["profileId"], exclusive=True))
    subprocess.run(["ssh-keygen", "-q", "-t", "ecdsa", "-b", "256", "-m", "PEM", "-N", "",
                    "-f", base / "reader"], check=True)
    blob = (base / "reader.pub").read_text().split()[1]
    request = assignment(blob, role)
    result = admin("assign", request)
    assert result["active"] and result["role"] == role
    return dict(root=str(root), rootId=root_id, profileId=result["profileId"],
                grantId=result["grantId"], role=role)
