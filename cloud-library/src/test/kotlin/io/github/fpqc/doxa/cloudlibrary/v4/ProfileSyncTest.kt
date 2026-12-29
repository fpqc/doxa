package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.UUID
import kotlin.uuid.Uuid

private fun device() = UUID.randomUUID().toString()
private fun uuid7() = Uuid.generateV7().toString()
private val now = EventClock(1700000000000, 0)

internal fun shelfRow(library: String, name: String) =
    requireNotNull(Shelves.draft(library, device(), 1, now, uuid7(), Shelves.Create(name, 1)))

internal fun progressRow(key: BookGeneration, installation: String = device(), seq: Long = 1, page: Int = 42) =
    buildJsonObject {
        put("schema", 3)
        put("libraryId", key.libraryId)
        put("bookHash", key.bookHash)
        put("generationId", key.generationId)
        put("deviceId", installation)
        put("sequence", seq)
        put("updatedAtMillis", now.deviceTime + seq)
        put("format", "EPUB")
        putJsonObject("locator") { put("page", page) }
    }

internal fun fact(key: BookGeneration, kind: String, payload: JsonObject, id: String = uuid7()): JsonObject {
    val event = requireNotNull(EventWriter(key, device(), true).draft(now, 1, kind, uuid7(), null, payload, id))
    return decode(event.row()).getValue("event").jsonObject
}

internal fun titleRow(key: BookGeneration, title: String) = fact(key, "metadata", buildJsonObject {
    put("origin", "user")
    putJsonObject("fields") { put("title", title) }
})

class ProfileSyncTest {
    private val binding = Binding("fixture", 22, "user", "SHA256:pin", "/books", device())
    private val owner = OwnerIdentity(binding, device())
    private val scope = ProfileAccess(owner, "manager", device(), "1-2", isOwner = true)
    private val book = BookGeneration(binding.libraryId, "1".repeat(64), uuid7())
    private val shelves = ProfileFile(ProfileKind.BOOKSHELVES)
    private val progress = ProfileFile(ProfileKind.PROGRESS, book)
    private val metadata = ProfileFile(ProfileKind.METADATA, book)
    private val visibility = ProfileFile(ProfileKind.VISIBILITY, book)
    private val saved = mutableMapOf<ProfileFile, ProfileCheckpoint>()
    private fun restart() = ProfileSync(scope, saved.values.toList()) { saved[it.file] = it }

    private inner class Store(override val access: ProfileAccess = scope) : ProfileStore {
        val data = mutableMapOf<ProfileFile, ProfileValue>()
        var writes = 0
        var reads = 0
        var before: (() -> Unit)? = null
        var loseReply = false
        var revision = 2L
        override fun sharedRevision() = revision
        override fun scanShared() = Inventory(binding.libraryId, 2, mapOf(book.bookHash to
            EntryRecord.create(book, 1, "a.epub", "EPUB", buildJsonObject { put("title", "Base") }, 1)),
            emptyMap(), emptySet(), 1L, if (metadata in data) emptySet() else setOf(book.bookHash))

        override fun read(file: ProfileFile): ProfileValue? {
            reads++
            return data[file]
        }

        override fun replace(file: ProfileFile, expected: ProfileValue?, payload: JsonElement): ProfileValue {
            val bytes = file.encode(binding.libraryId, owner.profileId, (expected?.revision ?: 0) + 1, payload)
            val result = file.decode(binding.libraryId, owner.profileId, bytes)
            file.validate(binding.libraryId, result, expected)
            before?.invoke()
            if (data[file] != expected) throw SetupFailure("STALE")
            data[file] = result
            writes++
            if (loseReply) throw IOException()
            return result
        }
    }

    @Test fun offlineDevicesConvergeDespiteRaceLostReceiptAndRestart() {
        val cloud = Store()
        val a = restart()
        val b = ProfileSync(scope) {}
        val c = ProfileSync(scope) {}
        for ((i, client) in listOf(a, b, c).withIndex())
            client.enqueue(shelves, shelfRow(binding.libraryId, "Shelf $i"))
        cloud.before = {
            cloud.before = null
            assertNull(b.sync(cloud).single().warning)
        }
        assertNull(a.sync(cloud).single().warning)
        cloud.loseReply = true
        assertNotNull(c.sync(cloud).single().warning)
        cloud.loseReply = false
        assertNull(c.sync(cloud).single().warning)
        assertEquals(3, cloud.writes)
        for (client in listOf(restart(), b, c)) {
            assertNull(client.sync(cloud, listOf(shelves)).single().warning)
            assertEquals(c.shelves(emptySet()), client.shelves(emptySet()))
            assertEquals(3, client.local(shelves).size)
            assertTrue(client.pending().isEmpty())
        }
        assertEquals(3, cloud.writes)
    }

    @Test fun scopeCheckedBeforeIoAndSaveRequiredBeforeDelivery() {
        val q = restart()
        q.enqueue(shelves, shelfRow(binding.libraryId, "Private"))
        val restored = Json.decodeFromString<ProfileCheckpoint>(q.export(shelves).decodeToString())
        assertEquals(saved.getValue(shelves), restored)
        for (wrong in listOf(scope.copy(grantId = device()), scope.copy(owner = owner.copy(profileId = device())),
            scope.copy(owner = owner.copy(binding = binding.copy(libraryId = device()))),
            scope.copy(role = "guest", isOwner = false), scope.copy(isOwner = false),
            scope.copy(role = "friend", isOwner = false), scope.copy(accessRevision = 2),
            scope.copy(grantId = null, rootId = null), scope.copy(rootId = "2-3"))) {
            val cloud = Store(wrong)
            assertThrows(IllegalArgumentException::class.java) { restart().sync(cloud) }
            assertEquals(0, cloud.reads)
            assertThrows(IllegalArgumentException::class.java) { ProfileSync(wrong, listOf(restored)) {} }
        }
        assertThrows(IllegalArgumentException::class.java) { scope.copy(role = "admin") }
        assertThrows(IllegalArgumentException::class.java) {
            scope.copy(role = "guest", grantId = null, rootId = null)
        }
        val failed = ProfileSync(scope) { throw IOException() }
        assertThrows(IOException::class.java) { failed.enqueue(shelves, shelfRow(binding.libraryId, "Unsaved")) }
        assertTrue(failed.pending().isEmpty())
        assertEquals(listOf(shelves), restart().pending())
    }

    @Test fun guestCachesRemainLocalAcrossRestartAndRoleChanges() {
        val guest = scope.copy(role = "guest", isOwner = false)
        val q = ProfileSync(guest) { saved[it.file] = it }
        val cloud = Store(guest)
        val notes = ProfileFile(ProfileKind.NOTES, book)
        q.enqueue(progress, progressRow(book))
        q.enqueue(shelves, shelfRow(binding.libraryId, "Local shelf"))
        q.enqueue(visibility, fact(book, "visibility", buildJsonObject { put("hidden", true) }))
        val version = uuid7()
        q.enqueue(notes, fact(book, "note", buildJsonObject {
            put("versionId", version)
            put("text", "Private")
            putJsonArray("supersedes") {}
        }, version))
        assertTrue(q.pending().isEmpty())
        val restored = saved.keys.map { Json.decodeFromString<ProfileCheckpoint>(q.export(it).decodeToString()) }
        assertTrue(restored.all { it.lastGood == null && it.pending.isEmpty() && it.localOnly.isNotEmpty() })
        val restart = ProfileSync(guest, restored) {}
        assertEquals("Local shelf", restart.shelves(emptySet()).single().name)
        assertEquals(true, restart.reading(book).hidden)
        assertEquals("Private", restart.reading(book).notes.values.single().combined())
        assertEquals(q.local(progress), restart.local(progress))
        assertTrue(restart.sync(cloud, saved.keys).isEmpty())
        assertEquals(0, cloud.reads)
        assertEquals(0, cloud.writes)
        val row = restored.first()
        assertThrows(IllegalArgumentException::class.java) {
            ProfileSync(guest, listOf(row.copy(pending = row.localOnly))) {}
        }
        assertThrows(IllegalArgumentException::class.java) { ProfileSync(scope, restored) {} }
        assertThrows(IllegalArgumentException::class.java) { ProfileSync(guest.copy(grantId = device()), restored) {} }
    }

    @Test fun permissionsApplyBeforeDeliveryOrOutboxRestore() {
        val ownerQueue = restart()
        val cloud = Store()
        ownerQueue.enqueue(metadata, titleRow(book, "Edited"))
        val intent = saved.getValue(metadata)
        assertNull(ownerQueue.sync(cloud).single().warning)
        for (role in listOf("manager", "friend", "guest")) {
            val access = scope.copy(role = role, isOwner = false)
            val store = Store(access)
            store.data[metadata] = cloud.data.getValue(metadata)
            val q = ProfileSync(access) {}
            assertEquals("Edited", q.catalog(store).views.getValue(book.bookHash).metadata.text("title"))
            assertEquals(1, store.reads)
            assertEquals(0, store.writes)
            if (role == "guest" || role == "friend") {
                assertThrows(SetupFailure::class.java) { q.enqueue(metadata, titleRow(book, "No")) }
                assertThrows(IllegalArgumentException::class.java) {
                    ProfileSync(access, listOf(intent.copy(access = access))) {}
                }
            } else {
                q.enqueue(metadata, titleRow(book, "Updated"))
                assertNull(q.sync(store).single().warning)
                assertEquals(1, store.writes)
            }
            q.enqueue(progress, progressRow(book))
            q.sync(store, listOf(progress))
            assertEquals(role != "guest", progress in store.data)
            assertTrue(q.pending().isEmpty())
        }
    }

    @Test fun damageRollbackAndContentionKeepLastGoodAndPendingIndependent() {
        val q = restart()
        val cloud = Store()
        val a = shelfRow(binding.libraryId, "First")
        q.enqueue(shelves, a)
        assertNull(q.sync(cloud).single().warning)
        val old = cloud.data.getValue(shelves)
        q.enqueue(shelves, shelfRow(binding.libraryId, "Second"))
        assertNull(q.sync(cloud).single().warning)
        val last = cloud.data.getValue(shelves)
        q.enqueue(shelves, shelfRow(binding.libraryId, "Local"))
        for (bad in listOf(null, old, old.copy(revision = last.revision + 1), last.copy(digest = "0".repeat(64)))) {
            if (bad == null) cloud.data.remove(shelves) else cloud.data[shelves] = bad
            assertNotNull(q.sync(cloud).single().warning)
            assertEquals(3, q.shelves(emptySet()).size)
            assertEquals(listOf(shelves), restart().pending())
            assertEquals(2, cloud.writes)
        }
        cloud.data[shelves] = last
        val phone = device()
        q.enqueue(progress, progressRow(book, phone))
        var attempts = 0
        cloud.before = {
            if (attempts++ < 3) throw SetupFailure("STALE")
        }
        val results = q.sync(cloud)
        assertTrue(results.first().warning!!.contains("Another device"))
        assertNull(results.last().warning)
        assertEquals(4, attempts)
        q.enqueue(progress, progressRow(book, phone, 2))
        assertEquals(listOf(shelves), q.pending())
        assertNull(restart().sync(cloud).single().warning)
        assertEquals(3, cloud.data.getValue(shelves).revision)
    }

    @Test fun missingNotePredecessorWaitsLocallyWhileProgressContinues() {
        val notes = ProfileFile(ProfileKind.NOTES, book)
        val q = restart()
        val cloud = Store()
        val item = uuid7()
        val writer = EventWriter(book, device(), true)
        fun version(seq: Long, key: String, parent: String?): JsonObject {
            val payload = buildJsonObject {
                put("versionId", key)
                put("text", "edit $seq")
                putJsonArray("supersedes") { if (parent != null) add(parent) }
            }
            return decode(writer.draft(now, seq, "note", item, now.deviceTime, payload, key)!!.row())
                .getValue("event").jsonObject
        }
        val parent = uuid7()
        q.enqueue(notes, version(2, uuid7(), parent))
        q.enqueue(progress, progressRow(book))
        val results = q.sync(cloud)
        assertNotNull(results.first().warning)
        assertNull(results.last().warning)
        assertNull(cloud.data[notes])
        val resumed = restart()
        resumed.enqueue(notes, version(1, parent, null))
        assertNull(resumed.sync(cloud).single().warning)
        assertEquals("edit 2", resumed.reading(book).notes.getValue(item).combined())
        assertEquals(1L, cloud.data.getValue(progress).revision)
    }

    @Test fun mergedOverflowRetainsLocalExportAndNeverPrunesTheRemote() {
        val q = restart()
        val peer = ProfileSync(scope) {}
        val cloud = Store()
        fun bigSlot() = JsonObject(progressRow(book) + ("locator" to buildJsonObject { put("text", "a".repeat(15000)) }))
        repeat(9) {
            q.enqueue(progress, bigSlot())
            peer.enqueue(progress, bigSlot())
        }
        assertNull(peer.sync(cloud).single().warning)
        val before = cloud.data.getValue(progress)
        val result = q.sync(cloud).single()
        assertTrue(result.warning.orEmpty().contains("Export"))
        assertEquals(before, cloud.data.getValue(progress))
        assertEquals(9, Json.decodeFromString<ProfileCheckpoint>(restart().export(progress).decodeToString()).pending.size)
    }

    @Test fun catalogReadsOnlySharedMetadataAndPreservesLastGoodOnDamage() {
        val q = restart()
        val cloud = Store()
        q.enqueue(metadata, titleRow(book, "Edited"))
        q.enqueue(visibility, fact(book, "visibility", buildJsonObject { put("hidden", true) }))
        fun view() = q.catalog(cloud).views.getValue(book.bookHash)
        assertEquals("Base", view().metadata.text("title"))
        assertEquals(0, cloud.reads)
        assertTrue(q.sync(cloud).all { it.warning == null })
        assertEquals(true, q.reading(book).hidden)
        val before = cloud.reads
        val edited = view()
        assertEquals(1, cloud.reads - before)
        assertEquals("Edited", edited.metadata.text("title"))
        assertFalse(edited.hidden)
        cloud.data.remove(metadata)
        assertTrue(book.bookHash in q.catalog(cloud).problems)
        assertEquals(edited, view())
        cloud.revision = 4
        assertThrows(IllegalStateException::class.java) { q.catalog(cloud) }
    }
}
