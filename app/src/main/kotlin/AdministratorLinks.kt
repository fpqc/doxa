package io.github.fpqc.doxa

import android.app.Activity
import android.content.Context
import androidx.compose.runtime.*
import io.github.fpqc.doxa.cloudlibrary.UntrustedServer
import io.github.fpqc.doxa.cloudlibrary.v3.*
import io.github.fpqc.doxa.cloudlibrary.v4.*
import kotlinx.coroutines.*

/** Never convert the everyday owner credential into a shell key. */
internal fun OwnerDevice.matchesOwner(state: ConnectionState?) =
    state?.mode == Mode.RESTRICTED && state.readerRole == null &&
        binding == state.binding && profileId == state.profileId && rootId == state.rootId &&
        grantId == state.grantId && fingerprint == state.grantFingerprint

internal fun OwnerDevice.requireLiveAdministrator(status: OwnerStatus, roster: List<OwnerGrant>) {
    val row = roster.singleOrNull { it.grantId == grantId || it.fingerprint == fingerprint }
    if (!status.gated || status.revision % 2L != 0L || status.binding != binding ||
        status.rootId != rootId || status.profileId != profileId ||
        row == null || !row.isOwner || row.role != "manager" || row.revoked || row.profileId != profileId ||
        row.grantId != grantId || row.fingerprint != fingerprint)
        throw SetupFailure("This phone no longer matches the active owner list. Check the library and link the owner device again.")
}

internal class AdministratorLinks(
    context: Context, private val sftp: LibrarySftp, private val scope: CoroutineScope,
) {
    private val keys = AndroidEnrollmentKeys(context.applicationContext)
    private val keyguard by lazy { context.getSystemService(android.app.KeyguardManager::class.java) }
    private val vault get() = sftp.vault
    var showing by mutableStateOf(false)
        private set
    var approving by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var invitation by mutableStateOf<OwnerKeyInvitation?>(null)
        private set
    val pending get() = !approving && vault.pendingAdministrator != null
    var request by mutableStateOf<AdministratorRequest?>(null)
        private set
    var submitted by mutableStateOf(false)
        private set
    var verified by mutableStateOf(false)
        private set
    private var working by mutableStateOf(false)
    val busy get() = working || sftp.busy || sftp.enrollment.busy || sftp.client.working
    val available get() = sftp.enrollment.verified && !sftp.readers.saved &&
        sftp.enrollment.device?.matchesOwner(sftp.remote.state) == true

    private fun active(): OwnerDevice {
        val owner = sftp.enrollment.device
        if (!available || owner == null || sftp.enrollment.invitationId != null)
            throw SetupFailure("Finish linking the owner devices before adding an Owner key.")
        if (!sftp.connected) throw SetupFailure("Reconnect to this Cloud Library before adding an Owner key.")
        if (vault.hasAdmin && vault.admin?.binding != owner.destination().adminBinding())
            throw SetupFailure("The saved Owner key doesn’t match this account and folder. Check the SSH connection in Manage access.")
        if (vault.pendingAdministrator?.requestedBy?.let { it != owner.grantId } == true)
            throw SetupFailure("This request belongs to a different owner link. Verify the original link or forget the pending Owner key.")
        return owner
    }

    private fun OwnerDevice.destination() = with(binding) { SftpDestination(host, port, account, root, fingerprint) }

    fun open() {
        if (busy || showing || !sftp.accessPanel) return
        if (!keyguard.isDeviceSecure) {
            sftp.message = if (vault.hasAdmin)
                "Removing the screen lock invalidates the Owner key. Keep another working login. Forgetting an Owner key also removes its paired reading key."
            else "Set a PIN, pattern or password in Android Settings before requesting an Owner key. Everyday reading needs no screen lock."
            return
        }
        val owner = try { active() } catch (e: SetupFailure) { sftp.message = e.reason; return }
        sftp.authorization.lock()
        showing = true
        approving = vault.hasAdmin && vault.pendingAdministrator == null
        verified = false
        submitted = false
        message = null
        request = null
        invitation = if (approving) OwnerKeyInvitation.create(owner, linkedUpgrade = true) else null
    }

    fun dismiss() {
        if (working) return
        sftp.authorization.lock()
        request = null
        invitation = null
        showing = false
    }

    fun resetScan() {
        if (busy || submitted) return
        sftp.authorization.lock()
        request = null
        message = null
        verified = false
    }

    fun scan(frame: ByteArray) {
        try {
            if (!showing || busy || submitted || request != null) return
            verified = false
            val owner = active()
            if (!approving) {
                val challenge = OwnerKeyInvitation.parse(frame)
                challenge.checkLinkedRecipient(owner)
                invitation = challenge
                message = null
                return
            }
            val candidate = AdministratorRequest.parse(frame)
            val challenge = requireNotNull(invitation)
            candidate.checkInvitation(challenge)
            check(challenge.issuer == owner)
            request = candidate
            message = null
        } catch (e: Exception) {
            message = (e as? SetupFailure)?.reason ?: "Scan a fresh Owner key request from another linked owner phone."
        } finally { frame.fill(0) }
    }

    fun authenticationError(reason: String) { message = reason }

    private fun perform(failure: String, action: suspend () -> Unit) {
        if (busy || !showing) return
        working = true
        message = null
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: UntrustedServer) {
                message = "The SSH server key changed. Confirm the saved server with its administrator before retrying."
            } catch (e: SetupFailure) {
                message = if (e.reason.matches(Regex("[A-Z_]+"))) "$failure (${e.reason})" else e.reason
            } catch (_: Exception) {
                message = failure
            } finally {
                sftp.authorization.lock()
                working = false
            }
        }
    }

    private fun authenticate(activity: Activity, failure: String,
                             action: suspend (OwnerDevice, SftpDestination, () -> Unit) -> Unit) {
        if (busy || !showing || submitted) return
        val owner = try { active() } catch (e: SetupFailure) { message = e.reason; return }
        val target = owner.destination()
        val challenge = invitation
        val scanned = request
        verified = false
        message = null
        sftp.authenticate(activity, target, forAdministrator = true) {
            if (showing && challenge === invitation && scanned === request && !submitted) perform(failure) {
                check(active() == owner)
                val guard = sftp.authorization.guard(target)
                guard()
                action(owner, target, guard)
            }
        }
    }

    private suspend fun sign(owner: OwnerDevice, key: CloudKey, challenge: OwnerKeyInvitation) = withContext(Dispatchers.IO) {
        check(key.requestedBy == owner.grantId && key.binding == owner.destination().adminBinding())
        vault.checkOwnerHardware(key)
        keys.owner(owner).requestAdministrator(key.publicData, challenge)
    }

    fun create(activity: Activity) {
        if (approving || request != null) return
        val challenge = invitation ?: return
        authenticate(activity, "Check the secure screen lock and reopen Add an Owner key to resume.") { owner, target, guard ->
            challenge.checkLinkedRecipient(owner)
            val key = vault.pendingAdministrator ?: vault.generate(target.adminBinding(), Mode.SHELL, requestedBy = owner.grantId)
            guard()
            request = sign(owner, key, challenge)
        }
    }

    private suspend fun session(
        owner: OwnerDevice, key: CloudKey, guard: () -> Unit,
        installApproved: Boolean = false,
        action: (OwnerBootstrap, OwnerStatus) -> Unit,
    ) = withContext(Dispatchers.IO) {
        check(keys.read()?.let { it.verified && it.device == owner && it.invitationId == null } == true)
        check(key == vault.admin && key.binding == owner.destination().adminBinding())
        val login = if (key == vault.pendingAdministrator) vault.verificationLogin(key, guard)
                    else vault.fullLogin(key.binding, guard)
        guard()
        login.prepareRemote(sftp.remote.bundle,
            TransferQueue(), libraryId = owner.binding.libraryId, requireCredential = true).use { setup ->
            setup.ownerAdmin(owner.binding, fullAccessApproved = true, installApproved = installApproved).use { admin ->
                val status = admin.inspect()
                owner.requireLiveAdministrator(status, admin.roster(status))
                guard()
                action(admin, status)
            }
        }
    }

    /** A new phone has no reading identity yet. Its own Owner login will create one. */
    suspend fun installInvitedKey(owner: OwnerDevice, reply: OwnerKeyReply, guard: () -> Unit) {
        check(active() == owner && sftp.users.canManage && reply.invitation.issuer == owner)
        session(owner, requireNotNull(vault.admin), guard, installApproved = true) { admin, status ->
            admin.enrollOwnerKey(status, reply, owner, reply.fingerprint, true, true, guard)
        }
    }

    fun approve(activity: Activity, approvedFingerprint: String) {
        val candidate = request ?: return
        val challenge = invitation ?: return
        if (!approving || approvedFingerprint != candidate.fingerprint) return
        authenticate(activity, "Couldn’t confirm the key update. Verify on the new phone first. If sign-in fails, retry this same request.") { owner, _, guard ->
            check(vault.pendingAdministrator == null && request === candidate)
            candidate.checkInvitation(challenge)
            check(challenge.issuer == owner)
            session(owner, requireNotNull(vault.admin), guard, installApproved = true) { admin, status ->
                admin.addAdministrator(status, candidate, owner, approvedFingerprint, true, true, challenge, guard)
            }
            submitted = true
        }
    }

    fun verify(activity: Activity) {
        if (verified || (approving && request != null)) return
        authenticate(activity, "This Owner key couldn’t sign in. Check the connection and confirm approval on the other phone, then retry.") { owner, _, guard ->
            val key = requireNotNull(vault.admin)
            if (!approving) check(key == vault.pendingAdministrator && (request == null || request?.publicData == key.publicData))
            vault.checkOwnerHardware(key)
            session(owner, key, guard) { _, _ -> }
            guard()
            check(active() == owner)
            withContext(Dispatchers.IO) {
                keys.owner(owner).verify()
                guard()
                vault.bindCompanion(key, owner, verified = true)
            }
            verified = true
        }
    }
}
