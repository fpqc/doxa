package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v3.ConnectionState
import io.github.fpqc.doxa.cloudlibrary.v3.Mode

// A newly issued reading key can survive a failed first login while the saved
// transport is still plain SFTP. Voluntary personal SFTP retains its old key too.
internal fun ConnectionState.needsUpgradeLink(hasReadingKey: Boolean) =
    hasReadingKey && mode == Mode.SFTP && !isOwnerFallback

internal enum class CloudPage(private val titleId: Int) {
    ACTIVITY(R.string.cl_lib_activity), PEOPLE(R.string.cl_lib_people), SERVER(R.string.cl_lib_server),
    TRANSFER(R.string.cl_lib_transfer_details), PREFERENCES(R.string.cl_lib_transfer_preferences),
    HEALTH(R.string.cl_lib_library_health), VERIFY(R.string.cl_lib_verify_library), ISSUES(R.string.cl_lib_library_issues),
    CONNECTION(R.string.cl_lib_connection), KEYS(R.string.cl_lib_keys_on_this_phone), STATUS(R.string.cl_lib_security_status), SHARING(R.string.cl_lib_sharing);

    val title: String get() = cloudText(titleId)
}

// Page visibility follows live access. The operation itself still checks the current grant.
internal data class CloudNavigation(
    val configured: Boolean,
    val server: Boolean,
    val people: Boolean,
    val manage: Boolean,
) {
    val tabs = buildList {
        add(CloudPage.ACTIVITY)
        if (people) add(CloudPage.PEOPLE)
        if (server) add(CloudPage.SERVER)
    }

    fun visible(page: CloudPage): CloudPage = when (page) {
        CloudPage.PEOPLE -> if (people) page else CloudPage.ACTIVITY
        CloudPage.SERVER, CloudPage.STATUS, CloudPage.SHARING -> if (server) page else CloudPage.ACTIVITY
        CloudPage.PREFERENCES, CloudPage.HEALTH, CloudPage.VERIFY, CloudPage.ISSUES ->
            if (configured && manage) page else CloudPage.ACTIVITY
        CloudPage.ACTIVITY, CloudPage.TRANSFER, CloudPage.CONNECTION, CloudPage.KEYS -> page
    }

    fun parent(page: CloudPage, openedFrom: CloudPage? = null): CloudPage? = when (page) {
        CloudPage.ACTIVITY, CloudPage.PEOPLE, CloudPage.SERVER -> null
        CloudPage.VERIFY, CloudPage.ISSUES -> visible(CloudPage.HEALTH)
        CloudPage.CONNECTION, CloudPage.KEYS -> when {
            openedFrom == CloudPage.ACTIVITY -> CloudPage.ACTIVITY
            openedFrom == CloudPage.SHARING -> visible(CloudPage.SHARING)
            server -> CloudPage.SERVER
            else -> visible(CloudPage.PEOPLE)
        }
        CloudPage.HEALTH, CloudPage.STATUS, CloudPage.SHARING -> visible(CloudPage.SERVER)
        CloudPage.PREFERENCES, CloudPage.TRANSFER -> CloudPage.ACTIVITY
    }
}
