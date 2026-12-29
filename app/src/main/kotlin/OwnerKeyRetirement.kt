package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v3.HelperBundle
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Promotion predates generatedHere. requestedBy is set only on a fresh phone-generated key.
internal val CloudKey.ownsServerEntry: Boolean
    get() = full && (generatedHere || requestedBy != null)

/** The local deletion journal starts only after remote removal is confirmed. */
internal suspend fun retireOwnerEntry(
    expected: CloudKey?, current: () -> CloudKey?, confirmedAbsent: Boolean,
    remove: suspend (CloudKey) -> Unit, local: suspend () -> Unit,
) {
    fun checkKey() {
        if (expected != current()) throw SetupFailure("The Owner key changed. Review the current key before deleting it.")
    }
    checkKey()
    if (expected != null && expected.ownsServerEntry && !confirmedAbsent) {
        remove(expected)
        checkKey()
    }
    local()
}

internal suspend fun CloudVault.retireGenerated(key: CloudKey, bundle: HelperBundle, guard: () -> Unit) {
    require(key.ownsServerEntry && admin == key && !forgettingOwner)
    try {
        guard()
        val login = if (pendingAdministrator == key) verificationLogin(key, guard)
            else fullLogin(key.binding, guard)
        withContext(Dispatchers.IO) {
            login.removeGeneratedOwnerKey(key.id, key.requestedBy, key.publicData, key.fingerprint,
                confirmed = true, exclusive = true, bundle = bundle, installApproved = true) {
                guard()
                check(admin == key && !forgettingOwner)
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val reason = (e as? SetupFailure)?.reason?.takeUnless { it.matches(Regex("[A-Z_]+")) }
        throw SetupFailure(listOfNotNull(reason, "Server removal unconfirmed. This phone kept the Owner key. " +
            "Check the connection and retry. If the key is no longer installed, verify its absence in authorized_keys before finishing locally.").joinToString(" "))
    }
}
