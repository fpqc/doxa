package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.util.UUID
import kotlin.uuid.Uuid

/**
 * Explicit checkPreviousHandoff release rehearsal. The production Kotlin client is unchanged
 * from 52818623. Use both real asset bundles with that client, a temporary host and real gates.
 */
class PreviousHandoff {
    @get:Rule val temp = TemporaryFolder()
    private fun id() = UUID.randomUUID().toString()
    private val previous = HelperBundle { File(System.getProperty("doxa.previous.assets"), it).inputStream() }
    private val current = keyFixtureBundle()
    private val server by lazy { GateFixture(temp, Binding("test", 22, "reader", "SHA256:pin", "/books", id())) }
    private val endpoint get() = server.endpoint

    private fun setup(bundle: HelperBundle) = RemoteSetup(object : Host by server.disk {
        override val atomicReplace = true
        override fun chmod(path: String, mode: Int) {
            require(path.startsWith(server.account.path + "/.local") && mode == 448)
            Files.setPosixFilePermissions(File(path).toPath(), PosixFilePermissions.fromString("rwx------"))
        }
        override fun remove(path: String, directory: Boolean) {
            require(!directory && File(path) == server.gate)
            check(server.gate.delete())
        }
        override fun <T> execute(command: String, request: InputStream, consume: (InputStream) -> T): T =
            if (command == "uname -m") consume("x86_64\n".byteInputStream())
            else server.hostFor(null).execute(command, request, consume)
    }, bundle, endpoint, TransferQueue())

    private fun oldGrant(): GateGrant {
        val old = previous.artifact(Architecture.X64)
        assertNotEquals(old.digest, current.artifact(Architecture.X64).digest)
        setup(previous).use { client ->
            client.administer(client.planOwner(true), approved = true).use { it.initialize(id(), approved = true) }
        }
        assertEquals(old.digest, server.gate.readBytes().sha())
        return GateAdmin(server.hostFor(null), endpoint).use { admin ->
            val state = admin.inspect()
            val grant = GateGrant(state.owner, state.rootId, newDevicePublicKey())
            admin.grant(grant)
            admin.activate(state, grant, exclusive = true)
            grant
        }
    }

    @Test fun replacementOwnerUpdatesWithoutOriginalReadingKey() {
        val original = oldGrant()
        val oldBytes = server.gate.readBytes()
        setup(current).use { client ->
            val plan = client.planOwner(true, allowUpdate = true)
            assertTrue(plan.updatingHelper)
            assertArrayEquals(oldBytes, server.gate.readBytes())
            assertThrows(IllegalStateException::class.java) { client.updateHelper(plan, false) {} }
            client.updateHelper(plan, true) {}
            val restored = client.planOwner(true)
            assertEquals(original.owner.profileId, restored.profileId)
            assertTrue(restored.gated)
        }
        assertEquals(current.artifact(Architecture.X64).digest, server.gate.readBytes().sha())
        RemoteSetup(server.hostFor(original), current, endpoint, TransferQueue()).openGate(original).close()
    }

    @Test fun savedPersonalStoreNeedsNeitherGate() {
        val saved = setup(previous).use { it.openPersonal(it.planOwner(false), true) }.use { it.state }
        setup(current).use { it.openPersonal(it.planOwner(false, saved), true) }.use {
            assertEquals(saved, it.state)
        }
        assertFalse(server.gate.exists())
    }

    @Test fun dirtyLibraryCannotStartWithdrawal() {
        val grant = oldGrant()
        val device = OwnerDevice(endpoint, grant.owner.profileId, grant.rootId, grant.grantId, grant.publicData)
        val revision = server.folder.resolve("revision")
        revision.appendBytes(byteArrayOf(0))
        assertThrows(SetupFailure::class.java) { setup(previous).use { it.reviewHandoff(device, null, true) } }
        assertThrows(SetupFailure::class.java) { setup(current).use { it.planOwner(false) } }
        assertEquals(1L, revision.length())
        assertEquals("gated", decode(server.folder.resolve("library.json").readBytes()).text("access"))
    }

    @Test fun missingActiveGateCannotBecomeAnOwnerInterval() {
        val grant = oldGrant()
        val device = OwnerDevice(endpoint, grant.owner.profileId, grant.rootId, grant.grantId, grant.publicData)
        check(server.gate.delete())
        assertThrows(SetupFailure::class.java) { setup(current).use { it.planOwner(true) } }
        assertThrows(SetupFailure::class.java) { setup(current).use { it.planOwner(false) } }
        assertThrows(IllegalArgumentException::class.java) {
            setup(current).use { it.reviewHandoff(device, null, true) }
        }
        assertFalse(server.gate.exists())
        setup(current).use { client ->
            val repair = client.planOwner(true, allowUpdate = true)
            assertTrue(repair.updatingHelper)
            client.updateHelper(repair, true) {}
            assertFalse(client.planOwner(true, allowUpdate = true).updatingHelper)
        }
        RemoteSetup(server.hostFor(grant), current, endpoint, TransferQueue()).openGate(grant).close()
    }

    @Test fun previousOwnerWithdrawsAndCurrentOwnerReactivates() {
        val oldDigest = previous.artifact(Architecture.X64).digest
        val oldUtility = setup(previous).use {
            val path = it.host.keyTool(previous, installApproved = true)
            assertEquals("./$KEY_TOOLS/$oldDigest/doxa-remote", path)
            server.account.resolve(path).also { binary -> assertEquals(oldDigest, binary.readBytes().sha()) }
        }
        val grant = oldGrant()
        val device = OwnerDevice(endpoint, grant.owner.profileId, grant.rootId, grant.grantId, grant.publicData)
        fun HelperBundle.review(ticket: String? = null) = setup(this).use { it.reviewHandoff(device, ticket, true) }
        fun HelperBundle.change(review: HandoffReview, action: HandoffAction) =
            setup(this).use { it.changeHandoff(review, action, true, true) {} }
        fun HelperBundle.open(key: GateGrant) =
            RemoteSetup(server.hostFor(key), this, endpoint, TransferQueue()).openGate(key)
        fun mismatch(bundle: HelperBundle) {
            val before = server.gate.readBytes().sha()
            assertThrows(SetupFailure::class.java) { setup(bundle).use { it.planOwner(true) } }
            assertThrows(SetupFailure::class.java) { bundle.review() }
            assertEquals(before, server.gate.readBytes().sha())
        }

        val body = "Handoff fixture".encodeToByteArray()
        val key = BookGeneration(endpoint.libraryId, body.sha(), Uuid.generateV7().toString())
        val record = EntryRecord.create(key, body.size.toLong(), "handoff.epub", "EPUB", buildJsonObject {}, 1)
        val notes = ProfileFile(ProfileKind.NOTES, key)
        val oldState = previous.open(grant).use {
            it.publish(record, id(), null, { body.inputStream() }) {}
            it.state
        }
        mismatch(current)
        // The separate utility can be approved without changing or withdrawing the active gate.
        val digest = current.artifact(Architecture.X64).digest
        setup(current).use {
            assertThrows(SetupFailure::class.java) { it.host.keyTool(current, installApproved = false) }
            val path = it.host.keyTool(current, installApproved = true)
            assertEquals("./$KEY_TOOLS/$digest/doxa-remote", path)
            assertEquals(digest, server.account.resolve(path).readBytes().sha())
            assertEquals(previous.artifact(Architecture.X64).digest, server.gate.readBytes().sha())
        }
        val offline = noteVersion(key, "Pending")
        val checkpoint = current.open(grant).use {
            assertEquals(oldState, it.state)
            val sync = ProfileSync(it.access) {}
            sync.enqueue(notes, offline)
            sync.export(notes)
        }
        val other = GateGrant(OwnerIdentity(endpoint, id()), grant.rootId, newDevicePublicKey(), role = "friend")
        val stale = previous.review()
        GateAdmin(server.hostFor(null), endpoint).use {
            it.enableLinks(it.inspect(), exclusive = true)
            it.assign(other, "Other phone", createProfile = true, confirmed = true)
        }
        assertThrows(SetupFailure::class.java) { previous.change(stale, HandoffAction.WITHDRAW) }
        val personalNote = JsonArray(listOf(noteVersion(key, "Other profile")))
        previous.open(other).use { it.replace(notes, null, personalNote) }
        val links = server.managed.readBytes()
        val start = previous.review()
        previous.change(start, HandoffAction.WITHDRAW)
        val withdrawn = previous.review(start.ticket)
        assertEquals(HandoffPhase.WITHDRAWN, withdrawn.phase)
        assertThrows(SetupFailure::class.java) { current.review(start.ticket) }
        previous.change(withdrawn, HandoffAction.UNINSTALL)
        assertFalse(server.gate.exists())
        val interval = current.review(start.ticket)
        assertEquals(HandoffPhase.PERSONAL, interval.phase)
        assertEquals(start.ticket, interval.ticket)
        setup(current).use { it.openHandoff(interval, oldState, emptyMap(), true, true) }.use {
            assertEquals(start.revision, it.finishHandoff())
        }
        current.change(interval, HandoffAction.REINSTALL)
        assertEquals(current.artifact(Architecture.X64).digest, server.gate.readBytes().sha())
        assertThrows(SetupFailure::class.java) { current.open(grant) }
        val restored = current.review(start.ticket)
        assertEquals(withdrawn.receipt, restored.receipt)
        current.change(restored, HandoffAction.REACTIVATE)
        mismatch(previous)
        assertEquals(oldDigest, oldUtility.readBytes().sha())
        setup(current).use { assertEquals(FIXTURE_GATE, it.host.keyTool(current, installApproved = false)) }
        val end = current.review()
        assertEquals(HandoffPhase.SHARING, end.phase)
        assertEquals(start.roster, end.roster)
        assertEquals(start.users, end.users)
        assertArrayEquals(links, server.managed.readBytes())
        previous.open(grant).use { assertEquals(oldState, it.state) }
        current.open(grant).use { client ->
            assertEquals(oldState, client.state)
            assertEquals(mapOf(key.bookHash to record), client.inventory().books)
            val bytes = ByteArrayOutputStream()
            client.verify(record, bytes)
            assertArrayEquals(body, bytes.toByteArray())
            assertNull(client.read(notes))
            val saved = Json.decodeFromString<ProfileCheckpoint>(checkpoint.decodeToString())
            val retry = ProfileSync(client.access, listOf(saved)) {}
            assertEquals(listOf(notes), retry.pending())
            assertTrue(retry.sync(client).single().warning == null)
            assertTrue(retry.pending().isEmpty())
            assertEquals(JsonArray(listOf(offline)), client.read(notes)!!.payload)
        }
        current.open(other).use { assertEquals(personalNote, it.read(notes)!!.payload) }
    }
}
