package io.github.fpqc.doxa

import android.app.Activity
import android.content.Context
import androidx.compose.runtime.*
import io.github.fpqc.doxa.cloudlibrary.UntrustedServer
import io.github.fpqc.doxa.cloudlibrary.v3.*
import io.github.fpqc.doxa.cloudlibrary.v4.*
import kotlinx.coroutines.*

internal val ConnectionState.isOwnerFallback get() = mode == Mode.SFTP && rootId != null

internal fun ConnectionState.matchesHandoffOwner(device: OwnerDevice) =
    readerRole == null && binding == device.binding && rootId == device.rootId && profileId == device.profileId &&
        profileKey != null && (isOwnerFallback && grantId == null && grantFingerprint == null ||
        mode == Mode.RESTRICTED && grantId == device.grantId && grantFingerprint == device.fingerprint)

/** Never turn a stale grant or a different owner's connection into a personal SFTP writer. */
internal fun ConnectionState.canSwitchOwnerTransport(next: ConnectionState, review: HandoffReview?): Boolean {
    if (readerRole != null || next.readerRole != null || binding != next.binding ||
        profileId == null || profileId != next.profileId) return false
    if (review == null) return mode == Mode.SFTP && next.mode == Mode.RESTRICTED &&
        (!isOwnerFallback || rootId == next.rootId)
    return mode == Mode.RESTRICTED && matchesHandoffOwner(review.device) && next.isOwnerFallback &&
        next.matchesHandoffOwner(review.device) && next.profileKey == review.profileKey
}

internal enum class WriterStep(val action: HandoffAction? = null) {
    REVIEW, WITHDRAW(HandoffAction.WITHDRAW), UNINSTALL(HandoffAction.UNINSTALL), OPEN,
    REINSTALL(HandoffAction.REINSTALL), REACTIVATE(HandoffAction.REACTIVATE)
}

internal class OwnerHandoff(private val sftp: LibrarySftp, private val scope: CoroutineScope) {
    private val prefs by lazy { sftp.client.context.getSharedPreferences("cloud_owner_v4", Context.MODE_PRIVATE) }
    private val device get() = sftp.enrollment.device?.takeIf {
        sftp.remote.state?.matchesHandoffOwner(it) == true && sftp.enrollment.verified &&
            sftp.vault.pairedWith(it) && sftp.vault.pairVerified && sftp.vault.pendingAdministrator == null &&
            !sftp.vault.forgettingOwner && sftp.remote.restoreError == null
    }
    val available get() = device != null
    val personal get() = sftp.remote.state?.isOwnerFallback == true
    var showing by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var review by mutableStateOf<HandoffReview?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    fun authenticationError(reason: String) { message = reason }

    fun open() {
        if (!available || !sftp.accessPanel || sftp.busy || sftp.connected || sftp.client.working) return
        message = null
        review = null
        showing = true
    }

    fun close() {
        if (busy) return
        review = null
        showing = false
        sftp.authorization.lock()
    }

    fun reconnect() {
        if (busy || review?.phase != HandoffPhase.SHARING) return
        close()
        sftp.useOwner()
    }

    fun perform(activity: Activity, step: WriterStep, exclusive: Boolean) {
        val owner = device ?: return authenticationError("Reconnect the paired Owner key before switching writers.")
        if (!showing || busy || sftp.connected || sftp.client.working || sftp.busy) return
        val before = review
        if (step != WriterStep.REVIEW && (before == null || !exclusive)) return
        val target = owner.binding.destination()
        sftp.authenticate(activity, target, forHandoff = true) {
            if (!showing || busy || device != owner || review !== before || sftp.connected) return@authenticate
            val guard = sftp.authorization.guard(target)
            busy = true
            review = null
            message = null
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                var complete = false
                try {
                    val client = sftp.client
                    val remote = sftp.remote
                    val slot = "withdraw/" + owner.grantId
                    client.switchOwnerWriter {
                        check(device == owner && showing && remote.provider == null)
                        guard()
                        val login = sftp.vault.fullLogin(target.adminBinding(), guard)
                        remote.handoffSession(login, owner).use { session ->
                            guard()
                            when (step) {
                                WriterStep.REVIEW -> {
                                    val saved = prefs.getString(slot, null)
                                    val result = session.reviewHandoff(owner, saved, fullAccessApproved = true)
                                    guard()
                                    if (result.phase != HandoffPhase.SHARING && saved != null)
                                        check(prefs.edit().remove(slot).commit())
                                    review = result
                                }
                                WriterStep.OPEN -> {
                                    val expected = requireNotNull(before)
                                    val previous = requireNotNull(remote.state)
                                    if (!previous.isOwnerFallback) client.requireWriterIdle()
                                    val work = if (previous.isOwnerFallback) client.uploadCheckpoints() else emptyMap()
                                    remote.attachHandoff(session, expected, work, client::rebindPersonal)
                                    if (remote.state != previous) client.clearProjection()
                                }
                                else -> {
                                    val expected = requireNotNull(before)
                                    client.requireWriterIdle()
                                    if (step == WriterStep.WITHDRAW)
                                        check(prefs.edit().putString(slot, expected.ticket).commit())
                                    session.changeHandoff(expected, requireNotNull(step.action), fullAccessApproved = true,
                                        exclusive = exclusive, recheck = guard)
                                    check(prefs.edit().remove(slot).commit())
                                }
                            }
                        }
                    }
                    complete = true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: UntrustedServer) {
                    message = "The SSH host key changed. Verify the server fingerprint before trying again."
                } catch (e: Exception) {
                    val reason = (e as? SetupFailure)?.reason
                    message = when (reason) {
                        "BUSY", "STALE", "CONFLICT" -> "The library is busy or changed. Close other writers, finish outstanding work and review again."
                        else -> reason?.takeUnless { it.matches(Regex("[A-Z_]+")) }
                            ?: "Couldn’t confirm this handoff. Check the SSH connection, owner identity and unfinished transfers, then review again."
                    }
                } finally {
                    busy = false
                    sftp.authorization.lock()
                }
                if (complete) when (step) {
                    WriterStep.REVIEW -> Unit
                    WriterStep.OPEN -> { close(); sftp.handoffConnected() }
                    WriterStep.REACTIVATE -> { close(); sftp.useOwner() }
                    WriterStep.WITHDRAW -> message = "Sharing is paused. Review again to remove Cloud Librarian or resume sharing."
                    WriterStep.UNINSTALL -> message = "Cloud Librarian removed. Review again to start a personal SFTP session."
                    WriterStep.REINSTALL -> message = "Cloud Librarian installed. Review users and devices before resuming sharing."
                }
            }
        }
    }
}
