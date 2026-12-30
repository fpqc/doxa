package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v4.LibraryUser
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerGrant

/** These screens live only as long as the user roster used to open them. */
internal sealed interface CloudPeoplePage {
    data object Invitations : CloudPeoplePage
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
        Invitations, is Profile, Retry, Discard -> List
        is Device -> if (user == null) List else Profile(user)
        is RemoveDevice -> device
        is Permission -> Profile(user)
        is RemoveReader -> Profile(change.user)
    }

    fun title(admin: Boolean) = when (this) {
        Invitations -> cloudText(R.string.cl_history)
        List -> if (admin) cloudText(R.string.cl_enroll_people) else cloudText(R.string.cl_enroll_my_devices)
        is Profile -> if (user.isOwner) cloudText(R.string.cl_enroll_my_profile) else user.displayName
        is Device -> grant.label
        is Permission -> cloudText(R.string.cl_enroll_change_permission)
        is RemoveDevice -> cloudText(R.string.cl_enroll_confirm_revoke_device)
        is RemoveReader -> cloudText(R.string.cl_enroll_confirm_revoke_person)
        Retry -> cloudText(R.string.cl_enroll_pending_change)
        Discard -> cloudText(R.string.cl_enroll_confirm_discard)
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

internal fun UserRoster.refreshedDevice(old: CloudPeoplePage.Device): CloudPeoplePage {
    val fresh = devices.singleOrNull { it.grantId == old.grant.grantId && it.profileId == old.grant.profileId }
        ?: return afterChange(old.user?.profileId)
    return CloudPeoplePage.Device(people.singleOrNull { it.profileId == fresh.profileId }, fresh)
}
