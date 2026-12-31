package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.*
import java.nio.file.Files
import java.util.UUID

class OwnerIsolationTest {
    @get:Rule val temp = TemporaryFolder()
    private fun id() = UUID.randomUUID().toString()
    private val endpoint = Binding("fixture", 22, "owner", "SHA256:pin", "/lib", id())
    private val shelves = ProfileFile(ProfileKind.BOOKSHELVES)
    private val first = JsonArray(listOf(shelfRow(endpoint.libraryId, "First")))
    private val second = Shelves.merge(endpoint.libraryId, first,
        JsonArray(listOf(shelfRow(endpoint.libraryId, "Second"))))

    private inner class Disk : Host {
        private val base = temp.newFolder()
        override val home = "/home"
        override var atomicReplace = true
        val trace = mutableListOf<String>()
        var afterStage: () -> Unit = {}
        var interruptMove: Boolean? = null
        var loseReply = false
        var afterVerification: () -> Unit = {}
        override fun unresolved(dirs: List<String>): List<String> =
            super<Host>.unresolved(dirs).also { afterVerification() }
        fun local(path: String) = base.resolve(path.removePrefix("/"))
        init { local(home).mkdir(); local("/lib").mkdir() }

        private fun access(path: String): File {
            trace.add(path)
            return local(path).also { require(!Files.isSymbolicLink(it.toPath())) }
        }
        override fun stat(path: String) = access(path).takeIf { it.exists() }?.let {
            Entry(1, 448, it.length(), it.isDirectory, it.isFile)
        }
        override fun list(path: String): List<String> {
            check(path != "/lib/profiles")
            return access(path).list()!!.sorted()
        }
        override fun get(path: String) = access(path).inputStream()
        override fun put(path: String, body: InputStream, append: Boolean) {
            FileOutputStream(access(path), append).use { body.copyTo(it) }
            if (path.contains("/.pending-")) afterStage()
        }
        override fun mkdir(path: String) { check(access(path).mkdir()) }
        override fun rename(from: String, to: String) {
            if (to.startsWith("/lib/objects/") && interruptMove == false) throw IOException("before bundle")
            check(access(from).renameTo(access(to)))
            if (to.startsWith("/lib/objects/") && interruptMove == true) throw IOException("after bundle")
            if (loseReply) throw IOException("lost reply")
        }
        override fun remove(path: String, directory: Boolean) = error("No unlink")
        override fun chmod(path: String, mode: Int) = error("No permission changes")
        override fun <T> execute(command: String, request: InputStream, consume: (InputStream) -> T): T =
            error("No exec")
        override fun close() = Unit
        fun open(create: Boolean = true, expected: OwnerIdentity? = null, ack: Boolean = true) =
            RemoteSetup(this, HelperBundle { error("No helper") }, endpoint, TransferQueue())
                .personal(create, ack, expected)
        fun header(field: String, value: String) {
            val file = local("/lib/library.json")
            file.writeBytes(JsonObject(decode(file.readBytes()) + (field to JsonPrimitive(value))).canonical())
        }
    }

    @Test fun scanAndReadingCostIgnoreForeignProfiles() {
        val disk = Disk()
        disk.open().use { owner ->
            val profile = owner.identity.profileId
            val saved = owner.replace(shelves, null, first)
            fun trace(): List<String> {
                disk.trace.clear()
                assertTrue(owner.inventory().books.isEmpty())
                assertEquals(saved, owner.read(shelves))
                return disk.trace.toList()
            }
            val baseline = trace()
            for (count in listOf(1, 100)) {
                repeat(count) {
                    disk.local("/lib/profiles/${id()}").apply { mkdir() }.resolve("bookshelves.json").writeText("broken")
                }
                assertEquals(baseline, trace())
            }
            val other = id()
            disk.header("ownerProfileId", other)
            disk.trace.clear()
            assertThrows(SetupFailure::class.java) { owner.read(shelves) }
            assertThrows(SetupFailure::class.java) { disk.open(false, owner.identity) }
            assertFalse(disk.trace.any { it.contains(other) })
            disk.header("ownerProfileId", profile)
            disk.header("access", "shared")
            assertThrows(SetupFailure::class.java) { owner.replace(shelves, saved, second) }
        }
    }

    @Test fun recordSnapshotExcludesPrivateDataAndNeverAuthorizesPublication() {
        val disk = Disk()
        val content = "test".encodeToByteArray()
        val key = BookGeneration(endpoint.libraryId, content.sha(), kotlin.uuid.Uuid.generateV7().toString())
        val entry = EntryRecord.create(key, content.size.toLong(), "book.epub", "EPUB", buildJsonObject {}, 1)
        val slot = disk.local("/lib/catalog/current")
        val identity = disk.open().use { owner ->
            owner.publish(entry, id(), null, { content.inputStream() }) {}
            val current = CatalogCodec.readRecords(slot.readBytes(), endpoint.libraryId, 2L)
            assertEquals(entry, current.books.getValue(key.bookHash))
            val privateView = current.copy(projected = true, withoutSidecars = emptySet(),
                views = mapOf(key.bookHash to CatalogView(buildJsonObject { put("title", "private") }, true)))
            val stripped = CatalogCodec.encodeRecords(privateView)
            assertFalse(stripped.decodeToString().contains("private"))
            assertFalse(stripped.decodeToString().contains("hidden"))
            assertEquals(Publication.LOCAL_ONLY, owner.publishRecords(current.copy(problems = mapOf("x" to "damage"))))
            owner.identity
        }
        val valid = slot.readBytes()
        val records = CatalogCodec.readRecords(valid, endpoint.libraryId)
        fun fresh(expectScan: Boolean, rebuild: Boolean = false) {
            disk.open(false, identity).use { owner ->
                disk.trace.clear()
                val view = ProfileSync(owner.access) {}.catalog(owner, rebuild)
                assertEquals(entry, view.books.getValue(key.bookHash))
                assertEquals(expectScan, disk.trace.any { it.endsWith("/record.json") })
                assertTrue("/lib/sidecars" in disk.trace)
            }
        }
        fresh(false)
        // Even a correctly checksummed legacy slot must force a records scan.
        val legacy = valid.copyOf(valid.size - 64).decodeToString()
            .replace("\"schema\":4", "\"schema\":3").encodeToByteArray()
        slot.writeBytes(legacy + legacy.sha().encodeToByteArray())
        fresh(true)
        slot.writeBytes(CatalogCodec.encodeRecords(records.copy(revision = 0)))
        fresh(true)
        slot.writeBytes(valid.copyOf(100))
        fresh(true)
        assertEquals(100L, slot.length())
        fresh(true, rebuild = true)
        fresh(false)
        disk.open(false, identity).use { owner ->
            disk.local("/lib/objects/${key.bookHash}.${key.generationId}/record.json").writeText("{")
            assertTrue(owner.inventory().problems.isNotEmpty())
            assertThrows(Exception::class.java) { owner.publish(entry, id(), null, { error("no stage") }) {} }
        }
    }

    @Test fun cacheWriteFailureAfterCommitNeverTurnsIntoUploadFailure() {
        val disk = Disk()
        val body = "original".encodeToByteArray()
        val book = BookGeneration(endpoint.libraryId, body.sha(), kotlin.uuid.Uuid.generateV7().toString())
        val entry = EntryRecord.create(book, body.size.toLong(), "book.epub", "EPUB", buildJsonObject {}, 1)
        val identity = disk.open().use { owner ->
            val slot = disk.local("/lib/catalog/current")
            check(slot.mkdirs()) // A directory where a regular cache file belongs.
            val confirmed = owner.publish(entry, id(), null, { body.inputStream() }) {}
            assertEquals(entry, confirmed.books[book.bookHash])
            assertTrue(slot.isDirectory)
            owner.identity
        }
        disk.open(false, identity).use { owner ->
            assertEquals(entry, ProfileSync(owner.access) {}.catalog(owner).books[book.bookHash])
            assertEquals(entry, owner.inventory().books[book.bookHash])
        }
    }

    @Test fun refreshReusesOnlyCleanSessionRecordsAndStillChecksMetadata() {
        val disk = Disk()
        val identity = disk.open().use { owner ->
            val queue = ProfileSync(owner.access) {}
            fun record(i: Int): EntryRecord {
                val content = "book$i".encodeToByteArray()
                val key = BookGeneration(endpoint.libraryId, content.sha(), kotlin.uuid.Uuid.generateV7().toString())
                val entry = EntryRecord.create(key, content.size.toLong(), "book$i.epub", "EPUB", buildJsonObject {}, 1)
                owner.publish(entry, id(), null, { content.inputStream() }) {}
                return entry
            }
            val book = record(1).scope
            val cold = queue.catalog(owner)
            assertEquals(setOf(book.bookHash), cold.books.keys)
            disk.trace.clear()
            assertEquals(cold.books, queue.catalog(owner).books)
            assertFalse(disk.trace.any { it.endsWith("/record.json") })
            assertTrue("/lib/sidecars" in disk.trace)
            disk.trace.clear()
            assertEquals(cold.books, queue.catalog(owner, rebuild = true).books)
            assertTrue(disk.trace.any { it.endsWith("/record.json") })
            val other = record(2)
            val refreshed = queue.catalog(owner)
            assertEquals(cold.revision + 2, refreshed.revision)
            assertEquals(other, refreshed.books[other.scope.bookHash])
            val file = ProfileFile(ProfileKind.METADATA, book)
            val row = JsonArray(listOf(titleRow(book, "Peer edit")))
            owner.replace(file, null, row)
            val edited = queue.catalog(owner)
            assertEquals(refreshed.revision, edited.revision)
            assertEquals("Peer edit", edited.views.getValue(book.bookHash).metadata.text("title"))
            disk.local("/lib/sidecars/${file.relativePath()}").writeText("{")
            assertTrue(book.bookHash in queue.catalog(owner).problems)
            disk.local("/lib/revision").writeBytes(ByteArray(3))
            assertThrows(SetupFailure::class.java) { queue.catalog(owner) }
            disk.local("/lib/revision").writeBytes(ByteArray(4))
            owner.identity
        }
        disk.open(false, identity).use { owner ->
            disk.trace.clear()
            val queue = ProfileSync(owner.access) {}
            assertEquals(2, queue.catalog(owner).books.size)
            assertTrue(disk.trace.any { it.endsWith("/record.json") })
            disk.local("/lib/revision").writeBytes(ByteArray(2))
            assertThrows(SetupFailure::class.java) { queue.catalog(owner) }
        }
    }

    @Test fun replaceFencesDamageStaleWritersAndLostReplies() {
        val disk = Disk()
        disk.open().use { owner ->
            val original = owner.replace(shelves, null, first)
            disk.atomicReplace = false
            assertThrows(SetupFailure::class.java) { owner.replace(shelves, original, second) }
            disk.atomicReplace = true
            assertThrows(SetupFailure::class.java) { owner.replace(shelves, null, second) }
            assertThrows(SetupFailure::class.java) { owner.replace(shelves, original.copy(digest = "0".repeat(64)), second) }
            assertThrows(SetupFailure::class.java) {
                owner.replace(shelves, original.copy(payload = emptyPayload), second)
            }
            assertEquals(original, owner.read(shelves))
            disk.loseReply = true
            assertThrows(IOException::class.java) { owner.replace(shelves, original, second) }
            disk.loseReply = false
            val saved = requireNotNull(owner.read(shelves))
            assertEquals(2L, saved.revision)
            assertEquals(second, saved.payload)
            assertThrows(SetupFailure::class.java) { owner.replace(shelves, original, first) }
            val file = disk.local(owner.identity.directory + "/bookshelves.json")
            file.writeText("{")
            assertThrows(IllegalArgumentException::class.java) { owner.replace(shelves, saved, first) }
            assertEquals("{", file.readText())
        }
    }

    @Test fun interruptedSealAndLostHeadReplyAreReconciledWithoutOverwritingDamage() {
        val disk = Disk()
        disk.open().use { owner ->
            val body = "Some content".encodeToByteArray()
            val book = BookGeneration(endpoint.libraryId, body.sha(), kotlin.uuid.Uuid.generateV7().toString())
            val record = EntryRecord.create(book, body.size.toLong(), "book.epub", "EPUB", buildJsonObject {}, 1)
            owner.publish(record, id(), null, { body.inputStream() }) {}
            val file = ProfileFile(ProfileKind.NOTES, book)
            val head = disk.local(owner.identity.directory + "/" + file.relativePath())
            val queue = ProfileSync(owner.access) {}
            val first = noteVersion(book, "First")
            queue.enqueue(file, first)
            assertNull(queue.sync(owner).single().warning)
            val original = head.readBytes()
            val initial = requireNotNull(owner.read(file))
            assertFalse("sealed" in decode(original))
            assertThrows(IllegalArgumentException::class.java) { owner.replace(file, initial, emptyPayload) }
            assertThrows(IllegalArgumentException::class.java) {
                owner.replace(file, initial, JsonArray(listOf(first, first)))
            }
            assertThrows(IllegalArgumentException::class.java) { owner.replace(file, initial, initial.payload) }

            // The chunk reaches its final name, but the old head is still authoritative.
            val second = noteVersion(book, "A".repeat(17000), first)
            queue.enqueue(file, second)
            disk.loseReply = true
            assertNotNull(queue.sync(owner).single().warning)
            disk.loseReply = false
            assertEquals(initial, owner.read(file))
            assertArrayEquals(original, head.readBytes())
            val chunk = head.parentFile.listFiles()!!.single { it.name.startsWith("notes-") }
            val expected = chunk.readBytes()
            chunk.writeText("Damaged")
            assertNotNull(queue.sync(owner).single().warning)
            assertEquals("Damaged", chunk.readText())
            assertArrayEquals(original, head.readBytes())
            chunk.writeBytes(expected)
            var stages = 0
            disk.afterStage = { stages++ }
            assertNull(queue.sync(owner).single().warning)
            assertEquals(1, stages)
            val committed = requireNotNull(owner.read(file))
            assertEquals(2L, committed.revision)
            assertEquals(queue.local(file), committed.payload)
            assertEquals("STALE", assertThrows(SetupFailure::class.java) {
                owner.replace(file, initial, committed.payload)
            }.reason)
            val sealedHead = head.readBytes()
            assertTrue(sealedHead.size < 2048)

            val third = noteVersion(book, "Latest", second)
            queue.enqueue(file, third)
            chunk.writeBytes(expected.copyOf().also { it[1] = 0 })
            assertNotNull(queue.sync(owner).single().warning)
            assertEquals(listOf(file), queue.pending())
            assertEquals("Latest", queue.reading(book).notes.values.single().combined())
            assertArrayEquals(sealedHead, head.readBytes())
            assertThrows(IllegalArgumentException::class.java) { owner.replace(file, committed, queue.local(file)) }
            chunk.writeBytes(expected)
            // The head rename commits, then the reply is lost. The retry only reads.
            disk.loseReply = true
            assertNotNull(queue.sync(owner).single().warning)
            disk.loseReply = false
            assertEquals(3L, owner.read(file)!!.revision)
            assertNull(queue.sync(owner).single().warning)
            assertTrue(queue.pending().isEmpty())
            assertEquals(2, stages)
            assertArrayEquals(expected, chunk.readBytes())
            assertEquals(2L, owner.sharedRevision())
        }
    }

    @Test fun interruptedStageCannotOverwriteCommittedData() {
        val disk = Disk()
        disk.open().use { owner ->
            val saved = owner.replace(shelves, null, first)
            disk.afterStage = { disk.header("access", "shared") }
            assertThrows(SetupFailure::class.java) { owner.replace(shelves, saved, second) }
            val dir = disk.local(owner.identity.directory)
            assertTrue(dir.list()!!.any { it.startsWith(".pending-") })
            assertEquals(saved, shelves.decode(endpoint.libraryId, owner.identity.profileId,
                dir.resolve("bookshelves.json").readBytes()))
        }
    }

    @Test fun handoffDuringUploadStopsBeforeIntent() {
        val disk = Disk()
        disk.open().use { owner ->
            val content = "book".encodeToByteArray()
            val book = BookGeneration(endpoint.libraryId, content.sha(), kotlin.uuid.Uuid.generateV7().toString())
            val entry = EntryRecord.create(book, content.size.toLong(), "book.epub", "EPUB", buildJsonObject {}, 1)
            val operation = id()
            disk.afterVerification = { disk.header("access", "shared") }
            assertThrows(SetupFailure::class.java) {
                owner.publish(entry, operation, null, { content.inputStream() }) {}
            }
            assertFalse(disk.local("/lib/operations/$operation/intent.json").exists())
            assertTrue(disk.local("/lib/objects").list()!!.isEmpty())
            assertEquals(0L, disk.local("/lib/revision").length())
            assertArrayEquals(content, disk.local("/lib/staging/$operation/content").readBytes())
        }
    }

    @Test fun reconnectRequiresOriginalCheckpointOnBothSidesOfTheBundleMove() {
        for (after in listOf(false, true)) {
            val disk = Disk()
            val bytes = "test book".encodeToByteArray()
            val key = BookGeneration(endpoint.libraryId, bytes.sha(), kotlin.uuid.Uuid.generateV7().toString())
            val record = EntryRecord.create(key, bytes.size.toLong(), "test.epub", "EPUB", buildJsonObject {}, 1)
            val op = id()
            val queue = TransferQueue()
            fun session() = RemoteSetup(disk, HelperBundle { error("No helper") }, endpoint, queue)
            val start = session()
            val plan = start.planOwner(false)
            assertTrue(plan.warning && plan.createsLibrary)
            assertThrows(SetupFailure::class.java) { start.openPersonal(plan, false) }
            val writer = start.openPersonal(plan, true)
            val saved = writer.state
            assertNotNull(saved.profileKey)
            queue.enqueue(Pending(endpoint.libraryId, key.bookHash, key.generationId, "local", Work.UPLOAD, op))
            queue.start(endpoint.libraryId)
            var checkpoint: JsonObject? = null
            disk.interruptMove = after
            assertThrows(IOException::class.java) {
                writer.publish(record, op, null, { bytes.inputStream() }) { checkpoint = it }
            }
            writer.close()
            queue.finish(op, false)
            disk.interruptMove = null
            assertEquals(1L, disk.local("/lib/revision").length())
            session().use { setup ->
                val retry = setup.planOwner(false, saved)
                assertThrows(SetupFailure::class.java) { setup.openPersonal(retry, true) }
                assertThrows(IllegalArgumentException::class.java) {
                    setup.openPersonal(retry, true, mapOf(id() to checkNotNull(checkpoint)))
                }
                setup.openPersonal(retry, true, mapOf(op to checkNotNull(checkpoint))).use { resumed ->
                    assertEquals(saved, resumed.state)
                    assertEquals(2L, resumed.cleanRevision())
                    assertEquals(record, resumed.discover().inventory.books[key.bookHash])
                    val out = ByteArrayOutputStream()
                    resumed.verify(record, out)
                    assertArrayEquals(bytes, out.toByteArray())
                }
            }
        }
    }

    @Test fun neitherOwnerRouteAdoptsMalformedHeadersOrChangedIdentities() {
        val disk = Disk()
        val saved = disk.open().use { it.state }
        val header = disk.local("/lib/library.json")
        val before = decode(header.readBytes())
        fun snapshot() = disk.local("/").walk().associate {
            it.relativeTo(disk.local("/")).path to if (it.isFile) it.readBytes().sha() else null
        }
        for (change in listOf(
            before - "layout",
            before + ("layout" to JsonPrimitive("bundle2")),
            before + ("encoding" to JsonPrimitive(2)),
            before + ("libraryId" to JsonPrimitive(id())),
            before + ("ownerProfileId" to JsonPrimitive(id()))
        )) {
            header.writeBytes(JsonObject(change).canonical())
            val expected = snapshot()
            for (offer in listOf(false, true)) {
                // Disk refuses all exec calls, so even architecture discovery would fail this test.
                RemoteSetup(disk, HelperBundle { error("No asset access") }, endpoint, TransferQueue()).use {
                    assertThrows(SetupFailure::class.java) { it.planOwner(offer, saved) }
                }
                assertEquals(expected, snapshot())
            }
        }
    }

    @Test fun initializationAndStaleConnectionsFailClosed() {
        val disk = Disk()
        assertThrows(SetupFailure::class.java) { disk.open(ack = false) }
        assertThrows(SetupFailure::class.java) { disk.open(false) }
        assertTrue(disk.local("/lib").list()!!.isEmpty())
        disk.open().use { owner ->
            val header = disk.local("/lib/library.json").readBytes()
            assertThrows(SetupFailure::class.java) { disk.open() }
            assertArrayEquals(header, disk.local("/lib/library.json").readBytes())
            disk.local("/lib/revision").writeText("x")
            assertThrows(SetupFailure::class.java) { owner.replace(shelves, null, first) }
            disk.local("/lib/revision").writeText("")
            val dir = disk.local(owner.identity.directory)
            val target = disk.local("/home/foreign")
            check(dir.renameTo(target))
            Files.createSymbolicLink(dir.toPath(), target.toPath())
            assertThrows(IllegalArgumentException::class.java) { owner.replace(shelves, null, first) }
            assertFalse(target.resolve("bookshelves.json").exists())
        }
    }
}
