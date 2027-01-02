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
            if (this == LINK_DEVICE) cloudText(R.string.cl_enroll_device_limit)
            else cloudText(R.string.cl_enroll_people_limit)
        }
        "BUSY" -> when (this) {
            LINK_DEVICE -> cloudText(R.string.cl_enroll_open_invite)
            INVITE_READER -> cloudText(R.string.cl_enroll_open_person)
            else -> cloudText(R.string.cl_enroll_busy)
        }
        "STALE" -> cloudText(R.string.cl_enroll_stale)
        "CONFLICT" -> if (this == CANCEL)
            cloudText(R.string.cl_enroll_cancel_conflict) else null
        "DENIED", "ACCESS_DENIED" ->
            cloudText(R.string.cl_enroll_denied_check)
        else -> null
    }
}

/** The library owns the durable grant. The dialog owns only transient QR frames and approvals. */
internal class CloudEnrollment(
    private val keys: EnrollmentKeys,
    private val parse: (ByteArray) -> OwnerJoin = { OwnerJoin.parse(it) },
    private val now: () -> Long = System::currentTimeMillis,
) : Closeable {
    constructor(context: Context) : this(AndroidEnrollmentKeys(if (context is CloudServerContext) context else context.applicationContext))

    private var saved by mutableStateOf<EnrollmentRecord?>(null)
    private var joining: OwnerJoin? = null
    private var closed = false
    private var unreadable = false
    val device get() = saved?.device
    val verified get() = saved?.verified == true
    var reviewSaved = false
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
            message = cloudText(R.string.cl_enroll_cannot_read)
            null
        }
        if (saved == null) {
            invitation = null
            dismissOffer()
        }
    }

    fun reconcileHistory(grantId: String, rows: List<io.github.fpqc.doxa.cloudlibrary.v4.InvitationSummary>) {
        val before = saved ?: return
        if (busy || before.device.grantId != grantId || before.invitationId == null) return
        if (rows.none { it.invitationId == before.invitationId && !it.open }) return
        keys.save(before, before.copy(invitationId = null))
        invitation = null
        reload()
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
            message = cloudText(R.string.cl_enroll_fingerprint_changed)
        } catch (_: io.github.fpqc.doxa.cloudlibrary.v4.UserAccessChanged) {
            message = cloudText(R.string.cl_enroll_new_permission)
        } catch (e: SetupFailure) {
            message = action?.feedback(e.reason) ?: when (e.reason) {
                "UNSUPPORTED_SCHEMA" -> cloudText(R.string.cl_enroll_incompatible)
                "LIMIT" -> cloudText(R.string.cl_enroll_count_limit)
                "UNSAFE_PATH" -> cloudText(R.string.cl_enroll_unsafe_path)
                "BUSY" -> cloudText(R.string.cl_enroll_busy_check)
                "DENIED", "ACCESS_DENIED" -> if (invitationId != null)
                    cloudText(R.string.cl_enroll_unconfirmed_invite)
                    else cloudText(R.string.cl_enroll_denied)
                else -> if (e.reason.matches(Regex("[A-Z_]+"))) failure else cloudDiagnostic(e.reason)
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
        perform(cloudText(R.string.cl_enroll_prepare_failed)) {
            keys.create(binding, profileId, rootId, null, null)
            null
        }
    }

    /** Only an explicitly approved Owner session may call this, before any server change. */
    internal suspend fun recoveryDevice(status: io.github.fpqc.doxa.cloudlibrary.v4.OwnerStatus, label: String): OwnerDevice {
        if (busy || closed || unreadable || offer != null || joining != null || !status.gated ||
            status.revision % 2L != 0L || !validRecoveryLabel(label))
            throw SetupFailure(cloudText(R.string.cl_enroll_recovery_blocked))
        if (saved == null) {
            perform(cloudText(R.string.cl_enroll_recovery_failed)) {
                keys.createRecovery(status.binding, status.profileId, status.rootId, label)
                null
            }
        }
        val record = saved ?: throw SetupFailure(message ?: cloudText(R.string.cl_enroll_no_replacement))
        val device = record.device
        if (keys.read() != record || record.verified || record.recoveryLabel != label ||
            record.invitationId != null || record.claimId != null || record.claimLabel != null ||
            device.binding != status.binding || device.profileId != status.profileId || device.rootId != status.rootId)
            throw SetupFailure(cloudText(R.string.cl_enroll_wrong_recovery))
        return device
    }

    suspend fun verify() {
        val before = saved ?: return
        perform(cloudText(R.string.cl_enroll_verify_failed)) {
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
        if (!approved || !before.verified) return
        perform(cloudText(R.string.cl_enroll_issue_failed),
            InvitationAction.LINK_DEVICE) {
            val id = UUID.randomUUID().toString()
            val recorded = before.copy(invitationId = id)
            val owner = keys.owner(before.device)
            // A lost issue reply can leave a real invitation on the server.
            val prior = before.invitationId
            if (prior != null) {
                val result = owner.status(prior)
                if (result.state == LinkState.ISSUED || result.state == LinkState.PENDING)
                    throw SetupFailure("BUSY")
            }
            keys.save(before, recorded)
            remember(recorded, owner.issue(id, approved, singleScan = true, draw = draw))
        }
    }

    suspend fun refresh() {
        val before = saved ?: return
        val id = before.invitationId ?: return
        perform(cloudText(R.string.cl_enroll_check_failed),
            InvitationAction.REFRESH) {
            remember(before, keys.owner(before.device).status(id))
        }
    }

    suspend fun cancel() {
        val before = saved ?: return
        val id = before.invitationId ?: return
        perform(cloudText(R.string.cl_enroll_cancel_failed),
            InvitationAction.CANCEL) {
            remember(before, keys.owner(before.device).cancel(id))
        }
    }

    /** Drop only this local tracking ID. A lost reply never proves that the server cancelled the link. */
    suspend fun forgetInvitation(expectedId: String, confirmed: Boolean) {
        val before = saved ?: return
        if (!confirmed || before.invitationId != expectedId) return
        perform(cloudText(R.string.cl_enroll_remove_invite_failed)) {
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
                message = cloudText(R.string.cl_enroll_second_approval)
                return
            }
            if (ticket.expiresAtMillis <= now()) {
                dismissOffer()
                message = cloudText(R.string.cl_enroll_clock)
                return
            }
            offer = EnrollmentOffer(ticket.binding, ticket.profileId, ticket.rootId,
                ticket.invitationId, ticket.expiresAtMillis, ticket.role, ticket.ownerProfile)
            message = null
        } catch (_: Exception) {
            dismissOffer()
            message = cloudText(R.string.cl_enroll_scan_failed)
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
            message = cloudText(R.string.cl_enroll_name_limit)
            return
        }
        joining = null
        offer = null
        ticket.use {
            perform(cloudText(R.string.cl_enroll_unknown_claim)) {
                if (ticket.expiresAtMillis <= now()) throw SetupFailure(cloudText(R.string.cl_enroll_expired))
                check(keys.read() == null)
                var keyPrepared = false
                val submitted = try {
                    ticket.redeem(approved, label) { link ->
                        check(link === ticket)
                        // Only reached after pinned authentication. Persist the new identity before submission.
                        val device = if (ticket.ownerProfile) {
                            keys.create(link.binding, link.profileId, link.rootId, link.invitationId, label)
                        } else {
                            requireNotNull(readerKey)(link, label)
                        }
                        keyPrepared = true
                        device
                    }
                } catch (failure: SetupFailure) {
                    if (!keyPrepared) throw failure
                    // Only an explicit rejection consumes the invitation for certain.
                    val hint = if (failure.reason.matches(Regex("[A-Z_]+"))) R.string.cl_enroll_rejected
                        else R.string.cl_enroll_unknown_claim
                    throw SetupFailure(cloudText(hint))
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
        perform(cloudText(R.string.cl_enroll_remove_failed)) {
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
