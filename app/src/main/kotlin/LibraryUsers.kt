package io.github.fpqc.doxa

import android.app.Activity
import android.content.Context
import androidx.compose.runtime.*
import io.github.fpqc.doxa.cloudlibrary.UntrustedServer
import io.github.fpqc.doxa.cloudlibrary.v3.*
import io.github.fpqc.doxa.cloudlibrary.v4.*
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal fun Binding.destination() = SftpDestination(host, port, account, root, fingerprint)

/** Store only the confirmed public intent. Retrying after a lost reply must use the original IDs. */
@Serializable
internal data class UserChange(
    val expected: OwnerStatus, val user: LibraryUser, val role: String?,
    val operationId: String = UUID.randomUUID().toString(),
) {
    init {
        require(expected.gated && user.profileId != expected.profileId && !user.isOwner && user.status == "active")
        require(role == null || role != user.role && ReaderRole.entries.any { it.wire == role })
        val id = UUID.fromString(operationId)
        require(id.version() == 4 && id.variant() == 2 && id.toString() == operationId)
    }

    fun sameLibrary(status: OwnerStatus) = expected.copy(revision = status.revision) == status
}

internal data class UserRoster(
    val status: OwnerStatus?, val people: List<LibraryUser>, val devices: List<OwnerGrant>,
    val here: String, val pending: UserChange? = null,
    val invitations: List<InvitationSummary>? = null,
) {
    init {
        require(devices.single { it.grantId == here }.revoked.not())
        if (status == null) {
            require(people.isEmpty() && pending == null)
            require(devices.map { it.profileId }.distinct().size == 1)
        } else {
            val rows = people.associateBy { it.profileId }
            require(rows.size == people.size && people.single { it.isOwner }.profileId == status.profileId)
            require(pending == null || pending.sameLibrary(status))
            // Separate paged reads must agree before displaying confirmation counts.
            val grouped = devices.groupBy { it.profileId }
            require(rows.keys.containsAll(grouped.keys))
            for (user in people) {
                val grants = grouped[user.profileId].orEmpty()
                require(grants.all { it.accessRevision == user.accessRevision && it.isOwner == user.isOwner && it.role == user.role })
                if (user.status == "active") require(grants.count { !it.revoked } == user.deviceCount)
            }
        }
    }
}

internal class LibraryUsers(private val sftp: LibrarySftp, private val scope: CoroutineScope) {
    private val prefs by lazy { sftp.client.context.getSharedPreferences("cloud_owner_v4", Context.MODE_PRIVATE) }
    private val owner get() = sftp.enrollment.device?.takeIf { device ->
        val state = sftp.remote.state
        state?.mode == Mode.RESTRICTED && state.readerRole == null && sftp.enrollment.verified &&
            device.binding == state.binding && device.profileId == state.profileId && device.rootId == state.rootId &&
            state.grantId == device.grantId && state.grantFingerprint == device.fingerprint
    }
    private val local get() = if (sftp.readers.canLink) sftp.readers.issuer else sftp.enrollment
    val canListOwn get() = owner != null || sftp.readers.canLink
    val standaloneDevice: OwnerDevice? get() {
        val state = sftp.remote.state ?: return null
        return if (state.readerRole != null) sftp.readers.device?.takeIf { it.matches(state) }?.linkIdentity()
            else owner?.takeUnless { sftp.vault.pairedWith(it) }
    }
    fun localDevice(row: OwnerGrant) = local.device?.takeIf { row.grantId == roster?.here && row.matchesDeviceKey(it) }
    val canManage get() = owner?.let {
        sftp.vault.pairedWith(it) && sftp.vault.pairVerified && sftp.vault.pendingAdministrator == null && !sftp.vault.forgettingOwner
    } == true
    var showing by mutableStateOf(false)
        private set
    var admin by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var roster by mutableStateOf<UserRoster?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    var page by mutableStateOf<CloudPeoplePage>(CloudPeoplePage.List)
        private set
    val pageKey get() = page
    val pageTitle get() = page.title(admin)

    fun show(next: CloudPeoplePage) {
        if (!showing || busy || roster == null) return
        if (next is CloudPeoplePage.Device) deviceFromHistory = page == CloudPeoplePage.Invitations
        page = next
    }

    private var directHistory = false
    private var deviceFromHistory = false

    fun back() {
        if (busy) return
        if (page is CloudPeoplePage.Device && deviceFromHistory && roster?.invitations != null) {
            page = CloudPeoplePage.Invitations
            return
        }
        if (page == CloudPeoplePage.Invitations && directHistory) return close()
        val parent = page.parent()
        if (parent == null) close() else page = parent
    }

    fun open(activity: Activity, users: Boolean, history: Boolean = false) {
        if (showing || sftp.busy || !sftp.accessPanel || !canListOwn || users && !canManage) return
        directHistory = history
        admin = users
        page = if (history) CloudPeoplePage.Invitations else CloudPeoplePage.List
        showing = true
        refresh(activity)
    }

    fun invitations(activity: Activity) {
        if (!showing || busy || roster == null) return
        page = CloudPeoplePage.Invitations
        refresh(activity)
    }

    fun reviewInvitation(activity: Activity, row: InvitationSummary, cancel: Boolean) {
        if (busy || page != CloudPeoplePage.Invitations || roster?.invitations?.contains(row) != true || !row.open) return
        if (admin) administer(activity, ticket = row, cancel = cancel) else myDevices(ticket = row, cancel = cancel)
    }

    fun tracks(id: String) = if (admin) sftp.readers.tracks(id) else local.invitationId == id
    val tracked get() = if (admin) sftp.readers.hasSavedInvitation else local.invitationId != null

    fun reviewSaved() {
        if (!showing || busy || !tracked) return
        close()
        if (admin) {
            sftp.readers.openOwner(resume = true)
            if (sftp.readers.showing) sftp.linking = true
        } else {
            local.reviewSaved = true
            if (sftp.remote.readerRole != null) sftp.readers.openLinks() else sftp.linking = true
        }
    }

    fun close() {
        if (busy) return
        roster = null
        message = null
        page = CloudPeoplePage.List
        showing = false
        sftp.authorization.lock()
    }

    fun addMyDevice() {
        if (!showing || busy || !canListOwn) return
        close()
        if (sftp.remote.readerRole != null) sftp.readers.openLinks() else sftp.linking = true
    }

    fun addReader(recover: LibraryUser? = null) {
        if (!showing || !admin || !canManage || busy) return
        if (recover != null && (recover.isOwner || recover.status != "active" || roster?.people?.contains(recover) != true)) return
        close()
        sftp.readers.openOwner(recover)
        if (sftp.readers.showing) sftp.linking = true
    }

    fun authenticationError(reason: String) { message = reason }

    private fun run(returnTo: String? = null, action: suspend () -> UserRoster) {
        if (busy || !showing) return
        busy = true
        message = null
        val screen = page
        roster = null
        if (screen !is CloudPeoplePage.Profile && screen !is CloudPeoplePage.Device &&
            screen != CloudPeoplePage.Invitations) page = CloudPeoplePage.List
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val updated = withContext(Dispatchers.IO) { action() }
                if (screen == CloudPeoplePage.Invitations && !admin) {
                    local.reconcileHistory(updated.here, updated.invitations.orEmpty())
                }
                roster = updated
                page = when {
                    screen == CloudPeoplePage.Invitations -> screen
                    screen is CloudPeoplePage.Profile -> updated.afterChange(screen.user.profileId)
                    screen is CloudPeoplePage.Device -> updated.refreshedDevice(screen)
                    else -> updated.afterChange(returnTo)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: UntrustedServer) {
                message = cloudText(R.string.cl_enroll_host_changed)
            } catch (_: UserAccessChanged) {
                message = cloudText(R.string.cl_enroll_permission_changed)
            } catch (e: Exception) {
                val reason = (e as? SetupFailure)?.reason
                message = when (reason) {
                    "BUSY" -> cloudText(R.string.cl_enroll_change_busy)
                    "DENIED", "ACCESS_DENIED" -> cloudText(R.string.cl_enroll_management_denied)
                    "STALE", "CONFLICT" -> cloudText(R.string.cl_enroll_change_stale)
                    else -> reason?.takeUnless { it.matches(Regex("[A-Z_]+")) }?.let(::cloudDiagnostic)
                        ?: cloudText(if (screen == CloudPeoplePage.Invitations) R.string.cl_history_failed else R.string.cl_enroll_unknown_change)
                }
            } finally {
                busy = false
            }
        }
    }

    private fun slot(device: OwnerDevice) = "user.change/" + device.grantId

    private fun administer(activity: Activity, change: UserChange? = null, remove: OwnerGrant? = null,
                           discard: UserChange? = null, ticket: InvitationSummary? = null, cancel: Boolean = false) {
        val device = owner ?: return authenticationError(cloudText(R.string.cl_enroll_reconnect_owner))
        if (!showing || !admin || busy || !canManage) return
        val target = device.binding.destination()
        val before = roster
        val review = page
        sftp.authenticate(activity, target, forUsers = true) {
            if (!showing || !admin || roster !== before || page !== review || owner != device || !canManage) return@authenticate
            val guard = sftp.authorization.guard(target)
            run(returnTo = change?.user?.profileId ?: remove?.profileId) {
                val login = sftp.vault.fullLogin(target.adminBinding(), guard)
                guard()
                login.prepareRemote(HelperBundle { error("No installation during user management") },
                    TransferQueue(), libraryId = device.binding.libraryId, requireCredential = true).use { setup ->
                    setup.ownerAdmin(device.binding, fullAccessApproved = true).use { api ->
                        val status = api.inspect()
                        val grants = api.roster(status)
                        device.requireLiveAdministrator(status, grants)
                        val key = slot(device)
                        fun pending() = prefs.getString(key, null)?.let { Json.decodeFromString<UserChange>(it) }
                        fun clear() { check(prefs.edit().remove(key).commit()) }
                        guard()
                        if (discard != null) {
                            check(discard == pending() && discard.sameLibrary(status))
                            clear()
                        } else if (change != null) {
                            require(change.sameLibrary(status))
                            val saved = pending()
                            if (saved == null) {
                                check(change.user in api.users(status))
                                check(prefs.edit().putString(key, Json.encodeToString(change)).commit())
                            } else check(saved == change)
                            guard()
                            api.changeUser(change.expected, change.user, change.role, change.operationId, confirmed = true)
                            clear()
                        } else if (remove != null) {
                            check(remove.grantId != device.grantId)
                            if (remove.profileId == device.profileId) {
                                // Even on the privileged screen, unlink our other phones using the scoped grant.
                                sftp.enrollment.owner().revoke(remove, confirmed = true)
                            } else api.revoke(status, remove, confirmed = true)
                        }
                        guard()
                        val history = if (review == CloudPeoplePage.Invitations) {
                            guard()
                            if (ticket != null) {
                                if (cancel) api.cancelReaderInvitation(status, ticket.invitationId)
                                else api.readerInvitation(status, ticket.invitationId)
                                guard()
                            }
                            api.readerInvitations(status)
                        } else null
                        val current = if (remove == null && change == null && history == null) grants else api.roster(status)
                        val people = api.users(status)
                        guard()
                        UserRoster(status, people, current, device.grantId, pending(), history)
                    }
                }
            }
        }
    }

    private fun myDevices(remove: OwnerGrant? = null, ticket: InvitationSummary? = null, cancel: Boolean = false) {
        if (!showing || admin || !canListOwn) return
        val link = local
        link.reload()
        val device = link.device ?: return authenticationError(cloudText(R.string.cl_enroll_reconnect_reading))
        val history = page == CloudPeoplePage.Invitations
        run {
            val api = link.owner()
            if (remove != null) {
                require(remove.profileId == device.profileId && remove.grantId != device.grantId)
                api.revoke(remove, confirmed = true)
            }
            if (history && ticket != null) {
                if (cancel) api.cancel(ticket.invitationId) else api.status(ticket.invitationId)
            }
            val entries = if (history) api.invitations() else null
            UserRoster(null, emptyList(), api.devices(), device.grantId, invitations = entries)
        }
    }

    fun refresh(activity: Activity) = if (admin) administer(activity) else myDevices()

    fun revoke(activity: Activity, device: OwnerGrant) {
        val before = roster ?: return
        if (device !in before.devices || device.grantId == before.here || device.revoked) return
        if (admin) administer(activity, remove = device) else myDevices(device)
    }

    fun confirm(activity: Activity, change: UserChange) {
        val before = roster ?: return
        if (before.pending?.let { it != change } ?: (before.status != change.expected || change.user !in before.people)) return
        administer(activity, change = change)
    }

    fun discard(activity: Activity, change: UserChange) {
        if (roster?.pending == change) administer(activity, discard = change)
    }
}
