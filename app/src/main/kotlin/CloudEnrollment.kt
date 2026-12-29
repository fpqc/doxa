package io.github.fpqc.doxa

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.cloudlibrary.UntrustedServer
import io.github.fpqc.doxa.cloudlibrary.v3.Binding
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import io.github.fpqc.doxa.cloudlibrary.v4.LinkState
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerDevice
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerInvitation
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerJoin
import java.io.Closeable
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The consent screen receives only public fields, never the one-time credential. */
internal data class EnrollmentOffer(
    val binding: Binding,
    val profileId: String,
    val rootId: String,
    val invitationId: String,
    val expiresAtMillis: Long,
    val role: String,
    val ownerProfile: Boolean,
)

/** A helper error code has different meanings when linking yourself and inviting someone else. */
internal enum class InvitationAction {
    LINK_DEVICE, INVITE_READER, REFRESH, CANCEL;

    fun feedback(reason: String): String? = when (reason) {
        "LIMIT" -> if (this == CANCEL) null else {
            val rate = if (this == LINK_DEVICE)
                " If you started 5 invitations in the last hour across your devices, wait until the oldest is an hour old." else ""
            "Check the limit of 5 active reading devices per user. An Owner can revoke an unused device.$rate " +
                "If the limit hasn’t been reached, ask the server owner to check the 64 KiB authorized_keys limit."
        }
        "BUSY" -> when (this) {
            LINK_DEVICE -> "Check for an open invitation from this device. Finish it, cancel it or wait up to 10 minutes for it to expire."
            INVITE_READER -> "Check for an open invitation for this user on another Owner device or a pending library change. Finish it before inviting again."
            else -> "The library is busy. Finish any pending change, then refresh the invitation status."
        }
        "STALE" -> "Access changed. Refresh the invitation status and check the user’s current permission before inviting again."
        "CONFLICT" -> if (this == CANCEL)
            "The device may already have joined. Refresh status and check the device list before trying to cancel again." else null
        "DENIED", "ACCESS_DENIED" ->
            "The server couldn’t confirm this invitation. Check your access and refresh status. Only forget local tracking if you have verified there is no open invitation."
        else -> null
    }
}

/** The library owns the durable grant. The dialog owns only transient QR frames and approvals. */
internal class CloudEnrollment(
    private val keys: EnrollmentKeys,
    private val parse: (ByteArray) -> OwnerJoin = { OwnerJoin.parse(it) },
    private val now: () -> Long = System::currentTimeMillis,
) : Closeable {
    constructor(context: Context) : this(AndroidEnrollmentKeys(context.applicationContext))

    private var saved by mutableStateOf<EnrollmentRecord?>(null)
    private var joining: OwnerJoin? = null
    private var closed = false
    private var unreadable = false
    val device get() = saved?.device
    val verified get() = saved?.verified == true
    val invitationId get() = saved?.invitationId
    val claimLabel get() = saved?.claimLabel
    val recoveryLabel get() = saved?.recoveryLabel
    var invitation by mutableStateOf<OwnerInvitation?>(null)
        private set
    var offer by mutableStateOf<EnrollmentOffer?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    init { reload() }

    fun reload() {
        saved = try {
            keys.read().also { unreadable = false }
        } catch (_: Exception) {
            unreadable = true
            message = "Cannot read this device’s enrollment. Check local storage before creating another key."
            null
        }
        if (saved == null) {
            invitation = null
            dismissOffer()
        }
    }

    fun owner() = keys.owner(requireNotNull(device))
    fun clearMessage() { if (!unreadable) message = null }

    private suspend fun perform(
        failure: String, action: InvitationAction? = null, work: () -> OwnerInvitation?,
    ) {
        if (busy || closed || unreadable) return
        busy = true
        message = null
        // An interrupted request must not leave a stale status on the screen.
        invitation = null
        try {
            val result = withContext(Dispatchers.IO) { work() }
            if (!closed) invitation = result
        } catch (e: CancellationException) {
            throw e
        } catch (_: UntrustedServer) {
            message = "The SSH server key changed. Ask the library owner to check the server before retrying."
        } catch (_: io.github.fpqc.doxa.cloudlibrary.v4.UserAccessChanged) {
            message = "Your permission changed. Reconnect in Reader access before linking a device."
        } catch (e: SetupFailure) {
            message = action?.feedback(e.reason) ?: when (e.reason) {
                "UNSUPPORTED_SCHEMA" -> "This helper or library uses an incompatible access model. Ask the owner to verify the installed version."
                "LIMIT" -> "Ask the Owner to check the device count and the 64 KiB limit for ~/.ssh/authorized_keys."
                "UNSAFE_PATH" -> "Check that the SSH account owns ~/.ssh (0700) and its regular authorized_keys file (0600). Use regular paths without symbolic or hard links."
                "BUSY" -> "There may be an outstanding invitation. Check or cancel it on the issuing device before trying again."
                "DENIED", "ACCESS_DENIED" -> if (invitationId != null)
                    "The server could not confirm this invitation. Check the Doxa section in ~/.ssh/authorized_keys and this device’s permissions. If no invitation exists, forget the local invitation."
                    else "Access denied. Ask the owner to check device access and issue a new invitation if needed."
                else -> if (e.reason.matches(Regex("[A-Z_]+"))) failure else e.reason
            }
        } catch (_: Exception) {
            message = failure
        } finally {
            reload()
            busy = false
        }
    }

    suspend fun prepare(binding: Binding, profileId: String, rootId: String, approved: Boolean) {
        if (!approved || device != null || offer != null) return
        perform("Could not prepare the device key. Check the library, profile and root IDs and Android Keystore.") {
            keys.create(binding, profileId, rootId, null, null)
            null
        }
    }

    /** Only an explicitly approved Owner session may call this, before any server change. */
    internal suspend fun recoveryDevice(status: io.github.fpqc.doxa.cloudlibrary.v4.OwnerStatus, label: String): OwnerDevice {
        if (busy || closed || unreadable || offer != null || joining != null || !status.gated ||
            status.revision % 2L != 0L || !validRecoveryLabel(label))
            throw SetupFailure("Check the device enrollment and finish pending changes before recovery.")
        if (saved == null) {
            perform("Could not create a replacement reading key. Check Android Keystore and reopen SSH setup.") {
                keys.createRecovery(status.binding, status.profileId, status.rootId, label)
                null
            }
        }
        val record = saved ?: throw SetupFailure(message ?: "No replacement key was saved. Reopen SSH setup.")
        val device = record.device
        if (keys.read() != record || record.verified || record.recoveryLabel != label ||
            record.invitationId != null || record.claimId != null || record.claimLabel != null ||
            device.binding != status.binding || device.profileId != status.profileId || device.rootId != status.rootId)
            throw SetupFailure("This recovery does not match the saved device. Check the server, library and original device name.")
        return device
    }

    suspend fun verify() {
        val before = saved ?: return
        perform("Could not verify this device. Check the network and retry. If access was revoked, ask for a new invitation.") {
            check(keys.read() == before)
            keys.owner(before.device).verify()
            keys.save(before, before.copy(verified = true, claimId = null, claimLabel = null, recoveryLabel = null))
            null
        }
    }

    private fun remember(record: EnrollmentRecord, reply: OwnerInvitation): OwnerInvitation {
        check(reply.invitationId == record.invitationId)
        when (reply.state) {
            LinkState.ISSUED, LinkState.PENDING -> check(keys.read() == record)
            LinkState.CONFIRMED, LinkState.CANCELLED, LinkState.EXPIRED, LinkState.DISPUTED ->
                keys.save(record, record.copy(invitationId = null))
        }
        return reply
    }

    /** Draw immediately on the IO worker. The frame is destroyed when the callback returns. */
    suspend fun issue(approved: Boolean, draw: (ByteArray) -> Unit) {
        val before = saved ?: return
        if (!approved || !before.verified || before.invitationId != null) return
        perform("Could not display an invitation. Check the connection and refresh its status before trying again.",
            InvitationAction.LINK_DEVICE) {
            val id = UUID.randomUUID().toString()
            val recorded = before.copy(invitationId = id)
            val owner = keys.owner(before.device)
            // A lost issue reply can leave a real invitation on the server.
            keys.save(before, recorded)
            remember(recorded, owner.issue(id, approved, singleScan = true, draw = draw))
        }
    }

    suspend fun refresh() {
        val before = saved ?: return
        val id = before.invitationId ?: return
        perform("Cannot check this invitation. Check the connection and refresh again.",
            InvitationAction.REFRESH) {
            remember(before, keys.owner(before.device).status(id))
        }
    }

    suspend fun cancel() {
        val before = saved ?: return
        val id = before.invitationId ?: return
        perform("Cancellation was not confirmed. Refresh to check the invitation before retrying.",
            InvitationAction.CANCEL) {
            remember(before, keys.owner(before.device).cancel(id))
        }
    }

    /** Drop only this local tracking ID. A lost reply never proves that the server cancelled the link. */
    suspend fun forgetInvitation(expectedId: String, confirmed: Boolean) {
        val before = saved ?: return
        if (!confirmed || before.invitationId != expectedId) return
        perform("Could not forget this invitation. Check local storage and reopen device linking.") {
            keys.save(before, before.copy(invitationId = null))
            null
        }
    }

    /** Synchronous, offline and single-use, including malformed or duplicate camera frames. */
    fun scan(frame: ByteArray) {
        try {
            if (closed || busy || unreadable || device != null || joining != null) return
            val ticket = parse(frame)
            joining = ticket
            if (!ticket.singleScan) {
                dismissOffer()
                message = "This code needs a second approval. Update Doxa on both devices and request a new invitation."
                return
            }
            if (ticket.expiresAtMillis <= now()) {
                dismissOffer()
                message = "This invitation appears expired. Check the device clock or request a new code."
                return
            }
            offer = EnrollmentOffer(ticket.binding, ticket.profileId, ticket.rootId,
                ticket.invitationId, ticket.expiresAtMillis, ticket.role, ticket.ownerProfile)
            message = null
        } catch (_: Exception) {
            dismissOffer()
            message = "This is not a valid Doxa invitation. Scan a fresh code from your other device."
        } finally {
            frame.fill(0)
        }
    }

    fun dismissOffer() {
        offer = null
        joining?.close()
        joining = null
    }

    suspend fun redeem(
        approved: Boolean, label: String,
        readerKey: ((OwnerJoin, String) -> OwnerDevice)? = null,
    ) {
        if (!approved) return dismissOffer()
        if (busy || closed) return
        val ticket = joining ?: return
        if (label.isBlank() || label.any(Char::isISOControl) ||
            runCatching { label.encodeToByteArray(throwOnInvalidSequence = true).size }.getOrDefault(65) > 64) {
            message = "Enter a device name of up to 64 UTF-8 bytes without control characters."
            return
        }
        joining = null
        offer = null
        ticket.use {
            perform("Couldn’t confirm enrollment. Retry with the saved device key or ask for a new invitation if no key was created.") {
                if (ticket.expiresAtMillis <= now()) throw SetupFailure("The invitation expired. Request a fresh code.")
                check(keys.read() == null)
                val submitted = ticket.redeem(approved, label) { link ->
                    check(link === ticket)
                    // Only reached after pinned authentication. Persist the new identity before submission.
                    if (ticket.ownerProfile) {
                        keys.create(link.binding, link.profileId, link.rootId, link.invitationId, label)
                    } else {
                        requireNotNull(readerKey)(link, label)
                    }
                }
                if (ticket.ownerProfile) {
                    check(keys.read() == EnrollmentRecord(submitted, claimId = ticket.invitationId, claimLabel = label))
                } else {
                    check(keys.read() == null)
                }
                null
            }
        }
        // Never trust the QR alone. Reconnect with the newly saved key before marking it verified.
        if (device != null && message == null) verify()
    }

    suspend fun forget(confirmed: Boolean) {
        val before = saved ?: return
        if (!confirmed) return
        // Explicit local deletion also works after a lost reply or when the server is offline.
        // The warning must distinguish this from cancelling an invitation or revoking a grant.
        perform("Android could not forget this device key. Check local storage and try again.") {
            keys.forget(before)
            null
        }
    }

    override fun close() {
        closed = true
        dismissOffer()
        invitation = null
    }
}
