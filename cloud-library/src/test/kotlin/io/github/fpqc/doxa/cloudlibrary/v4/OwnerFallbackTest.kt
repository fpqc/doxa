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
import java.io.IOException
import java.util.UUID
import kotlin.uuid.Uuid

/** Real test gate and a local SFTP filesystem double. No account or helper discovery outside the fixture. */
class OwnerFallbackTest {
    @get:Rule val temp = TemporaryFolder()
    private fun id() = UUID.randomUUID().toString()
    private val shelves = ProfileFile(ProfileKind.BOOKSHELVES)

    private inner class Library {
        val server = GateFixture(temp, Binding("test", 22, "reader", "SHA256:pin", "/books", id()))
        val endpoint = server.endpoint
        val owner = OwnerIdentity(endpoint, id())
        val admin = GateAdmin(server.hostFor(null), endpoint)
        val grant: GateGrant
        val roster: List<RosterEntry>
        val plan: Withdrawal

        init {
            server.install()
            val state = admin.initialize(owner)
            grant = GateGrant(owner, state.rootId, newDevicePublicKey())
            admin.grant(grant)
            admin.activate(state, grant, exclusive = true)
            roster = admin.roster()
            plan = admin.planWithdrawal(roster)
        }

        fun pause() = admin.withdraw(plan, confirmed = true, exclusive = true)
        fun open() = GateProvider.open(server.hostFor(grant), grant)
        fun setup(host: Host = server.disk) = RemoteSetup(
            host, HelperBundle { error("Never auto-install") }, endpoint, null, TransferQueue()
        )
        fun removeGate() = check(server.gate.delete())
        fun fallback(receipt: OwnerFallback, host: Host = server.disk, recover: FallbackPublication? = null) =
            setup(host).ownerFallback(receipt, fullAccessApproved = true, exclusive = true, recovery = recover)
    }

    @Test fun handoffRequiresLiveConsentAndFencesStaleSessions() = with(Library()) {
        val restricted = open()
        assertThrows(IllegalArgumentException::class.java) { admin.withdraw(plan, false, true) }
        assertThrows(IllegalArgumentException::class.java) { admin.withdraw(plan, true, false) }
        assertThrows(SetupFailure::class.java) {
            admin.withdraw(plan.copy(rosterDigest = "0".repeat(64)), true, true)
        }
        assertEquals(0L, restricted.sharedRevision())
        val receipt = pause()
        assertEquals(receipt, pause())
        assertTrue(admin.inspect().fallback)
        assertThrows(SetupFailure::class.java) { restricted.sharedRevision() }
        assertThrows(SetupFailure::class.java) { fallback(receipt) }
        removeGate()
        val old = server.gate.parentFile.resolve("old")
        check(old.mkdir())
        assertThrows(SetupFailure::class.java) { fallback(receipt) }
        check(old.delete())
        assertThrows(SetupFailure::class.java) { setup().personal(false, true, owner) }
        assertThrows(SetupFailure::class.java) { setup().ownerFallback(receipt, false, true) }
        assertThrows(SetupFailure::class.java) { setup().ownerFallback(receipt, true, false) }
        assertThrows(SetupFailure::class.java) { fallback(receipt.copy(plan = plan.copy(handoffId = id()))) }

        val hidden = server.folder.resolve("profiles/" + id()).also { check(it.mkdir()) }
        hidden.resolve("bookshelves.json").writeText("broken")
        val visible = object : Host by server.disk {
            override fun list(path: String): List<String> {
                check(path != "${endpoint.root}/profiles")
                check(path != "${endpoint.root}/grants")
                check(path != "${endpoint.root}/handoffs")
                return server.disk.list(path)
            }
            override fun stat(path: String): Entry? {
                check(!path.startsWith(hidden.path))
                return server.disk.stat(path)
            }
        }
        val stale = fallback(receipt, visible)
        val ownerSession = fallback(receipt, visible)
        val change = JsonArray(listOf(shelfRow(endpoint.libraryId, "Research")))
        val saved = ownerSession.replace(shelves, null, change)
        assertEquals(saved, ownerSession.read(shelves))
        assertEquals(0L, ownerSession.inventory().revision)
        val revision = ownerSession.finishFallback()
        assertThrows(CloudConnectionLost::class.java) { ownerSession.inventory() }
        server.install()
        assertThrows(SetupFailure::class.java) { open() }
        assertThrows(SetupFailure::class.java) { stale.replace(shelves, saved, change) }
        assertThrows(IllegalArgumentException::class.java) { admin.reactivate(receipt, revision, roster, true, false) }
        assertThrows(IllegalArgumentException::class.java) { admin.reactivate(receipt, revision, roster, false, true) }
        assertThrows(IllegalArgumentException::class.java) { admin.reactivate(receipt, revision, emptyList(), true, true) }
        val active = admin.reactivate(receipt, revision, roster, true, true)
        assertTrue(active.gated)
        assertEquals(active, admin.reactivate(receipt, revision, roster, true, true))
        open().use { assertEquals(saved, it.read(shelves)) }
        val next = admin.withdraw(admin.planWithdrawal(roster), true, true)
        removeGate()
        assertThrows(SetupFailure::class.java) { stale.replace(shelves, saved, change) }
        stale.close()
        restricted.close()
        fallback(next).use {
            assertNotEquals(ownerSession.access, it.access)
            assertNotEquals(restricted.access, it.access)
            assertEquals(saved, it.read(shelves))
        }
        assertEquals("broken", hidden.resolve("bookshelves.json").readText())
    }

    @Test fun sealedNotesAndCausalEditsSurviveBothWriterTransitions() = with(Library()) {
        val body = "Notes handoff".encodeToByteArray()
        val book = BookGeneration(endpoint.libraryId, body.sha(), Uuid.generateV7().toString())
        val record = EntryRecord.create(book, body.size.toLong(), "book.epub", "EPUB", buildJsonObject {}, 1)
        val file = ProfileFile(ProfileKind.NOTES, book)
        val head = File(owner.directory, file.relativePath())
        fun append(store: ProfileStore, prior: ProfileValue?, row: JsonObject): ProfileValue {
            val payload = file.merge(endpoint.libraryId, prior?.payload?.jsonArray ?: emptyPayload, JsonArray(listOf(row)))
            return store.replace(file, prior, payload)
        }
        val original = noteVersion(book, "Initial")
        val revision = noteVersion(book, "Δ".repeat(9000), original)
        val fromGate = open().use { gate ->
            gate.publish(record, id(), null, { body.inputStream() }) {}
            val first = append(gate, null, original)
            val second = append(gate, first, revision)
            assertEquals(second, gate.read(file))
            assertEquals("STALE", assertThrows(SetupFailure::class.java) {
                append(gate, first, revision)
            }.reason)
            second
        }
        val refs = decode(head.readBytes()).getValue("sealed").jsonArray
        assertEquals(1, refs.size)
        val receipt = admin.withdraw(admin.planWithdrawal(roster), confirmed = true, exclusive = true)
        removeGate()
        val disk = object : Host by server.disk { override val atomicReplace = true }
        val next = noteVersion(book, "漢".repeat(7000), revision)
        val (fromSftp, token) = fallback(receipt, disk).use { session ->
            assertEquals(fromGate, session.read(file))
            val result = append(session, fromGate, next)
            assertEquals(result, session.read(file))
            result to session.finishFallback()
        }
        assertEquals(2L, token)
        val updated = decode(head.readBytes()).getValue("sealed").jsonArray
        assertEquals(2, updated.size)
        assertEquals(refs.first(), updated.first())
        server.install()
        admin.reactivate(receipt, token, roster, true, true)
        open().use { gate ->
            assertEquals(fromSftp, gate.read(file))
            val final = append(gate, fromSftp, noteVersion(book, "Resolved", next))
            assertEquals(final, gate.read(file))
            assertEquals(updated, decode(head.readBytes()).getValue("sealed"))
            val queue = ProfileSync(gate.access) {}
            assertNull(queue.sync(gate, listOf(file)).single().warning)
            assertEquals("Resolved", queue.reading(book).notes.values.single().combined())
            assertEquals(4L, final.revision)
            assertEquals(token, gate.sharedRevision())
        }
    }

    @Test fun unrelatedStagePausesEvenAnAlreadyOpenOwnerWriter() = with(Library()) {
        val receipt = pause()
        removeGate()
        val session = fallback(receipt)
        val interrupted = server.folder.resolve("staging").resolve(id())
        check(interrupted.mkdir())
        val fragment = interrupted.resolve("content").also { it.writeText("partial") }
        val change = JsonArray(listOf(shelfRow(endpoint.libraryId, "Research")))
        assertThrows(SetupFailure::class.java) { session.replace(shelves, null, change) }
        assertThrows(SetupFailure::class.java) { session.finishFallback() }
        assertThrows(SetupFailure::class.java) { fallback(receipt) }
        assertFalse(File(owner.directory, "bookshelves.json").exists())
        assertEquals("partial", fragment.readText())
        Unit
    }

    @Test fun fallbackRechecksHelperBetweenStageAndPublish() = with(Library()) {
        val receipt = pause()
        removeGate()
        val host = object : Host by server.disk {
            override fun put(path: String, body: InputStream, append: Boolean) {
                server.disk.put(path, body, append)
                server.install()
            }
        }
        fallback(receipt, host).use {
            assertThrows(SetupFailure::class.java) {
                it.replace(shelves, null, JsonArray(listOf(shelfRow(endpoint.libraryId, "Research"))))
            }
        }
        assertFalse(File(owner.directory, "bookshelves.json").exists())
        assertThrows(SetupFailure::class.java) { open() }
        assertTrue(admin.inspect().fallback)
    }

    @Test fun recoverRecordedSftpPublicationsAfterLostReplies() = with(Library()) {
        val receipt = pause()
        removeGate()
        val sources = linkedMapOf<EntryRecord, ByteArray>()
        for (point in listOf("intent", "dirty", "bundle", "receipt", "clean")) {
            val bytes = "Owner original $point".encodeToByteArray()
            val key = BookGeneration(endpoint.libraryId, bytes.sha(), Uuid.generateV7().toString())
            val record = EntryRecord.create(key, bytes.size.toLong(), "owner.epub", "EPUB", buildJsonObject {}, 1)
            val operation = id()
            val fault = object : Host by server.disk {
                override fun put(path: String, body: InputStream, append: Boolean) {
                    server.disk.put(path, body, append)
                    if (path.endsWith("/revision") && append) {
                        val dirty = File(path).length() % 2L == 1L
                        if (point == (if (dirty) "dirty" else "clean")) throw IOException(point)
                    }
                }

                override fun publish(from: String, to: String) {
                    server.disk.publish(from, to)
                    if (point == "bundle" && "/objects/" in to ||
                        point == "intent" && to.endsWith("/intent.json") ||
                        point == "receipt" && to.endsWith("/receipt.json")) throw IOException(point)
                }
            }
            lateinit var pending: FallbackPublication
            fallback(receipt, fault).use { ownerSession ->
                assertEquals(point, assertThrows(IOException::class.java) {
                    ownerSession.publish(record, operation, null, { bytes.inputStream() }) {
                        pending = FallbackPublication(receipt, operation, it)
                    }
                }.message)
            }

            val saved = Json.decodeFromString<FallbackPublication>(Json.encodeToString(pending))
            val wrong = saved.copy(receipt = receipt.copy(plan = receipt.plan.copy(handoffId = id())))
            assertThrows(IllegalArgumentException::class.java) { fallback(receipt, recover = wrong) }
            val noRepeat = object : Host by server.disk {
                override fun put(path: String, body: InputStream, append: Boolean) {
                    check("/staging/" !in path)
                    server.disk.put(path, body, append)
                }
            }
            sources[record] = bytes
            repeat(2) {
                fallback(receipt, noRepeat, saved).use {
                    assertEquals(sources.size * 2L, it.sharedRevision())
                    val destination = ByteArrayOutputStream()
                    it.verify(record, destination)
                    assertArrayEquals(bytes, destination.toByteArray())
                }
            }
        }
        val clean = fallback(receipt).finishFallback()
        server.install()
        admin.reactivate(receipt, clean, roster, true, true)
        open().use { gate ->
            assertEquals(sources.size, gate.inventory().books.size)
            for ((record, bytes) in sources) {
                val destination = ByteArrayOutputStream()
                gate.verify(record, destination)
                assertArrayEquals(bytes, destination.toByteArray())
            }
        }
    }
}
