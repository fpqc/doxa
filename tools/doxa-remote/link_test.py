"""Cloud 3.4 regression checks. Only disposable libraries and generated test identities."""
import json
import os
from pathlib import Path
import shutil
import signal
import struct
import subprocess as sp
import sys
import tempfile
import time

from gate_test import call, device, grant
from ssh_fixture import managed_parts
from test import uid, library


def public(base, name):
    path = base / name
    sp.run(["ssh-keygen", "-q", "-t", "ecdsa", "-b", "256", "-N", "", "-f", path], check=True)
    return Path(str(path) + ".pub").read_text().split()[1]


def packet(command, args, **extra):
    if command in ("stage", "commit", "delete", "replace", "invite", "invitation", "confirm", "cancel", "revoke device"):
        extra.setdefault("expectedAccessRevision", 1)
    data = json.dumps(dict(protocol="1.0", libraryId=library, requestId=uid(), command=command, args=args, **extra),
                      ensure_ascii=False, sort_keys=True, separators=(",", ":")).encode()
    return struct.pack(">I", len(data)) + data


class Fixture:
    def __init__(self, base, binary, keys):
        self.base = base
        self.gate = base / ".local/lib/doxa-remote/gate"
        self.gate.parent.mkdir(parents=True)
        shutil.copy2(binary, self.gate)
        self.root = base / "library"
        self.root.mkdir()
        self.managed = base / ".ssh/authorized_keys"
        self.managed.parent.mkdir(mode=0o700)
        self.managed.touch(mode=0o600, exist_ok=False)
        self.foreign = b"# handler comment with trailing spaces  \n\n"
        self.managed.write_bytes(self.foreign)
        self.profile = uid()
        self.owner = grant(self.profile)
        self.keys = keys
        self.admin("init", profileId=self.profile)
        self.admin("grant", **self.owner)
        self.admin("activate", profileId=self.profile, exclusive=True, expectedRevision=0,
                   grantId=self.owner["grantId"], fingerprint=self.owner["fingerprint"])
        self.admin("enable links", profileId=self.profile, exclusive=True)
        assert managed_parts(self.managed) == (b"", b"", self.foreign)
        self.token = uid()
        self.candidate = uid()
        self.approve = dict(invitationId=self.token, approved=True, publicKey=keys[0])
        self.claim = dict(invitationId=self.token, grantId=self.candidate, publicKey=keys[1],
                          label="Reader's tablet · $5 & (blue) ; <X> | * `Q`")
        self.issuer = device(self.root, self.owner)

    def admin(self, command, **args):
        stat = self.root.stat()
        extra = {} if command in ("init", "inspect") else {"expectedRootId": f"{stat.st_dev}-{stat.st_ino}"}
        return call(self.gate, self.root, None, command, args, **extra)

    def invoke(self, flags, data, *, deny=False, stop=None, trace=("link-", "assign-")):
        env = dict(os.environ, DOXA_TRACE="1")
        if flags != ["--admin"]:
            env["SSH_ORIGINAL_COMMAND"] = "false"
        if stop is not None:
            env["DOXA_STOP"] = str(stop)
            with sp.Popen([self.gate, *flags], env=env, stdin=sp.PIPE, stdout=sp.PIPE, stderr=sp.PIPE) as child:
                try:
                    child.stdin.write(data)
                    child.stdin.close()
                    deadline = time.monotonic() + 5
                    while True:
                        pid, status = os.waitpid(child.pid, os.WNOHANG | os.WUNTRACED)
                        if pid:
                            assert os.WIFSTOPPED(status) and os.WSTOPSIG(status) == signal.SIGSTOP
                            break
                        assert time.monotonic() < deadline
                        time.sleep(.005)
                finally:
                    child.kill()
                    child.wait(timeout=5)
                assert child.returncode == -signal.SIGKILL
            return
        p = sp.run([self.gate, *flags], input=data, env=env, capture_output=True, timeout=5)
        assert len(p.stdout) >= 4 and len(p.stdout) == 4 + int.from_bytes(p.stdout[:4], "big")
        reply = json.loads(p.stdout[4:])
        assert reply["ok"] == (p.returncode == 0) == (not deny), reply.get("code")
        assert self.claim["label"].encode() not in p.stderr
        if deny:
            assert p.returncode == 1 and "result" not in reply
            return
        self.trace = {name: int(i) for i, name in (line.split() for line in p.stderr.decode().splitlines())
                      if name.startswith(trace)}
        return reply["result"]

    def status(self):
        return call(self.gate, self.root, self.owner, "invitation", dict(invitationId=self.token))

    def run(self, stop_phase=None, stop=None, *, revoke=False):
        points = {}
        for command, args in (("invite", self.approve), ("enroll", self.claim), ("confirm", None)):
            if command == "confirm":
                status = self.status()
                assert status["state"] == "pending" and status["label"] == self.claim["label"]
                args = dict(invitationId=self.token, grantId=self.candidate,
                            fingerprint=status["fingerprint"], confirmed=True)
            flags = self.issuer if command != "enroll" else self.temp
            frame = packet(command, args)
            if command == stop_phase:
                self.invoke(flags, frame, stop=stop)
                if command == "enroll":
                    # The client cannot infer from EOF that a claim is still available.
                    assert self.status()["state"] == "pending"
                    assert self.keys[0] not in self.managed.read_text()
                    assert self.keys[1] not in self.managed.read_text()
                    continue
                if command == "confirm":
                    if revoke:
                        return self.revoke_published(self.token, flags, frame)
                    assert self.status()["state"] == "confirmed"
            out = self.invoke(flags, frame)
            points.update({name: (command, i) for name, i in self.trace.items()})
            if command == "invite":
                temporary = dict(self.owner, grantId=self.token, fingerprint=out["temporaryFingerprint"])
                self.temp = ["--invite" if f == "--grant" else f for f in device(self.root, temporary)]
        assert out["state"] == "confirmed"
        self.invoke(self.temp, packet("enroll", self.claim), deny=True)
        lines = self.managed.read_text()
        assert self.keys[0] not in lines and lines.count(self.keys[1]) == 1
        assert "Reader" not in lines
        assert managed_parts(self.managed)[2] == self.foreign
        assert len(self.admin("roster")["entries"]) == 2
        return points

    def revoke_published(self, receipt_id, flags, frame):
        # The roster committed but the helper died before finalizing its receipt.
        path = self.root / "links" / f"{receipt_id}.json"
        before = json.loads(path.read_bytes())
        assert before["state"] == "approved"
        key = before["candidate"]["key"]
        blob = before["candidate"]["publicKey"]
        assert any(dict(key, revoked=False).items() <= row.items() for row in self.admin("roster")["entries"])
        assert self.managed.read_text().count(blob) == 1

        revoke = dict(grantId=key["grantId"], fingerprint=key["fingerprint"])
        assert not self.admin("revoke", **revoke)["active"]
        after = json.loads(path.read_bytes())
        assert after == dict(before, state="confirmed", updatedAtMillis=after["updatedAtMillis"]), receipt_id
        assert not self.admin("revoke", **revoke)["active"]
        self.invoke(flags, frame, deny=True)
        assert json.loads(path.read_bytes()) == after
        assert blob not in self.managed.read_text()
        call(self.gate, self.root, key, "capabilities", deny="DENIED")
        roster = self.admin("roster")
        assert any(dict(key, revoked=True).items() <= row.items() for row in roster["entries"])
        # The historical receipt must not block an otherwise clean withdrawal.
        assert self.admin("withdraw", profileId=self.profile, expectedRevision=roster["revision"],
                          exclusive=True, confirmed=True, handoffId=uid(),
                          rosterDigest=roster["rosterDigest"])["access"] == "fallback"

    def recover(self, stop=None):
        frame = packet("recover", self.recovery_request(), root=str(self.root),
                       expectedRootId=self.admin("roster")["rootId"])
        self.invoke(["--admin"], frame, stop=stop)
        if stop is None:
            return self.trace["link-grant"]
        self.revoke_published(self.candidate, ["--admin"], frame)

    def framing(self):
        before = self.managed.read_bytes()
        valid = packet("invite", self.approve)
        duplicate = valid[4:].replace(b'"approved":true', b'"approved":true,"approved":true')
        for bad in (valid[:3], valid[:-1], valid + b"extra", struct.pack(">I", 65537),
                    struct.pack(">I", len(duplicate)) + duplicate,
                    packet("invite", dict(self.approve, label="extra")),
                    packet("invite", dict(self.approve, approved="true"))):
            self.invoke(self.issuer, bad, deny=True)
            assert self.managed.read_bytes() == before
            assert list((self.root / "links").glob("*.json")) == []

    def edit_outside(self):
        # An administrator may add independent keys before and after the block.
        before = f'restrict ecdsa-sha2-nistp256 {self.keys[4]} first  \n'.encode()
        after = self.foreign + f'ecdsa-sha2-nistp256 {self.keys[5]} last\n'.encode()
        self.managed.write_bytes(before + self.managed.read_bytes() + after[len(self.foreign):])
        invitation = self.invoke(self.issuer, packet("invite", self.approve))
        assert invitation["state"] == "issued"
        prefix, body, suffix = managed_parts(self.managed)
        assert (prefix, suffix) == (before, after) and self.keys[0].encode() in body
        # Edit a foreign comment again between issuing and cancelling the same invitation.
        suffix += b"  # second administrator\n"
        self.managed.write_bytes(self.managed.read_bytes() + b"  # second administrator\n")
        self.invoke(self.issuer, packet("cancel", dict(invitationId=self.token)))
        assert managed_parts(self.managed) == (before, b"", suffix)

    def invalid_sections(self):
        begin, end = self.managed.read_bytes().removesuffix(self.foreign).splitlines(keepends=True)
        bad = [b"", begin, end, end + begin, begin + begin + end + end, (begin + end) * 2,
               begin.replace(b" v1 ", b" v2 ") + end, begin + end[:-2] + b"!\n",
               begin + b"# unapproved edit\n" + end]
        for block in bad:
            damaged = block + self.foreign
            self.managed.write_bytes(damaged)
            self.invoke(self.issuer, packet("invite", self.approve), deny=True)
            assert self.managed.read_bytes() == damaged
            assert not list((self.root / "links").glob("*.json"))

    def duplicate_outside(self, candidate):
        # The same public key outside the managed block could carry different restrictions.
        index = 1 if candidate else 0
        foreign = f'restrict ecdsa-sha2-nistp256 {self.keys[index]} independent\n'.encode()
        if candidate:
            receipt = self.invoke(self.issuer, packet("invite", self.approve))
            temporary = dict(self.owner, grantId=self.token, fingerprint=receipt["temporaryFingerprint"])
            flags = ["--invite" if f == "--grant" else f for f in device(self.root, temporary)]
            self.invoke(flags, packet("enroll", self.claim))
            args = dict(invitationId=self.token, grantId=self.candidate,
                        fingerprint=self.status()["fingerprint"], confirmed=True)
            # The collision appears after the issuer reviewed the candidate.
            self.managed.write_bytes(foreign + self.managed.read_bytes())
            self.invoke(self.issuer, packet("confirm", args), deny=True)
            assert managed_parts(self.managed) == (foreign, b"", self.foreign)
        else:
            self.managed.write_bytes(self.managed.read_bytes() + foreign)
            self.invoke(self.issuer, packet("invite", self.approve), deny=True)
            assert managed_parts(self.managed) == (b"", b"", self.foreign + foreign)
        assert len(self.admin("roster")["entries"]) == 1

    def quotas(self):
        for i in range(5):
            token = uid()
            args = dict(self.approve, invitationId=token, publicKey=self.keys[i])
            self.invoke(self.issuer, packet("invite", args))
            self.invoke(self.issuer, packet("invite", dict(self.approve, invitationId=uid(),
                                                           publicKey=self.keys[5])), deny=True)
            self.invoke(self.issuer, packet("cancel", dict(invitationId=token)))
        self.invoke(self.issuer, packet("invite", dict(self.approve, publicKey=self.keys[5])), deny=True)
        assert len(list((self.root / "links").glob("*.json"))) == 5

    def recovery_request(self):
        fingerprint = sp.check_output(["ssh-keygen", "-lf", self.base.parent/"0.pub"], text=True).split()[1]
        return dict(profileId=self.profile, label="Recovery", publicKey=self.keys[0],
                    grantId=self.candidate, fingerprint=fingerprint, confirmed=True)

    def capacity(self):
        for _ in range(4):
            self.admin("grant", **grant(self.profile))
        self.invoke(self.issuer, packet("invite", self.approve), deny=True)
        # Full-access replacement remains possible even at the delegated-device cap.
        request = self.recovery_request()
        assert self.admin("recover", **request)["active"]
        assert self.admin("recover", **request)["active"]
        assert len(self.admin("roster")["entries"]) == 6
        assert self.managed.read_text().count(self.keys[0]) == 1


if __name__ == "__main__":
    assert len(sys.argv) == 2 and __debug__
    with tempfile.TemporaryDirectory() as tmp:
        base = Path(tmp)
        keys = [public(base, str(n)) for n in range(6)]

        def fresh():
            return Fixture(Path(tempfile.mkdtemp(dir=base)), sys.argv[1], keys)

        trial = fresh()
        trial.framing()
        boundaries = trial.run()
        assert set(boundaries) == {"link-intent", "link-temporary", "link-consumed", "link-cleaned",
                                   "link-approved", "link-key", "link-grant", "link-final"}
        for phase, index in boundaries.values():
            fresh().run(phase, index)
        # Recover and confirm have different fault traces. Locate each publication independently.
        fresh().recover(stop=fresh().recover())
        fresh().run(*boundaries["link-grant"], revoke=True)
        fresh().edit_outside()
        fresh().invalid_sections()
        fresh().duplicate_outside(candidate=False)
        fresh().duplicate_outside(candidate=True)
        fresh().quotas()
        fresh().capacity()
        print("Cloud 3.4 framing, labels, quotas, recovery, post-publication revocation and 8 interrupted link boundaries OK")
