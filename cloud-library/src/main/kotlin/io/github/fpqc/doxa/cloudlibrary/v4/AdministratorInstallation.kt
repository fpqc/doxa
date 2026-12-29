package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import java.io.PipedInputStream
import java.io.PipedOutputStream
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray

/**
 * Only for an already authenticated Full-access SSH session. No new forced command and
 * no installation. The shell command is constant. The server gets the approved public
 * fields on stdin and never sends back the contents of the account's authorized_keys.
 *
 * Hold the same locks in the same order as gate/managed.rs. The gate can service inspect
 * and roster on a second channel under our shared library lock. No writer can revoke
 * the grant or switch the library out of gated mode between that check and publication.
 * An unrelated editor must still respect the explicitly confirmed exclusive window.
 */
internal fun Host.installAdministrator(
    status: OwnerStatus, request: AdministratorRequest, recheck: () -> Unit,
) {
    val root = commandPath(status.binding.root)
    val marker = buildJsonArray {
        add(status.binding.libraryId)
        add(root)
        add(status.rootId)
    }.canonical().sha()
    val id = request.device.grantId
    require(uuidName.matches(id) && id[14] == '4' && status.rootId.matches(Regex("[0-9]+-[0-9]+")))
    require(deviceFingerprint(request.publicData) == request.fingerprint)
    val fields = listOf(root, status.rootId, marker, id, request.publicData)
        .joinToString("\n", postfix = "\n").encodeToByteArray()
    require(fields.size < 8192)
    var sent = false
    val response = try {
        PipedOutputStream().use { decision ->
            PipedInputStream(decision, 8192).use { requestStream ->
                decision.write(fields)
                execute(ADMINISTRATOR_COMMAND, requestStream) { reply ->
                    var result = reply.read()
                    if (result == 'R'.code) {
                        recheck()
                        sent = true
                        decision.write('Y'.code)
                        decision.close()
                        result = reply.read()
                    }
                    require(reply.read() == -1)
                    result
                }
            }
        }
    } catch (e: Exception) {
        if (sent) throw SetupFailure(UNCERTAIN)
        if (e is SetupFailure && e.reason != "Remote command did not complete") throw e
        throw SetupFailure("Could not check administrator access. Check Python 3 and allow two SSH sessions, then retry.")
    }
    when (response) {
        'K'.code -> if (!sent) throw SetupFailure(UNCERTAIN)
        'B'.code -> throw SetupFailure("A library or SSH key change is in progress. Wait for it to finish and try again.")
        'P'.code -> throw SetupFailure("Adding an administrator needs /usr/bin/python3. Add the public key manually instead.")
        'C'.code -> throw SetupFailure("The SSH key file changed or contains a conflicting entry. Review authorized_keys before retrying.")
        'M'.code -> throw SetupFailure("Check the Doxa section of authorized_keys and enable QR invitations before retrying.")
        'F'.code -> throw SetupFailure("The SSH key file would exceed 64 KiB. Review authorized_keys before retrying.")
        'U'.code -> throw SetupFailure("Check ownership, links and permissions. Use 700 for .ssh and 600 for authorized_keys.")
        else -> throw SetupFailure(UNCERTAIN)
    }
}

private const val UNCERTAIN =
    "Could not confirm the key change. Verify Full access on the new phone or retry with the same code."

// Linux only. No user input in shell text. Isolated Python, no third-party modules.
// A one-byte commit after the locked roster check is required even for an exact retry.
internal const val ADMINISTRATOR_COMMAND = """if [ -x /usr/bin/python3 ]; then exec /usr/bin/python3 -IS -c '
import fcntl, hashlib, os, re, signal, stat, sys

limit = 65536
uid = os.geteuid()
keys = "authorized_keys"
directory = os.O_RDONLY | os.O_DIRECTORY | os.O_NOFOLLOW
source = sys.stdin.buffer

def check(ok, code="U"):
    if not ok:
        print(code, end="", flush=True)
        sys.exit(0)

def field(pattern):
    data = source.readline(4097)
    check(data.endswith(b"\n") and re.fullmatch(pattern, data[:-1]))
    return data[:-1]

def walk(path):
    fd = os.open("/", directory)
    for part in path.split("/")[1:]:
        check(part not in ("", ".", ".."))
        child = os.open(part, directory, dir_fd=fd)
        os.close(fd)
        fd = child
    return fd

def regular(parent, name, private=False):
    # Inspect type first so opening a substituted device or pipe has no side effects.
    path = os.open(name, os.O_PATH | os.O_NOFOLLOW, dir_fd=parent)
    meta = os.fstat(path)
    check(stat.S_ISREG(meta.st_mode) and meta.st_nlink == 1 and meta.st_dev == os.fstat(parent).st_dev)
    if private:
        check(meta.st_uid == uid and stat.S_IMODE(meta.st_mode) == 0o600)
    fd = os.open("/proc/self/fd/" + str(path), os.O_RDONLY)
    os.close(path)
    return fd

def account():
    home = os.getcwd()
    check(home == os.environ.get("HOME"))
    folder = walk(home)
    user = os.fstat(folder)
    check(user.st_uid == uid and not user.st_mode & 0o022)
    ssh = os.open(".ssh", directory, dir_fd=folder)
    os.close(folder)
    meta = os.fstat(ssh)
    check(meta.st_uid == uid and meta.st_dev == user.st_dev and stat.S_IMODE(meta.st_mode) == 0o700)
    return ssh

def snapshot(ssh, name=keys):
    with os.fdopen(regular(ssh, name, True), "rb") as f:
        meta = os.fstat(f.fileno())
        data = f.read(limit+1)
        check(len(data) <= limit, "F")
        check(b"\0" not in data, "C")
        return meta.st_ino, meta.st_ctime_ns, data

def contains(data, marker, tag, blob, line):
    starts = b"# BEGIN DOXA MANAGED KEYS v1 " + marker + b" "
    ends = b"# END DOXA MANAGED KEYS v1 " + marker + b"\n"
    marks = []
    found = False
    offset = 0
    for part in data.split(b"\n"):
        row = part + b"\n"
        if part.lstrip().startswith((b"# BEGIN DOXA", b"# END DOXA", b"# doxa-managed-")):
            marks.append((offset, row))
        if row == line:
            check(not found and len(marks) != 1 and offset + len(row) <= len(data), "C")
            found = True
        else:
            check(blob[:-2] not in part and tag not in part, "C")
        offset += len(row)
    check(len(marks) == 2, "M")
    (start, header), (end, footer) = marks
    check(footer == ends and end + len(footer) <= len(data), "M")
    body = data[start+len(header):end]
    check(header == starts + hashlib.sha256(body).hexdigest().encode() + b"\n", "M")
    return found

def publish():
    root = field(rb"/[a-zA-Z0-9._/-]+").decode()
    identity = field(rb"[0-9]+-[0-9]+").decode()
    marker = field(rb"[0-9a-f]{64}")
    tag = b"doxa-admin-" + field(rb"[0-9a-f-]{36}")
    blob = field(rb"[A-Za-z0-9+/]{139}=")
    line = b"restrict ecdsa-sha2-nistp256 " + blob + b" " + tag + b"\n"
    library = walk(root)
    meta = os.fstat(library)
    check(identity == str(meta.st_dev) + "-" + str(meta.st_ino), "C")
    lock = regular(library, "lock")
    fcntl.flock(lock, fcntl.LOCK_SH | fcntl.LOCK_NB)
    ssh = account()
    fcntl.flock(ssh, fcntl.LOCK_EX | fcntl.LOCK_NB)
    prior = snapshot(ssh)
    old = prior[2]
    found = contains(old, marker, tag, blob, line)
    # Prepend so the existing file, including any unterminated final line, stays intact.
    updated = old if found else line + old
    check(len(updated) <= limit, "F")
    print("R", end="", flush=True)
    check(source.read(2) == b"Y", "C")
    signal.alarm(0)

    def current():
        check(os.path.samestat(os.fstat(library), os.fstat(walk(root))), "C")
        check(os.path.samestat(os.fstat(lock), os.fstat(regular(library, "lock"))), "C")
        check(os.path.samestat(os.fstat(ssh), os.fstat(account())), "C")
        return snapshot(ssh)

    if not found:
        temp = ".pending-" + os.urandom(16).hex()
        flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL | os.O_NOFOLLOW
        fd = os.open(temp, flags, 0o600, dir_fd=ssh)
        with os.fdopen(fd, "wb") as out:
            inode = os.fstat(fd).st_ino
            try:
                out.write(updated)
                out.flush()
                os.fsync(fd)
                stage = snapshot(ssh, temp)
                check(stage[0] == inode and stage[2] == updated and current() == prior, "C")
                os.replace(temp, keys, src_dir_fd=ssh, dst_dir_fd=ssh)
            finally:
                try:
                    if os.stat(temp, dir_fd=ssh, follow_symlinks=False).st_ino == inode:
                        os.unlink(temp, dir_fd=ssh)
                except FileNotFoundError:
                    pass
    os.fsync(ssh)
    check(current()[2] == updated, "I")
    print("K", end="", flush=True)

signal.alarm(60)
try:
    publish()
except BlockingIOError:
    check(False, "B")
except OSError:
    check(False, "I")
'; else printf P; fi"""
