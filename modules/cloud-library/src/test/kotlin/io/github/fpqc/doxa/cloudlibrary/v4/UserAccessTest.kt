package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.UUID
import kotlin.uuid.Uuid

/** Exercise the same commands as the app against isolated, real helper processes. */
class UserAccessTest {
    @get:Rule val temp = TemporaryFolder()
    private fun id() = UUID.randomUUID().toString()
    private val binding = Binding("test", 22, "reader", "SHA256:pin", "/books", id())

    private fun GateFixture.link(issuer: GateProvider): GateGrant {
        val token = issuer.links.invite(id(), true)
        lateinit var qr: ByteArray
        token.render { qr = it.copyOf() }
        val parsed = OwnerTicket.scan(qr)
        assertEquals(token.link, parsed.link)
        assertFalse(parsed.link.isOwner)
        val grant = GateGrant(parsed.link.owner, parsed.link.rootId, newDevicePublicKey(),
            role = parsed.link.role, accessRevision = parsed.link.accessRevision)
        val request = parsed.use {
            claimDevice(hostFor(null, it.link.invitationId), it.link, grant, "Tablet")
        }
        val candidate = issuer.links.status(token.link.invitationId)
        assertEquals(request.receipt, candidate)
        assertEquals(LinkState.CONFIRMED, issuer.links.confirm(candidate, grant.fingerprint, true).state)
        return grant
    }

    @Test fun changesApplyToAllDevicesWithoutRewritingKeysAndStaleWorkCannotResume() =
        with(GateFixture(temp, binding)) {
            install()
            GateAdmin(hostFor(null), endpoint).use { admin ->
                val owner = OwnerIdentity(endpoint, id())
                val personal = admin.initialize(owner)
                val companion = GateGrant(owner, personal.rootId, newDevicePublicKey())
                admin.grant(companion)
                val active = admin.activate(personal, companion, exclusive = true)
                admin.enableLinks(active, true)
                val friend = GateGrant(OwnerIdentity(endpoint, id()), active.rootId,
                    newDevicePublicKey(), role = "friend")
                admin.assign(friend, "Phone", createProfile = true, confirmed = true, displayName = "Sam")
                fun user() = admin.users().single { it.profileId == friend.owner.profileId }
                fun open(device: GateGrant) = GateProvider.open(hostFor(device), device)
                val initial = user()
                assertEquals("Sam", initial.displayName)
                assertEquals(1L, initial.accessRevision)
                assertFalse(initial.isOwner)
                val me = admin.users().single { it.isOwner }
                assertThrows(IllegalArgumentException::class.java) { admin.changeUser(me, null, id(), true) }
                val tablet = open(friend).use { phone ->
                    val tablet = link(phone)
                    val devices = phone.links.devices()
                    assertEquals(setOf(friend.grantId, tablet.grantId), devices.map { it.grantId }.toSet())
                    assertEquals(friend.grantId, devices.single { it.grantId == tablet.grantId }.issuer)
                    val own = admin.roster().single { it.isOwner }
                    assertThrows(IllegalArgumentException::class.java) { phone.links.revoke(own, true) }
                    assertEquals(2, user().deviceCount)
                    val prior = managed.readBytes()
                    val op = id()
                    admin.changeUser(initial, "manager", op, true)
                    admin.changeUser(initial, "manager", op, true)
                    assertArrayEquals(prior, managed.readBytes())
                    assertThrows(UserAccessChanged::class.java) { phone.checkUserAccess() }
                    tablet
                }
                val manager = user()
                assertEquals("manager", manager.role)
                assertEquals(2L, manager.accessRevision)
                assertThrows(SetupFailure::class.java) { admin.changeUser(initial, "guest", id(), true) }
                val staleRecovery = GateGrant(friend.owner, active.rootId, newDevicePublicKey(), role = "friend")
                assertThrows(SetupFailure::class.java) { admin.recover(staleRecovery, "Replacement", true) }
                assertFalse(staleRecovery.line(account.path) in managed.readLines().map { it.substringBefore(" Doxa: ") })
                val refreshed = GateGrant(friend.owner, active.rootId, friend.publicData, friend.grantId,
                    manager.role, manager.accessRevision)
                open(refreshed).use { phone ->
                    open(tablet).use { other ->
                        assertFalse(phone.readOnly)
                        assertFalse(other.readOnly)
                        assertEquals(manager.accessRevision, other.state.accessRevision)
                        val pending = Pending(endpoint.libraryId, "a".repeat(64), Uuid.generateV7().toString(),
                            "local", Work.UPLOAD, profileKey = phone.state.profileKey)
                        phone.checkPending(listOf(pending))
                        assertThrows(UserAccessChanged::class.java) { other.checkPending(listOf(pending)) }
                        val shelf = ProfileFile(ProfileKind.BOOKSHELVES)
                        val sync = ProfileSync(phone.access) {}
                        sync.enqueue(shelf, shelfRow(endpoint.libraryId, "Books"))
                        assertNull(sync.sync(phone).single().warning)
                        val saved = other.read(shelf)
                        assertNotNull(saved)
                        val prior = managed.readBytes()
                        admin.changeUser(manager, "guest", id(), true)
                        assertThrows(UserAccessChanged::class.java) { other.sharedRevision() }
                        open(friend).use { guest ->
                            assertTrue(guest.readOnly)
                            assertThrows(IllegalArgumentException::class.java) { guest.links }
                            assertThrows(SetupFailure::class.java) { guest.read(shelf) }
                        }
                        admin.changeUser(user(), "manager", id(), true)
                        assertArrayEquals(prior, managed.readBytes())
                        // Both grants have the same permission as before. Old revisions are still fenced.
                        sync.enqueue(shelf, shelfRow(endpoint.libraryId, "Pending"))
                        assertThrows(UserAccessChanged::class.java) { sync.sync(phone) }
                        assertEquals(listOf(shelf), sync.pending())
                        open(refreshed).use { reconnected ->
                            assertThrows(UserAccessChanged::class.java) { reconnected.checkPending(listOf(pending)) }
                            assertEquals(saved, reconnected.read(shelf))
                            val extra = link(reconnected)
                            val row = reconnected.links.devices().single { it.grantId == extra.grantId }
                            reconnected.links.revoke(row, true)
                            assertThrows(SetupFailure::class.java) { open(extra) }
                        }
                    }
                }
                val last = user()
                val revoke = id()
                admin.changeUser(last, null, revoke, true)
                admin.changeUser(last, null, revoke, true)
                assertTrue(user().revoked)
                for (grant in listOf(friend, tablet)) assertThrows(SetupFailure::class.java) { open(grant) }
                open(companion).use { it.checkUserAccess() }
            }
        }

    @Test fun rosterPagesRejectChangedTokensAndRepeatedKeys() {
        val ids = List(2) { id() }.sorted()
        fun page(index: Int, digest: String) = buildJsonObject {
            put("accessModel", "users-v1")
            put("rosterDigest", digest.repeat(64))
            putJsonArray("entries") { add(buildJsonObject { put("grantId", ids[index]) }) }
            put("cursor", if (index == 0) JsonPrimitive(ids[index]) else JsonNull)
        }
        val rows = accessPages("grantId") { args ->
            if ("cursor" !in args) page(0, "a")
            else {
                assertEquals(ids.first(), args.text("cursor"))
                assertEquals("a".repeat(64), args.text("rosterDigest"))
                page(1, "a")
            }
        }
        assertEquals(ids, rows.entries.map { it.jsonObject.text("grantId") })
        assertThrows(SetupFailure::class.java) {
            accessPages("grantId") { if ("cursor" in it) page(1, "b") else page(0, "a") }
        }
        assertThrows(IllegalArgumentException::class.java) { accessPages("grantId") { page(0, "a") } }
    }
}
