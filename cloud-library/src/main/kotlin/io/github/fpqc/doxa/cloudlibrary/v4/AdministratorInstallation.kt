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
) = installApprovedKey(ADMINISTRATOR_COMMAND, status, request.device.grantId,
    request.publicData, request.fingerprint, recheck)

internal fun Host.installOwnerKey(
    status: OwnerStatus, reply: OwnerKeyReply, recheck: () -> Unit,
) = installApprovedKey(OWNER_KEY_COMMAND, status, reply.keyId, reply.publicData, reply.fingerprint, recheck)

private fun Host.installApprovedKey(
    command: String, status: OwnerStatus, id: String, publicData: String, fingerprint: String, recheck: () -> Unit,
) {
    val root = commandPath(status.binding.root)
    val marker = buildJsonArray {
        add(status.binding.libraryId)
        add(root)
        add(status.rootId)
    }.canonical().sha()
    require(uuidName.matches(id) && id[14] == '4' && status.rootId.matches(Regex("[0-9]+-[0-9]+")))
    require(deviceFingerprint(publicData) == fingerprint)
    publishKey(command, listOf(root, status.rootId, marker, id, publicData), recheck)
}

/** The first restricted grant is outside the managed section. Only an approved
 * account session may install it. Verify the same active grant under lock. */
internal fun Host.installCompanion(
    expected: OwnerStatus, device: OwnerDevice, home: String, recheck: () -> Unit,
) {
    require(expected.gated && expected.binding == device.binding &&
        expected.profileId == device.profileId && expected.rootId == device.rootId)
    device.line(home) // Validate the complete forced command, including its length.
    val root = commandPath(expected.binding.root)
    val marker = buildJsonArray {
        add(expected.binding.libraryId)
        add(root)
        add(expected.rootId)
    }.canonical().sha()
    publishKey(COMPANION_COMMAND, listOf(root, expected.rootId, marker, device.grantId,
        device.publicData, commandPath(home), device.profileId), recheck)
}

/** A fresh password or independent setup key can authorize the first generated Owner login. */
internal fun Host.installPasswordKey(id: String, publicData: String, guard: () -> Unit) {
    require(uuidName.matches(id) && id[14] == '4')
    deviceFingerprint(publicData)
    publishKey(PASSWORD_KEY_COMMAND, listOf(id, publicData), guard)
}

/** Only this credential's pinned, authenticated login may retire its public line. */
internal fun Host.retireOwnerLogin(keyId: String, requestedBy: String?, publicData: String, guard: () -> Unit) {
    val command = if (requestedBy == null) REMOVE_OWNER_COMMAND else REMOVE_PROMOTED_COMMAND
    publishKey(command, listOf(requestedBy ?: keyId, publicData), guard)
}

private fun Host.publishKey(command: String, values: List<String>, recheck: () -> Unit) {
    val password = command == PASSWORD_KEY_COMMAND
    val companion = command == COMPANION_COMMAND
    val retiring = command == REMOVE_OWNER_COMMAND || command == REMOVE_PROMOTED_COMMAND
    val uncertain = when {
        retiring -> "Could not confirm removal. Check authorized_keys from another login before retrying or deleting the local Owner key."
        password -> "Could not confirm the SSH key change. Try signing in with the saved key before retrying setup."
        companion -> "Could not confirm the device line. Verify this device in Link devices before retrying."
        else -> UNCERTAIN
    }
    val fields = values.joinToString("\n", postfix = "\n").encodeToByteArray()
    require(fields.size < 8192)
    var sent = false
    val response = try {
        PipedOutputStream().use { decision ->
            PipedInputStream(decision, 8192).use { requestStream ->
                decision.write(fields)
                execute(command, requestStream) { reply ->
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
        if (sent) throw SetupFailure(uncertain)
        if (e is SetupFailure && e.reason != "Remote command did not complete") throw e
        if (retiring) throw SetupFailure("Check SSH command access and /usr/bin/python3 before trying to remove this Owner key again.")
        if (password || companion) throw SetupFailure("Check SSH command access and /usr/bin/python3, or add the saved public key manually.")
        throw SetupFailure("Could not check SSH access. Check Python 3 and allow two SSH sessions, then retry.")
    }
    if (retiring && sent && response != 'K'.code) throw SetupFailure(uncertain)
    if (retiring && response == 'P'.code)
        throw SetupFailure("Removing the Owner key needs /usr/bin/python3. Check authorized_keys from another login.")
    if (retiring && (response == 'C'.code || response == 'M'.code))
        throw SetupFailure("Could not match one unchanged Owner key outside the managed section. Check authorized_keys for edits or duplicates.")
    when (response) {
        'K'.code -> if (!sent) throw SetupFailure(uncertain)
        'B'.code -> throw SetupFailure("A library or SSH key change is in progress. Wait for it to finish and try again.")
        'P'.code -> throw SetupFailure("Automatic key setup needs /usr/bin/python3. Add the public key manually instead.")
        'C'.code -> throw SetupFailure("The SSH key file changed or contains a conflicting entry. Review authorized_keys before retrying.")
        'M'.code -> throw SetupFailure(if (password || companion) "Check the damaged Doxa section of authorized_keys before retrying."
            else "Check the Doxa section of authorized_keys and enable QR invitations before retrying.")
        'F'.code -> throw SetupFailure("The SSH key file would exceed 64 KiB. Review authorized_keys before retrying.")
        'U'.code -> throw SetupFailure("Check ownership, links and permissions. Use 700 for .ssh and 600 for authorized_keys.")
        else -> throw SetupFailure(uncertain)
    }
}

private const val UNCERTAIN =
    "Could not confirm the key change. Verify the Owner key on the new phone or retry with the same code."

// Linux only. No user input in shell text. Isolated Python, no third-party modules.
// A one-byte commit after the locked roster check is required even for an exact retry.
private const val KEY_TRANSACTION = """if [ -x /usr/bin/python3 ]; then exec /usr/bin/python3 -IS -c '
import base64, fcntl, hashlib, os, re, signal, stat, sys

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

def home_dir():
    home = os.getcwd()
    check(home == os.environ.get("HOME"))
    folder = walk(home)
    user = os.fstat(folder)
    check(user.st_uid == uid and not user.st_mode & 0o022)
    return folder

def account(folder):
    ssh = os.open(".ssh", directory, dir_fd=folder)
    user = os.fstat(folder)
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

def locate(data, marker, tag, blob, line):
    marks = []
    found = None
    offset = 0
    for part in data.split(b"\n"):
        row = part + b"\n"
        if part.lstrip().startswith((b"# BEGIN DOXA", b"# END DOXA", b"# doxa-managed-")):
            marks.append((offset, row))
        if row == line:
            check(found is None and len(marks) != 1 and offset + len(row) <= len(data), "C")
            found = offset
        else:
            check(blob[:-2] not in part and tag not in part, "C")
        offset += len(row)
    if not marks and marker is None:
        return found
    check(len(marks) == 2, "M")
    (start, header), (end, footer) = marks
    prefix = b"# BEGIN DOXA MANAGED KEYS v1 "
    if marker is None:
        marker = header[len(prefix):len(prefix)+64]
        check(re.fullmatch(rb"[0-9a-f]{64}", marker), "M")
    starts = prefix + marker + b" "
    ends = b"# END DOXA MANAGED KEYS v1 " + marker + b"\n"
    check(footer == ends and end + len(footer) <= len(data), "M")
    body = data[start+len(header):end]
    check(header == starts + hashlib.sha256(body).hexdigest().encode() + b"\n", "M")
    return found

def publish(primary, companion=False, invited_owner=False, retire=False):
    # The command fixes the policy. No stdin field can select the bootstrap path.
    marker = None
    account_only = primary or retire
    if not account_only:
        root = field(rb"/[a-zA-Z0-9._/-]+").decode()
        identity = field(rb"[0-9]+-[0-9]+").decode()
        marker = field(rb"[0-9a-f]{64}")
        library = walk(root)
        meta = os.fstat(library)
        check(identity == str(meta.st_dev) + "-" + str(meta.st_ino), "C")
        lock = regular(library, "lock")
        fcntl.flock(lock, fcntl.LOCK_SH | fcntl.LOCK_NB)
    ident = field(rb"[0-9a-f-]{36}")
    blob = field(rb"[A-Za-z0-9+/]{139}=")
    options = b"restrict"
    if companion:
        account_path = field(rb"/[a-zA-Z0-9._/-]+")
        check(account_path == os.getcwdb(), "C")
        profile = field(rb"[0-9a-f-]{36}")
        fingerprint = base64.b64encode(hashlib.sha256(base64.b64decode(blob, validate=True)).digest()).rstrip(b"=")
        options += (b",command=\"" + account_path + b"/.local/lib/doxa-remote/gate --root " +
            root.encode() + b" --profile " + profile + b" --grant " + ident +
            b" --fingerprint SHA256:" + fingerprint + b"\"")
        tag = b"doxa-device-" + ident
        # A first grant can predate opt-in. Never bypass an existing section binding.
        try:
            os.stat("links", dir_fd=library, follow_symlinks=False)
            links = True
        except FileNotFoundError:
            links = False
    else:
        tag = (b"doxa-full-" if primary or invited_owner else b"doxa-admin-") + ident
    line = options + b" ecdsa-sha2-nistp256 " + blob + b" " + tag + b"\n"
    check(len(line) <= 8192, "F")
    home = home_dir()
    ssh = None
    prior = None
    try:
        ssh = account(home)
        fcntl.flock(ssh, fcntl.LOCK_EX | fcntl.LOCK_NB)
        prior = snapshot(ssh)
    except FileNotFoundError:
        check(not retire and (primary or companion), "M")
    old = prior[2] if prior is not None else b""
    if companion and not links and b"# BEGIN DOXA" not in old:
        marker = None
    offset = locate(old, marker, tag, blob, line)
    if retire:
        # Splice the one validated line, retaining all other bytes exactly.
        check(offset is not None, "C")
        updated = old[:offset] + old[offset+len(line):]
    else:
        # Prepend so the existing file, including any unterminated final line, stays intact.
        updated = old if offset is not None else line + old
    check(len(updated) <= limit, "F")
    print("R", end="", flush=True)
    check(source.read(2) == b"Y", "C")
    signal.alarm(0)

    # Create only with explicit setup approval. Exclusive creation
    # detects a competing writer and never truncates a newly appeared key file.
    if prior is None:
        check((primary or companion) and os.path.samestat(os.fstat(home), os.fstat(home_dir())), "C")
        os.umask(0o077)
        if ssh is None:
            os.mkdir(".ssh", 0o700, dir_fd=home)
            os.fsync(home)
            ssh = account(home)
            fcntl.flock(ssh, fcntl.LOCK_EX | fcntl.LOCK_NB)
        check(os.path.samestat(os.fstat(ssh), os.fstat(account(home))), "C")
        fd = os.open(keys, os.O_CREAT | os.O_EXCL | os.O_WRONLY | os.O_NOFOLLOW, 0o600, dir_fd=ssh)
        with os.fdopen(fd, "wb"):
            inode = os.fstat(fd).st_ino
            os.fsync(fd)
        os.fsync(ssh)
        prior = snapshot(ssh)
        check(prior[0] == inode and not prior[2], "C")

    def current():
        if not account_only:
            check(os.path.samestat(os.fstat(library), os.fstat(walk(root))), "C")
            check(os.path.samestat(os.fstat(lock), os.fstat(regular(library, "lock"))), "C")
        check(os.path.samestat(os.fstat(ssh), os.fstat(account(home_dir()))), "C")
        return snapshot(ssh)

    if updated != old:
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
    publish("""

private const val KEY_RESULT = """)
except FileExistsError:
    check(False, "C")
except (PermissionError, NotADirectoryError, IsADirectoryError):
    check(False, "U")
except BlockingIOError:
    check(False, "B")
except OSError:
    check(False, "I")
'; else printf P; fi"""

internal const val ADMINISTRATOR_COMMAND = KEY_TRANSACTION + "False" + KEY_RESULT
internal const val OWNER_KEY_COMMAND = KEY_TRANSACTION + "False, False, True" + KEY_RESULT
internal const val COMPANION_COMMAND = KEY_TRANSACTION + "False, True" + KEY_RESULT
internal const val PASSWORD_KEY_COMMAND = KEY_TRANSACTION + "True" + KEY_RESULT
internal const val REMOVE_OWNER_COMMAND = KEY_TRANSACTION + "True, retire=True" + KEY_RESULT
internal const val REMOVE_PROMOTED_COMMAND = KEY_TRANSACTION + "False, retire=True" + KEY_RESULT
