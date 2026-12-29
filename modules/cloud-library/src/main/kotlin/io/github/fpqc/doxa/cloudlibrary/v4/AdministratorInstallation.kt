package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.Base64
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray

/**
 * Only for an already authenticated Full-access SSH session. No new forced command and
 * no gate installation. Only a verified helper path and a fixed mode go on the command line.
 * The server gets the approved public fields on stdin and never sends back authorized_keys.
 *
 * Hold the same locks in the same order as gate/managed.rs. The gate can service inspect
 * and roster on a second channel under our shared library lock. No writer can revoke
 * the grant or switch the library out of gated mode between that check and publication.
 * An unrelated editor must still respect the explicitly confirmed exclusive window.
 */
internal fun Host.installAdministrator(
    tool: String, status: OwnerStatus, request: AdministratorRequest, recheck: () -> Unit,
) = installApprovedKey(tool, KeyMode.ADMIN, status, request.device.grantId,
    request.publicData, request.fingerprint, recheck)

internal fun Host.installOwnerKey(
    tool: String, status: OwnerStatus, reply: OwnerKeyReply, recheck: () -> Unit,
) = installApprovedKey(tool, KeyMode.OWNER, status, reply.keyId, reply.publicData, reply.fingerprint, recheck)

private fun Host.installApprovedKey(
    tool: String, mode: KeyMode, status: OwnerStatus, id: String, publicData: String, fingerprint: String, recheck: () -> Unit,
) {
    val root = commandPath(status.binding.root)
    val marker = buildJsonArray {
        add(status.binding.libraryId)
        add(root)
        add(status.rootId)
    }.canonical().sha()
    require(uuidName.matches(id) && id[14] == '4' && status.rootId.matches(Regex("[0-9]+-[0-9]+")))
    require(deviceFingerprint(publicData) == fingerprint)
    publishKey(tool, mode, listOf(root, status.rootId, marker, id, publicData), recheck)
}

/** The first restricted grant is outside the managed section. Only an approved
 * account session may install it. Verify the same active grant under lock. */
internal fun Host.installCompanion(
    tool: String, expected: OwnerStatus, device: OwnerDevice, home: String, recheck: () -> Unit,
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
    publishKey(tool, KeyMode.COMPANION, listOf(root, expected.rootId, marker, device.grantId,
        device.publicData, commandPath(home), device.profileId), recheck)
}

/** A fresh password or independent setup key can authorize the first generated Owner login. */
internal fun Host.installPasswordKey(tool: String, id: String, publicData: String, guard: () -> Unit) {
    require(uuidName.matches(id) && id[14] == '4')
    deviceFingerprint(publicData)
    publishKey(tool, KeyMode.BOOTSTRAP, listOf(id, publicData), guard)
}

/** Only this credential's pinned, authenticated login may retire its public line. */
internal fun Host.retireOwnerLogin(tool: String, keyId: String, requestedBy: String?, publicData: String, guard: () -> Unit) {
    val mode = if (requestedBy == null) KeyMode.REMOVE_OWNER else KeyMode.REMOVE_PROMOTED
    publishKey(tool, mode, listOf(requestedBy ?: keyId, publicData), guard)
}

private enum class KeyMode(val wire: String) {
    ADMIN("admin"), OWNER("owner"), COMPANION("companion"), BOOTSTRAP("bootstrap"),
    REMOVE_OWNER("remove-owner"), REMOVE_PROMOTED("remove-promoted"),
    INSPECT_SETUP("inspect-setup"), REMOVE_SETUP("remove-setup");

    fun command(tool: String) = "$tool --key-transaction $wire"
}

private fun Host.publishKey(tool: String, mode: KeyMode, values: List<String>, recheck: () -> Unit) {
    val password = mode == KeyMode.BOOTSTRAP
    val companion = mode == KeyMode.COMPANION
    val retiring = mode == KeyMode.REMOVE_OWNER || mode == KeyMode.REMOVE_PROMOTED
    val setup = mode == KeyMode.REMOVE_SETUP
    val uncertain = when {
        setup -> "Could not confirm removal of the setup key. Check authorized_keys before retrying."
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
                execute(mode.command(tool), requestStream) { reply ->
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
        if (retiring || setup) throw SetupFailure("Check SSH command access and permission to run the key utility before retrying removal.")
        if (password || companion) throw SetupFailure("Check SSH command access or add the saved public key manually.")
        throw SetupFailure("Could not check SSH access. Allow the key utility to run and permit two SSH sessions, then retry.")
    }
    if ((retiring || setup) && sent && response != 'K'.code) throw SetupFailure(uncertain)
    if (setup && (response == 'C'.code || response == 'M'.code))
        throw SetupFailure("The setup key changed or is no longer unique. Review authorized_keys and inspect it again.")
    if (retiring && (response == 'C'.code || response == 'M'.code))
        throw SetupFailure("Could not match one unchanged Owner key outside the managed section. Check authorized_keys for edits or duplicates.")
    when (response) {
        'K'.code -> if (!sent) throw SetupFailure(uncertain)
        'B'.code -> throw SetupFailure("A library or SSH key change is in progress. Wait for it to finish and try again.")
        'I'.code -> throw SetupFailure("Could not finish the key file update. Check server storage and authorized_keys before retrying.")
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

/** Ephemeral scope for one optional cleanup. No editable fields or private keys. */
class SetupKeyReview internal constructor(
    val host: String, val port: Int, val user: String, internal val pin: String,
    internal val keyId: String, internal val publicData: String, internal val setupPublicData: String,
    val lineDigest: String, val comment: String,
) {
    val setupFingerprint = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(
        java.security.MessageDigest.getInstance("SHA-256").digest(setupBlob(setupPublicData))
    )
}

internal fun setupBlob(value: String): ByteArray {
    require(value.length in 1..4096)
    val bytes = Base64.getDecoder().decode(value)
    require(Base64.getEncoder().encodeToString(bytes) == value)
    return bytes
}

internal fun Host.inspectSetupLine(
    tool: String, id: String, owner: String, setup: String,
): Pair<String, String> {
    val input = "$id\n$owner\n$setup\n".encodeToByteArray()
    try {
        val reply = execute(KeyMode.INSPECT_SETUP.command(tool), input.inputStream()) {
            it.bounded(1 + 64 + 1 + 5464 + 1).decodeToString(throwOnInvalidSequence = true)
        }
        when (reply) {
            "C", "M" -> throw SetupFailure("Could not identify one unrestricted setup key. Review authorized_keys manually.")
            "U" -> throw SetupFailure("Check ownership and permissions of .ssh and authorized_keys before inspecting this key.")
            "B" -> throw SetupFailure("An SSH key change is in progress. Wait for it to finish and try again.")
        }
        val fields = reply.split('\n')
        require(fields.size == 3 && fields[2].isEmpty() && fields[0].startsWith('I'))
        val digest = fields[0].drop(1)
        require(hashName.matches(digest))
        val raw = Base64.getDecoder().decode(fields[1])
        require(raw.size <= 4096 && Base64.getEncoder().encodeToString(raw) == fields[1])
        val comment = raw.decodeToString(throwOnInvalidSequence = true)
        require(comment.none(Char::isISOControl))
        return digest to comment
    } catch (e: SetupFailure) {
        if (e.reason == "Remote command did not complete")
            throw SetupFailure("The setup key inspection stopped. Check SSH command access before retrying.")
        throw e
    } catch (_: Exception) {
        throw SetupFailure("Could not verify the setup key entry. Check authorized_keys before retrying.")
    }
}

internal fun Host.removeSetupLine(tool: String, review: SetupKeyReview, guard: () -> Unit) {
    publishKey(tool, KeyMode.REMOVE_SETUP,
        listOf(review.keyId, review.publicData, review.setupPublicData, review.lineDigest), guard)
}
