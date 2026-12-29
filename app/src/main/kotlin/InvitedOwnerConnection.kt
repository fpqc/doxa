package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v3.*
import io.github.fpqc.doxa.cloudlibrary.v4.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A new Full access phone already controls the account. This step only adds its own reading key. */
internal suspend fun LibrarySftp.completeInvitedOwner(
    issuer: OwnerDevice, key: CloudKey, label: String, guard: () -> Unit,
) {
    guard()
    val target = issuer.binding
    val endpoint = with(target) { SftpDestination(host, port, account, root, fingerprint) }
    if (!key.full || !key.generatedHere || key.binding != endpoint.adminBinding() || vault.admin != key ||
        vault.forgettingOwner || readers.saved || remote.restoreError != null || remote.proposal != null ||
        remote.state != null || remote.provider != null || remote.queue.snapshot().isNotEmpty() || client.working)
        throw SetupFailure("Check the saved Owner key and finish any previous connection before joining this library.")
    vault.checkOwnerHardware(key)
    var authenticated = false
    try {
        val login = vault.fullLogin(key.binding, guard)
        withContext(Dispatchers.IO) {
            login.prepareRemote(HelperBundle { error("Invitation cannot install a helper") },
                TransferQueue(), libraryId = target.libraryId, requireCredential = true).use { setup ->
                setup.ownerAdmin(target, fullAccessApproved = true).use { admin ->
                    val status = admin.inspect()
                    guard()
                    authenticated = true
                    if (!status.gated || status.revision % 2L != 0L || status.binding != target ||
                        status.profileId != issuer.profileId || status.rootId != issuer.rootId)
                        throw SetupFailure("Review the server, library and owner profile with the inviting phone.")
                    if (enrollment.verified) {
                        val here = requireNotNull(enrollment.device)
                        require(vault.pairedWith(here) && here.binding == target && here.profileId == status.profileId &&
                            here.rootId == status.rootId)
                        here.requireLiveAdministrator(status, admin.roster(status))
                    } else {
                        admin.recoverPhone(status, enrollment, label, confirmed = true, enableLinks = false,
                            authorize = guard) { vault.bindCompanion(key, it, verified = false) }
                    }
                }
            }
        }
        // The privileged session is closed. Never open a reading provider with this key.
        enrollment.verify()
        if (!enrollment.verified || enrollment.message != null)
            throw SetupFailure("Check the reading key and retry Verify access and connect.")
        vault.bindCompanion(key, requireNotNull(enrollment.device), verified = true)
        connectOwner()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val hint = (e as? SetupFailure)?.reason?.takeUnless { it.matches(Regex("[A-Z_]+")) }
        if (authenticated) throw SetupFailure("Owner access granted. Reading setup incomplete. " +
            (hint ?: "Check the connection and retry Verify access and connect on this phone."))
        throw SetupFailure(hint ?: "Couldn’t verify the new Owner key. Confirm approval on the other phone, then try again.")
    }
}
