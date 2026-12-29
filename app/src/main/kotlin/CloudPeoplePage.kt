package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v4.LibraryUser
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerGrant

/** These screens live only as long as the user roster used to open them. */
internal sealed interface CloudPeoplePage {
    data object List : CloudPeoplePage
    data class Profile(val user: LibraryUser) : CloudPeoplePage
    data class Permission(val user: LibraryUser) : CloudPeoplePage
    data class Device(val user: LibraryUser?, val grant: OwnerGrant) : CloudPeoplePage {
        init { require(user == null || user.profileId == grant.profileId) }
    }
    data class RemoveDevice(val device: Device) : CloudPeoplePage
    data class RemoveReader(val change: UserChange) : CloudPeoplePage
    data object Retry : CloudPeoplePage
    data object Discard : CloudPeoplePage

    fun parent(): CloudPeoplePage? = when (this) {
        List -> null
        is Profile, Retry, Discard -> List
        is Device -> if (user == null) List else Profile(user)
        is RemoveDevice -> device
        is Permission -> Profile(user)
        is RemoveReader -> Profile(change.user)
    }

    fun title(admin: Boolean) = when (this) {
        List -> if (admin) "People" else "My devices"
        is Profile -> if (user.isOwner) "My profile" else user.displayName
        is Device -> grant.label
        is Permission -> "Change permission"
        is RemoveDevice -> "Revoke this device?"
        is RemoveReader -> "Revoke access?"
        Retry -> "Review pending change"
        Discard -> "Forget the local retry?"
    }
}

internal fun UserRoster.afterChange(profileId: String?): CloudPeoplePage {
    val user = people.singleOrNull { it.profileId == profileId && it.status == "active" }
    return if (user == null) CloudPeoplePage.List else CloudPeoplePage.Profile(user)
}

internal fun UserRoster.canRevoke(device: CloudPeoplePage.Device) =
    device.grant.grantId != here && !device.grant.revoked && device.grant in devices &&
        (if (status == null) device.user == null
        else device.user?.status == "active" && device.user in people && pending == null)
