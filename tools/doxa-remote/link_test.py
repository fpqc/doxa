"""Cloud 3.4 regression checks. Only disposable libraries and generated test identities."""
import base64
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
from remote_fixture import encode, frame, library, sha, uid


def public(base, name):
    path = base / name
    sp.run(["ssh-keygen", "-q", "-t", "ecdsa", "-b", "256", "-N", "", "-f", path], check=True)
    return Path(str(path) + ".pub").read_text().split()[1]


def packet(command, args, **extra):
    if command in ("stage", "commit", "delete", "replace", "invite", "invitation", "invitations", "confirm", "cancel", "revoke device"):
        extra.setdefault("expectedAccessRevision", 1)
    data = encode(dict(protocol="1.0", libraryId=library, requestId=uid(), command=command, args=args, **extra),
                  ensure_ascii=False)
    return frame(data)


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

    def invoke(self, flags, data, *, deny=False, stop=None, paused=None, trace=("link-", "assign-")):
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
                    if paused is not None:
                        paused(child)
                        return
                finally:
                    if child.poll() is None:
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
        assert self.claim["label"] not in lines
        tagged = next(line for line in lines.splitlines() if self.keys[1] in line)
        assert tagged.split(" Doxa: ")[1] == "Owner - Reader_s tablet _ _5 _ _blue_ _ _X_ _ _ _Q_"
        self.managed.write_text(lines.replace(tagged, tagged.split(" doxa-device-")[0] + " renamed by owner"))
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
                    frame(duplicate),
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


def invite_flags(f, receipt):
    temporary = dict(profileId=receipt["profileId"], grantId=receipt["invitationId"],
                     fingerprint=receipt["temporaryFingerprint"])
    return ["--invite" if flag == "--grant" else flag for flag in device(f.root, temporary)]


def reader_args(f, role="friend"):
    return dict(f.approve, createProfile=True, profileId=uid(), displayName="Alice", role=role)


def recent_invitations(f):
    assert f.admin("reader invitations")["entries"] == []
    ids = []
    for i in range(52):
        args = dict(reader_args(f), invitationId=uid(), publicKey=public(f.base, "recent-" + str(i)))
        f.admin("invite reader", **args)
        f.admin("cancel reader", invitationId=args["invitationId"])
        ids.append(args["invitationId"])
    rows = f.admin("reader invitations")["entries"]
    assert len(rows) == 50 and all(row["state"] == "cancelled" for row in rows)
    assert rows == sorted(rows, key=lambda r: (r["createdAtMillis"], r["invitationId"]), reverse=True)
    assert ids[0] not in {row["invitationId"] for row in rows}
    assert f.admin("reader invitation", invitationId=ids[0])["state"] == "cancelled"
    assert f.invoke(f.issuer, packet("invitations", {}))["entries"] == []


def unclaimed(f, expire):
    args = reader_args(f)
    # Keep a second legitimate invitation and the handler's unrelated text byte-for-byte.
    f.invoke(f.issuer, packet("invite", dict(f.approve, invitationId=uid(), publicKey=f.keys[3])))
    before = f.managed.read_bytes()
    issued = f.admin("invite reader", **args)
    assert f.managed.read_text().count(f.keys[0]) == 1
    own = f.invoke(f.issuer, packet("invitations", {}))
    assert own["issuerId"] == f.owner["grantId"] and len(own["entries"]) == 1
    assert own["entries"][0]["profileId"] == f.profile
    f.invoke(invite_flags(f, issued), packet("invitations", {}), deny=True)
    rows = f.admin("reader invitations")["entries"]
    assert len(rows) == 1 and rows[0]["displayName"] == "Alice"
    assert rows[0]["invitationId"] == f.token and rows[0]["state"] == "issued"
    assert set(rows[0]) == {"invitationId","profileId","createdAtMillis","expiresAtMillis","state","role","displayName"}
    if expire:
        path = f.root / "links" / (f.token + ".json")
        r = json.loads(path.read_bytes())
        assert r["expiresAtMillis"] - r["createdAtMillis"] == 600_000
        # Advance only this synthetic ticket past its deadline.
        for field in ("createdAtMillis", "updatedAtMillis", "expiresAtMillis"):
            r[field] -= 610_000
        path.write_text(json.dumps(r, ensure_ascii=False, sort_keys=True, separators=(",", ":")))
        f.invoke(invite_flags(f, issued), packet("enroll", f.claim), deny=True)
    else:
        assert f.admin("cancel reader", invitationId=f.token)["state"] == "cancelled"
    assert f.admin("reader invitations")["entries"][0]["state"] == ("expired" if expire else "cancelled")
    assert f.managed.read_bytes() == before
    assert f.admin("reader invitation", invitationId=f.token)["state"] == ("expired" if expire else "cancelled")
    f.invoke(invite_flags(f, issued), packet("enroll", f.claim), deny=True)
    assert not (f.root / "users" / (args["profileId"] + ".json")).exists()
    assert not (f.root / "profiles" / args["profileId"]).exists()
    assert len(f.admin("roster")["entries"]) == len(f.admin("users")["entries"]) == 1


def single_scan(f, role="manager", stop=None):
    args = reader_args(f, role)
    issued = f.admin("invite reader", **args)
    assert issued["autoConfirm"] and issued["issuerId"] == "admin" and not issued["isOwner"]
    assert issued["state"] == "issued" and issued["accessRevision"] == 1
    assert issued == f.admin("invite reader", **args)
    assert len(f.admin("users")["entries"]) == 1
    flags = invite_flags(f, issued)
    out = f.invoke(flags, packet("enroll", f.claim), stop=stop)
    points = f.trace if stop is None else {}
    status = f.admin("reader invitation", invitationId=f.token)
    accepted = f.admin("reader invitations")["entries"][0]
    assert accepted["state"] == "confirmed" and accepted["grantId"] == f.candidate
    assert status["state"] == "confirmed" and status["autoConfirm"] and status["role"] == role
    assert status["grantId"] == f.candidate and status["profileId"] == args["profileId"]
    assert status == f.admin("reader invitation", invitationId=f.token)
    if stop is None:
        assert out == status
    f.invoke(flags, packet("enroll", f.claim), deny=True)
    lines = f.managed.read_text()
    assert f.keys[0] not in lines and lines.count(f.keys[1]) == 1 and lines.endswith(f.foreign.decode())
    reader = {k: status[k] for k in ("profileId", "grantId", "fingerprint")}
    caps = call(f.gate, f.root, reader, "capabilities")
    assert caps["role"] == role and not caps["isOwner"] and caps["active"]
    assert (f.root / "profiles" / reader["profileId"] / "books").is_dir() == (role != "guest")
    if stop is not None:
        return
    # Existing users are pinned to the approved role, name and revision.
    more = dict(args, createProfile=False, invitationId=uid(), expectedAccessRevision=1, publicKey=f.keys[2])
    stat = f.root.stat()
    for changed in (dict(profileId=f.profile), dict(displayName="Other"), dict(expectedAccessRevision=2),
                    dict(role="guest" if role != "guest" else "manager"), dict(approved=False)):
        call(f.gate, f.root, None, "invite reader", {**more, **changed}, deny=True,
             expectedRootId=f"{stat.st_dev}-{stat.st_ino}")
    call(f.gate, f.root, reader, "invite reader", more, deny=True)
    second = f.admin("invite reader", **more)
    claim = dict(f.claim, invitationId=second["invitationId"], grantId=uid(), publicKey=f.keys[3])
    assert f.invoke(invite_flags(f, second), packet("enroll", claim))["state"] == "confirmed"
    existing_boundary = f.trace["link-key"]
    assert len(f.admin("users")["entries"]) == 2
    # Restricted self-linking cannot grant a role or select another user.
    same = dict(f.approve, autoConfirm=True, invitationId=uid(), publicKey=f.keys[4])
    call(f.gate, f.root, reader, "invite", dict(same, profileId=f.profile), deny=True)
    receipt = call(f.gate, f.root, reader, "invite", same, deny=role == "guest")
    if role != "guest":
        assert receipt["autoConfirm"] and receipt["issuerId"] == reader["grantId"]
        claim = dict(f.claim, invitationId=same["invitationId"], grantId=uid(), publicKey=f.keys[5])
        reply = f.invoke(invite_flags(f, receipt), packet("enroll", claim))
        assert reply["state"] == "confirmed" and reply["profileId"] == reader["profileId"]
        assert reply["role"] == role and not reply["isOwner"]
    return points, existing_boundary


def superseded(f, stop):
    # An approved enrollment interrupted just before grant publication must
    # still honor a subsequent user permission change.
    args = reader_args(f, "manager")
    issued = f.admin("invite reader", **args)
    f.invoke(invite_flags(f, issued), packet("enroll", f.claim))
    more = dict(args, createProfile=False, invitationId=uid(), expectedAccessRevision=1, publicKey=f.keys[2])
    second = f.admin("invite reader", **more)
    flags = invite_flags(f, second)
    claim = dict(f.claim, invitationId=more["invitationId"], grantId=uid(), publicKey=f.keys[3])
    if stop is not None:
        f.invoke(flags, packet("enroll", claim), stop=stop)
        assert f.keys[3] in f.managed.read_text()
    f.admin("change permission", operationId=uid(), profileId=args["profileId"],
            expectedAccessRevision=1, confirmed=True, role="friend")
    assert f.admin("reader invitation", invitationId=more["invitationId"])["state"] == "cancelled"
    f.invoke(flags, packet("enroll", claim), deny=True)
    assert all(blob not in f.managed.read_text() for blob in f.keys[2:])
    assert len(f.admin("roster")["entries"]) == 2


def account_transactions(f):
    # Every command runs with both HOME and cwd set to this disposable account.
    owner = [uid(), f.keys[0]]
    original = f.managed.read_bytes()
    generated = f"restrict ecdsa-sha2-nistp256 {owner[1]} doxa-full-{owner[0]}\n".encode()
    home = f.base

    def tx(mode, fields, answer=b"", expected=b"RK", forced=False):
        env = dict(os.environ, HOME=str(home))
        if forced:
            env["SSH_ORIGINAL_COMMAND"] = "false"
        else:
            env.pop("SSH_ORIGINAL_COMMAND", None)
        frame = ("\n".join(fields) + "\n").encode()
        with sp.Popen([f.gate, "--key-transaction", mode], env=env, cwd=home, stdin=sp.PIPE,
                      stdout=sp.PIPE, stderr=sp.PIPE) as child:
            if callable(answer):
                child.stdin.write(frame)
                child.stdin.flush()
                assert child.stdout.read(1) == b"R"
                answer()
                frame, answer = b"", b"Y"
                expected = expected[1:]
            out, err = child.communicate(input=frame + answer, timeout=10)
            assert child.returncode == 0 and out == expected and not err, (mode, out[:16], err[:96])

    tx("bootstrap", owner, expected=b"U", forced=True)
    tx("bootstrap", owner, expected=b"RC")
    tx("bootstrap", owner, b"Y\n", b"RC")
    assert f.managed.read_bytes() == original
    # First login creates .ssh only after approval in an account with no keys.
    home = f.base / "fresh-home"
    home.mkdir(mode=0o700)
    tx("bootstrap", owner, expected=b"RC")
    assert not (home / ".ssh").exists()
    tx("bootstrap", owner, b"Y")
    created = home / ".ssh/authorized_keys"
    assert created.read_bytes() == generated and created.stat().st_mode & 0o777 == 0o600
    home = f.base
    tx("bootstrap", owner, b"Y")
    tx("bootstrap", owner, b"Y")
    assert f.managed.read_bytes() == generated + original
    labeled = generated.split(b" doxa-full-")[0] + b" any custom comment!\n"
    f.managed.write_bytes(labeled + original)
    tx("bootstrap", owner, b"Y")
    assert f.managed.read_bytes() == labeled + original
    tx("remove-owner", owner, b"Y")
    assert f.managed.read_bytes() == original
    tx("bootstrap", owner, b"Y")
    root = f.root.stat()
    binding = [str(f.root), f"{root.st_dev}-{root.st_ino}", original.split()[6].decode()]
    for mode, retire, prefix in (("admin", "remove-promoted", "admin"), ("owner", "remove-owner", "full")):
        other = [uid(), f.keys[1]]
        tx(mode, binding + other, b"Y")
        assert f.managed.read_bytes().startswith(
            f"restrict ecdsa-sha2-nistp256 {other[1]} doxa-{prefix}-{other[0]}\n".encode())
        tx(retire, other, b"Y")
        assert f.managed.read_bytes() == generated + original
    companion = [uid(), f.keys[2], str(home), f.profile]
    tx("companion", binding + companion, b"Y")
    assert f.managed.read_bytes().startswith(b'restrict,command="')
    assert f" doxa-device-{companion[0]}\n".encode() in f.managed.read_bytes()
    kept = f.managed.read_bytes() + b"# unrelated \xff\n"
    rsa = f.base / "temporary-rsa"
    sp.run(["ssh-keygen", "-q", "-t", "rsa", "-b", "2048", "-N", "", "-f", rsa], check=True)
    for kind, blob in (("ssh-rsa", rsa.with_suffix(".pub").read_text().split()[1]),
                       ("ecdsa-sha2-nistp256", f.keys[3])):
        fields = owner + [blob]
        plain = f"{kind} {blob}".encode()
        for row in (b"", plain + b"\n" + plain, b"restrict " + plain, b"# " + plain,
                    plain + b" doxa-full-sample", plain + b" DOXA-device-test", plain + b" \xff"):
            f.managed.write_bytes(kept + row)
            tx("inspect-setup", fields, expected=b"C")
            assert f.managed.read_bytes() == kept + row
        for comment, ending in (("", b""), ("Setup • laptop", b"\n"), ("doxa-setup@example", b"\n")):
            row = plain + (b" " if comment else b"") + comment.encode() + ending
            digest = sha(row)
            f.managed.write_bytes(kept + row)
            tx("inspect-setup", fields, expected=b"I" + digest.encode() + b"\n" +
               base64.b64encode(comment.encode()) + b"\n")
            tx("remove-setup", fields + ["0" * 64], expected=b"C")
            assert f.managed.read_bytes() == kept + row
            tx("remove-setup", fields + [digest], b"Y")
            assert f.managed.read_bytes() == kept
        f.managed.write_bytes(kept + row)
        edited = kept + b"# edited during approval\n" + row
        tx("remove-setup", fields + [digest], lambda: f.managed.write_bytes(edited), b"RC")
        assert f.managed.read_bytes() == edited and not list(f.managed.parent.glob(".pending-*"))
        f.managed.write_bytes(original + row)
        tx("inspect-setup", fields, expected=b"C")
    f.managed.write_bytes(kept)
    tx("inspect-setup", owner + [owner[1]], expected=b"C")
    tx("inspect-setup", owner + [f.keys[2]], expected=b"C")
    assert f.managed.read_bytes() == kept


if __name__ == "__main__":
    assert len(sys.argv) == 2 and __debug__
    with tempfile.TemporaryDirectory() as tmp:
        base = Path(tmp)
        keys = [public(base, str(n)) for n in range(6)]

        def fresh():
            return Fixture(Path(tempfile.mkdtemp(dir=base)), sys.argv[1], keys)

        recent_invitations(fresh())
        account_transactions(fresh())
        print("Standalone owner transactions, approval, setup review and exact-line removal OK")
        unclaimed(fresh(), expire=True)
        unclaimed(fresh(), expire=False)
        single_scan(fresh(), role="guest")
        single_scan(fresh(), role="friend")
        # An existing-user invite has no assign-user boundary.
        superseded(fresh(), None)
        claims, existing_key = single_scan(fresh())
        superseded(fresh(), existing_key)
        assert set(claims) == {"link-consumed", "link-cleaned", "assign-user", "link-approved",
                               "link-key", "link-grant", "assign-active", "link-final"}
        for stop in claims.values():
            single_scan(fresh(), stop=stop)
        print("Single-scan roles, expiry, cancellation and eight interrupted claim boundaries OK")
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
