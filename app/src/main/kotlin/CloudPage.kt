package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v3.ConnectionState
import io.github.fpqc.doxa.cloudlibrary.v3.Mode

// A newly issued reading key can survive a failed first login while the saved
// transport is still plain SFTP. Voluntary personal SFTP retains its old key too.
internal fun ConnectionState.needsUpgradeLink(hasReadingKey: Boolean) =
    hasReadingKey && mode == Mode.SFTP && !isOwnerFallback

internal enum class CloudPage(val title: String) {
    ACTIVITY("Activity"), PEOPLE("People"), SERVER("Server"),
    TRANSFER("Transfer details"), PREFERENCES("Transfer preferences"),
    HEALTH("Library health"), VERIFY("Verify library"), ISSUES("Library issues"),
    CONNECTION("Connection"), KEYS("Keys on this phone"), STATUS("Security status"), SHARING("Sharing"),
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
