package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v3.Binding
import io.github.fpqc.doxa.cloudlibrary.v4.*
import io.mockk.every
import io.mockk.mockk
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.UUID
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class LibraryUsersTest : CloudTextFixture() {
    private fun id() = UUID.randomUUID().toString()
    private val status = OwnerStatus(
        Binding("books.example", 22, "reader", "SHA256:" + "A".repeat(43), "/books", id()),
        id(), "1-2", 6, true
    )
    private fun user(role: String, owner: Boolean = false, state: String = "active", count: Int = 1) =
        Json.decodeFromJsonElement<LibraryUser>(buildJsonObject {
            put("binding", Json.encodeToJsonElement(status.binding))
            put("rootId", status.rootId)
            put("profileId", if (owner) status.profileId else id())
            put("displayName", if (owner) "Alex" else "Sam")
            put("role", role)
            put("status", state)
            put("accessRevision", 3L)
            put("isOwner", owner)
            put("deviceCount", count)
        })

    private fun device(person: LibraryUser): OwnerGrant {
        val grant = id()
        return mockk {
            every { grantId } returns grant
            every { profileId } returns person.profileId
            every { isOwner } returns person.isOwner
            every { revoked } returns person.revoked
            every { accessRevision } returns person.accessRevision
            every { role } returns person.role
        }
    }

    @Test fun inlineBackTracksThePersonAndDeviceWithoutOpeningAnOwnerRosterForAReader() {
        val friend = user("friend")
        val phone = device(friend)
        val profile = CloudPeoplePage.Profile(friend)
        val detail = CloudPeoplePage.Device(friend, phone)
        assertEquals(detail, CloudPeoplePage.RemoveDevice(detail).parent())
        assertEquals(profile, detail.parent())
        assertEquals(profile, CloudPeoplePage.Permission(friend).parent())
        assertEquals(profile, CloudPeoplePage.RemoveReader(UserChange(status, friend, null)).parent())
        assertEquals(CloudPeoplePage.List, profile.parent())
        assertEquals(CloudPeoplePage.List, CloudPeoplePage.Device(null, phone).parent())
        assertEquals("My devices", CloudPeoplePage.List.title(admin = false))
        assertEquals("Revoke device access?", CloudPeoplePage.RemoveDevice(detail).title(admin = true))
        assertEquals("Revoke person’s access?", CloudPeoplePage.RemoveReader(UserChange(status, friend, null)).title(admin = true))
        assertEquals(CloudPeoplePage.List, CloudPeoplePage.Invitations.parent())
        assertEquals("Invitations", CloudPeoplePage.Invitations.title(admin = true))
        assertNull(CloudPeoplePage.List.parent())
        assertThrows(IllegalArgumentException::class.java) { CloudPeoplePage.Device(user("manager"), phone) }
    }

    @Test fun rosterRefreshResolvesByProfileIdAndRevocationPreservesThisPhone() {
        val owner = user("manager", owner = true)
        val here = device(owner)
        val first = user("friend")
        val second = user("manager") // same display name, different profile
        val one = device(first)
        val two = device(second)
        val roster = UserRoster(status, listOf(first, owner, second), listOf(here, one, two), here.grantId)
        assertEquals(CloudPeoplePage.Profile(second), roster.afterChange(second.profileId))
        assertEquals(CloudPeoplePage.List, roster.afterChange(id()))
        assertFalse(roster.canRevoke(CloudPeoplePage.Device(owner, here)))
        assertFalse(roster.canRevoke(CloudPeoplePage.Device(null, two)))
        val other = CloudPeoplePage.Device(second, two)
        assertEquals(other, roster.refreshedDevice(other))
        assertEquals(CloudPeoplePage.Profile(second),
            roster.refreshedDevice(CloudPeoplePage.Device(second, device(second))))
        assertTrue(roster.canRevoke(other))
        assertFalse(roster.copy(pending = UserChange(status, second, "guest")).canRevoke(other))
        val own = UserRoster(null, emptyList(), listOf(one, device(first)), one.grantId)
        assertFalse(own.canRevoke(CloudPeoplePage.Device(null, one)))
        assertFalse(own.canRevoke(CloudPeoplePage.Device(null, two)))
        assertTrue(own.canRevoke(CloudPeoplePage.Device(null, own.devices.last())))
    }

    @Test fun interruptedChangeAndRevokeKeepTheOriginalIdentityAndReview() {
        val friend = user("friend")
        for (target in listOf("guest", "manager", null)) {
            val change = UserChange(status, friend, target)
            val checked = Json.decodeFromString<UserChange>(Json.encodeToString(change))
            assertEquals(change, checked)
            assertEquals(3L, checked.user.accessRevision)
            assertTrue(checked.sameLibrary(status.copy(revision = 10)))
            assertFalse(checked.sameLibrary(status.copy(rootId = "1-3")))
            assertFalse(checked.sameLibrary(status.copy(profileId = id())))
            assertFalse(checked.sameLibrary(status.copy(binding = status.binding.copy(port = 23))))
        }
        for (invalid in listOf(user("manager", owner = true), user("friend", state = "pending"),
            user("guest", state = "revoked"))) {
            assertThrows(IllegalArgumentException::class.java) { UserChange(status, invalid, null) }
        }
        for (badRole in listOf("friend", "owner", "admin"))
            assertThrows(IllegalArgumentException::class.java) { UserChange(status, friend, badRole) }
    }

    @Test fun noDeviceCountFromAnotherRevisionOrProfile() {
        val owner = user("manager", owner = true)
        val here = device(owner)
        val friend = user("friend", count = 2)
        val one = device(friend)
        val two = device(friend)
        val users = listOf(owner, friend)
        val grants = listOf(one, two, here)
        val roster = UserRoster(status, users, grants, here.grantId)
        assertEquals(2, roster.people.single { !it.isOwner }.deviceCount)
        assertThrows(IllegalArgumentException::class.java) { roster.copy(devices = listOf(here, one)) }
        assertThrows(IllegalArgumentException::class.java) { roster.copy(people = listOf(owner)) }
        assertThrows(IllegalArgumentException::class.java) { roster.copy(status = null, people = emptyList()) }
        every { two.accessRevision } returns 4L
        assertThrows(IllegalArgumentException::class.java) { roster.copy() }
        assertEquals(listOf(here), UserRoster(null, emptyList(), listOf(here), here.grantId).devices)
    }

    @Test fun deviceProtectionMatchesOnlyTheExactLocalGrantAndKey() {
        val person = user("friend")
        val grant = device(person)
        val pair = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
        val local = OwnerDevice(status.binding, person.profileId, status.rootId, grant.grantId,
            Base64.getEncoder().encodeToString(publicBlob(pair.public)))
        every { grant.fingerprint } returns local.fingerprint
        assertTrue(grant.matchesDeviceKey(local))
        assertFalse(grant.matchesDeviceKey(local.copy(profileId = id())))
        assertFalse(grant.matchesDeviceKey(local.copy(grantId = id())))
        every { grant.fingerprint } returns "SHA256:" + "B".repeat(43)
        assertFalse(grant.matchesDeviceKey(local))
    }

    @Test fun recoveringAnExistingUserRestoresOneProfileAndNeverAssignsANewRole() {
        val pair = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
        val owner = OwnerDevice(status.binding, status.profileId, status.rootId, id(),
            Base64.getEncoder().encodeToString(publicBlob(pair.public)))
        for (role in listOf("friend", "manager", "guest")) {
            val person = user(role, count = 0)
            val pending = ReaderInvitation(owner, id(), person.displayName, role, person)
            val saved = Json.decodeFromString<ReaderInvitation>(Json.encodeToString(pending))
            assertEquals(pending, saved)
            assertEquals(person.profileId, saved.existing?.profileId)
            assertEquals(person.role, saved.role)
            assertEquals(person.accessRevision, saved.existing?.accessRevision)
            assertThrows(IllegalArgumentException::class.java) {
                saved.copy(role = if (role == "guest") "friend" else "guest")
            }
            assertThrows(IllegalArgumentException::class.java) { saved.copy(displayName = "Other") }
        }
        for (invalid in listOf(user("manager", owner = true), user("guest", state = "revoked")))
            assertThrows(IllegalArgumentException::class.java) {
                ReaderInvitation(owner, id(), invalid.displayName, invalid.role, invalid)
            }
    }
}
