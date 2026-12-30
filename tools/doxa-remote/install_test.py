"""Exercise the spec's literal exec-stdin installer on synthetic bytes only.

Linux prerequisites: dash, bash, busybox, shellcheck, libseccomp2.
Optionally set BUSYBOX_DYNAMIC to also test a PATH-dependent BusyBox.
"""
import ctypes as c
import errno
import hashlib
import os
from pathlib import Path
import re
import select
import shlex
import shutil
import subprocess
import tempfile
import unittest

SPEC = Path(__file__).resolve().parents[2] / "docs/archive/cloud/doxa-remote.md"
TEMPLATE = SPEC.read_bytes().split(b"#### Fixed exec-stdin command\n")[1].split(
    b"```sh\n", 1)[1].split(b"\n```", 1)[0]
TEMPLATE_SHA256 = "c1f292261b4e405a84a7331b02bd5eff77c28e0daa7962840f75458802c6c757"
DATA = bytes(range(256)) * 5
DIGEST = hashlib.sha256(DATA).hexdigest()
SHELLS = [("dash",), ("bash", "--posix"), ("busybox", "sh")]
if os.getenv("BUSYBOX_DYNAMIC"):
    SHELLS.append((os.environ["BUSYBOX_DYNAMIC"], "sh"))


def command(digest):
    if not re.fullmatch("[0-9a-f]{64}", digest):
        raise ValueError("invalid manifest digest")
    return TEMPLATE.replace(b"<DIGEST>", digest.encode("ascii"))


def deny_links():
    """Restrict only this child and its descendants, never the host."""
    lib = c.CDLL("libseccomp.so.2")
    lib.seccomp_init.restype = c.c_void_p
    ctx = c.c_void_p(lib.seccomp_init(0x7fff0000))  # SCMP_ACT_ALLOW
    if not ctx:
        raise RuntimeError("seccomp_init failed")
    for name in (b"link", b"linkat"):
        nr = lib.seccomp_syscall_resolve_name(name)
        if nr == -1 or lib.seccomp_rule_add(ctx, 0x50000 | errno.EPERM, nr, 0):
            raise RuntimeError("could not deny hard links")
    if lib.seccomp_load(ctx):
        raise RuntimeError("seccomp_load failed")


class InstallTest(unittest.TestCase):
    def test_template(self):
        self.assertEqual(hashlib.sha256(TEMPLATE).hexdigest(), TEMPLATE_SHA256)
        self.assertEqual(TEMPLATE.count(b"<DIGEST>"), 1)
        for digest in (DIGEST, "0" * 64, "f" * 64):
            self.assertEqual(command(digest).replace(digest.encode(), b"<DIGEST>"), TEMPLATE)
        for invalid in ("g" * 64, "A" * 64, DIGEST[:-1], DIGEST + "\n"):
            with self.assertRaises(ValueError):
                command(invalid)

    def test_shellcheck(self):
        request = command(DIGEST)
        for source in (request, shlex.split(request.decode())[2].encode()):
            subprocess.run(["shellcheck", "-s", "sh", "-"], input=source, check=True)

    def exercise(self, shell, case):
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            tools = root / "bin"
            tools.mkdir()
            exe = Path(shutil.which(shell[0])).absolute()
            busy = shell[-1] == "sh"
            for name in ("mkdir", "dd", "wc", "chmod", "ln", "rm", "sha256sum"):
                if name == "sha256sum" and case == "no hash":
                    continue
                (tools / name).symlink_to(exe if busy else shutil.which(name))
            env = {"PATH": str(tools), "LC_ALL": "C"}
            digest = "b" * 64 if case == "wrong hash" else DIGEST
            request = command(digest)
            if case == "nonhex":
                request = request.replace(digest.encode(), b"z" * 64)
            # Dispatch the exact sh -c argument to each interpreter, not the host sh.
            argv = shlex.split(request.decode("ascii"))
            self.assertEqual(argv[:2], ["sh", "-c"])
            self.assertEqual(len(argv), 3)
            dest = root / ".local/lib/doxa-remote" / digest
            target = dest / "doxa-remote"
            stage = dest / ".stage"
            sentinel = root / ".stage"
            sentinel.write_bytes(b"keep")
            if case in ("existing stage", "existing file"):
                dest.mkdir(parents=True)
                (stage if case == "existing stage" else target).write_bytes(b"keep")
            size = len(DATA) + (case == "wrong length")
            payload = f"{size}\n".encode() + DATA
            if case == "short":
                payload = payload[:-1]
            elif case not in ("cancel", "collision", "ok", "deny link"):
                payload += b"PUBLISH\n"
                if case == "surplus":
                    payload += b"x"
            with subprocess.Popen([exe, *shell[1:], *argv[1:]], cwd=root, env=env,
                                  stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                  stderr=subprocess.PIPE,
                                  preexec_fn=deny_links if case == "deny link" else None) as child:
                prefix = b""
                try:
                    if case in ("collision", "ok", "deny link"):
                        child.stdin.write(payload)
                        child.stdin.flush()
                        self.assertTrue(select.select([child.stdout], [], [], 5)[0])
                        prefix = child.stdout.readline()
                        self.assertEqual(prefix, b"VERIFIED\n")
                        self.assertFalse(target.exists())
                        self.assertEqual(stage.stat().st_mode & 0o777, 0o600)
                        if case == "collision":
                            target.write_bytes(b"keep")
                        payload = b"PUBLISH\n"
                    out, err = child.communicate(payload, timeout=5)
                finally:
                    if child.poll() is None:
                        child.kill()
                proc = subprocess.CompletedProcess(shell, child.returncode, prefix + out, err)
            self.assertEqual(proc.returncode == 0, case == "ok", proc)
            if case == "ok":
                self.assertEqual(proc.stdout, b"VERIFIED\n")
                self.assertEqual(target.read_bytes(), DATA)
                self.assertEqual(target.stat().st_mode & 0o777, 0o700)
            elif case in ("existing file", "collision"):
                self.assertEqual(target.read_bytes(), b"keep")
            else:
                self.assertFalse(target.exists())
            if case == "existing stage":
                self.assertEqual(stage.read_bytes(), b"keep")
            else:
                self.assertFalse(stage.exists())
            self.assertEqual(sentinel.read_bytes(), b"keep")
            if case == "no hash":
                self.assertEqual(proc.returncode, 20, proc)
                self.assertFalse(dest.exists())
            if case == "deny link":
                self.assertEqual(proc.returncode, 21, proc)
                self.assertEqual(proc.stdout, b"VERIFIED\n")

    def test_matrix(self):
        for shell in SHELLS:
            cases = ["ok", "wrong hash", "short", "surplus", "cancel", "collision",
                     "existing stage", "nonhex", "existing file", "wrong length", "deny link"]
            # Some ash builds have internal applets even with an empty PATH.
            result = subprocess.run([*shell, "-c", "PATH=/nonexistent; command -v sha256sum"],
                                    capture_output=True, timeout=5)
            if result.returncode:
                cases.append("no hash")
            print(*shell, len(cases), "cases, no-hash test:", "no hash" in cases, flush=True)
            for case in cases:
                with self.subTest(shell=shell, case=case):
                    self.exercise(shell, case)


if __name__ == "__main__":
    unittest.main()
