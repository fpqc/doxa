package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.UUID
import kotlin.uuid.Uuid

class ProfileReaderTest {
    private fun random() = UUID.randomUUID().toString()
    private fun item() = Uuid.generateV7().toString()
    private val binding = Binding("fixture", 22, "user", "SHA256:pin", "/books", random())
    private val owner = OwnerIdentity(binding, random())
    private val access = ProfileAccess(owner, "manager", random(), "1-2", isOwner = true)
    private val book = BookGeneration(binding.libraryId, "a".repeat(64), item())
    private val device = random()
    private val writer = EventWriter(book, device, true)
    private val clock = EventClock(1700000000000, 0)

    @Test fun fileLookupSurvivesSkippedPermissionsButStaysInsideOneReaderGrant() {
        val reader = access.copy(isOwner = false, accessRevision = 4)
        val earlier = reader.copy(accessRevision = 2)
        val history = ProfileReader(Memory(reader)).previousBookKeys(null)
        assertEquals("manager", history[ProfileReader.key(earlier)])
        assertEquals("friend", history[ProfileReader.key(earlier.copy(role = "friend"))])
        assertFalse(ProfileReader.key(reader) in history)
        assertFalse(ProfileReader.key(earlier.copy(grantId = random())) in history)
        assertFalse(ProfileReader.key(earlier.copy(rootId = "3-4")) in history)
        assertFalse(ProfileReader.key(earlier.copy(owner = OwnerIdentity(binding, random()))) in history)
        assertTrue(ProfileReader(Memory()).previousBookKeys(null).isEmpty())
        val later = ProfileReader(Memory(reader.copy(accessRevision = 9_007_199_254_740_991L)))
        assertEquals(8 * libraryRoles.size, later.previousBookKeys(null).size)
        assertEquals("manager", later.previousBookKeys(2)[ProfileReader.key(earlier)])
    }

    private inner class Memory(override val access: ProfileAccess = this@ProfileReaderTest.access) : ProfileStore {
        val rows = mutableMapOf<ProfileFile, ProfileValue>()
        val writes = mutableListOf<ProfileKind>()
        val reads = mutableListOf<ProfileKind>()
        var retired: BookGeneration? = null
        var lose: ProfileKind? = null
        var disconnected = false
        var unavailable: ProfileKind? = null
        override fun read(file: ProfileFile): ProfileValue? {
            reads += file.kind
            if (disconnected) throw CloudConnectionLost()
            if (file.kind == unavailable) throw IOException()
            return rows[file]
        }
        override fun replace(file: ProfileFile, expected: ProfileValue?, payload: JsonElement): ProfileValue {
            check(rows[file] == expected)
            val data = file.encode(binding.libraryId, owner.profileId, (expected?.revision ?: 0) + 1, payload)
            val next = file.decode(binding.libraryId, owner.profileId, data)
            file.validate(binding.libraryId, next, expected)
            check(file.newMemberships(binding.libraryId, expected, next).none { it == retired })
            rows[file] = next
            writes += file.kind
            if (file.kind == lose) throw IOException()
            return next
        }
        override fun sharedRevision() = 2L
        override fun scanShared() = Inventory(binding.libraryId, 2, mapOf(book.bookHash to
            EntryRecord.create(book, 1, "a.epub", "EPUB", buildJsonObject { put("title", "Base") }, 1)),
            emptyMap(), emptySet(), 1L, if (ProfileFile(ProfileKind.METADATA, book) in rows)
                emptySet() else setOf(book.bookHash))
    }

    @Test fun ownerRestartsAfterLostReplyAndDoesNotPublishReadingDataToTheCatalog() {
        val cloud = Memory()
        val client = ProfileReader(cloud)
        assertTrue(client.catalog().views.isEmpty())
        val first = client.book(book)
        first.pull()
        val title = LibraryEvent.mint(titleRow(book, "Edited"))
        val hidden = LibraryEvent.mint(fact(book, "visibility", buildJsonObject { put("hidden", true) }))
        first.queue(listOf(title, hidden))
        first.queuePosition(progressRow(book, device))
        val disk = first.checkpoint()
        cloud.lose = ProfileKind.VISIBILITY
        first.deliver()
        assertNotNull(first.warning)
        assertTrue(first.hasPending)
        assertEquals(3, cloud.writes.size)
        cloud.lose = null
        val restored = ProfileReader(cloud).book(book, disk)
        restored.pull()
        assertFalse(restored.hasPending)
        assertNull(restored.warning)
        assertEquals(setOf(hidden, title), restored.history().facts)
        assertEquals(1, restored.positions().size)
        assertEquals(3, cloud.writes.size)
        val catalog = client.catalog()
        assertFalse(book.bookHash in catalog.withoutSidecars)
        val view = catalog.views.getValue(book.bookHash)
        assertEquals("Edited", view.metadata.text("title"))
        assertFalse(view.hidden)
        cloud.rows.remove(ProfileFile(ProfileKind.METADATA, book))
        val damaged = client.catalog()
        assertTrue(book.bookHash in damaged.problems)
        assertEquals(view, damaged.views.getValue(book.bookHash))
        assertFalse(book.bookHash in damaged.withoutSidecars)
    }

    @Test fun sparsePdfEditsAndDeleteStayWithInkAndPositionOnlyChangesLeaveNotesAlone() {
        val cloud = Memory()
        val reader = ProfileReader(cloud)
        val first = reader.book(book)
        val ink = writer.draft(clock, 1, "annotation", item(), null, buildJsonObject {
            put("action", "create")
            putJsonObject("fields") {
                put("kind", "INK")
                putJsonObject("locator") { put("pageIndex", 4) }
            }
        })!!
        val bookmark = writer.draft(clock, 2, "bookmark", item(), null, buildJsonObject {
            put("action", "create")
            putJsonObject("fields") { putJsonObject("locator") { put("pageIndex", 5) } }
        })!!
        first.queue(listOf(ink, bookmark))
        first.deliver()
        assertNull(first.warning)
        val snapshot = reader.book(book, first.checkpoint())
        snapshot.pull()
        val edit = writer.draft(clock.copy(deviceTime = clock.deviceTime + 1), 3,
            "annotation", ink.item, ink.created, buildJsonObject {
                put("action", "edit")
                putJsonObject("fields") { put("color", 42) }
            })!!
        snapshot.queue(listOf(edit))
        snapshot.deliver()
        assertNull(snapshot.warning)
        assertEquals(ProfileKind.INK, cloud.writes.last())
        val known = snapshot.history().project().items.getValue(ink.item)
        snapshot.queue(listOf(writer.delete(clock.copy(deviceTime = clock.deviceTime + 2), 4, known)!!))
        snapshot.deliver()
        assertTrue(snapshot.history().project().items.getValue(ink.item).deleted)
        val untouched = cloud.rows.toMap()
        cloud.unavailable = ProfileKind.NOTES
        snapshot.pull()
        assertFalse(snapshot.annotationsAvailable)
        snapshot.queuePosition(progressRow(book, device, page = 33))
        snapshot.deliver()
        assertEquals(ProfileKind.PROGRESS, cloud.writes.last())
        assertEquals(1, cloud.writes.count { it == ProfileKind.NOTES })
        assertEquals(3, cloud.writes.count { it == ProfileKind.INK })
        for ((file, value) in untouched) assertEquals(value, cloud.rows[file])
    }

    @Test fun disconnectStopsTheSessionAndKeepsUnsentProgress() {
        val cloud = Memory()
        val handle = ProfileReader(cloud).book(book)
        handle.queuePosition(progressRow(book, device))
        cloud.disconnected = true
        assertThrows(CloudConnectionLost::class.java) { handle.pull() }
        assertEquals(1, cloud.reads.size)
        assertTrue(handle.hasPending)
        cloud.disconnected = false
        handle.pull()
        assertFalse(handle.hasPending)
        assertEquals(listOf(ProfileKind.PROGRESS), cloud.writes)
    }

    @Test fun explicitPullRechecksMissingNotesBeforeSendingPendingEdits() {
        val cloud = Memory()
        val handle = ProfileReader(cloud).book(book)
        fun bookmark(page: Int) = writer.draft(clock, page.toLong(), "bookmark", item(), null, buildJsonObject {
            put("action", "create")
            putJsonObject("fields") { putJsonObject("locator") { put("pageIndex", page) } }
        })!!
        val first = bookmark(1)
        val second = bookmark(2)
        val file = ProfileFile(ProfileKind.NOTES, book)
        handle.queue(listOf(first))
        handle.deliver()
        val original = cloud.rows.getValue(file)
        cloud.rows.remove(file)
        handle.pull()
        assertFalse(handle.annotationsAvailable)
        handle.queue(listOf(second))
        handle.queuePosition(progressRow(book, device))
        cloud.reads.clear()
        handle.deliver()
        assertEquals(listOf(ProfileKind.PROGRESS), cloud.reads)
        handle.pull()
        assertTrue(handle.hasPending)
        assertNotNull(handle.warning)
        assertFalse(file in cloud.rows)
        assertEquals(setOf(first, second), handle.history().facts)

        cloud.rows[file] = original
        handle.pull()
        assertNull(handle.warning)
        assertTrue(handle.annotationsAvailable)
        assertFalse(handle.hasPending)
        assertEquals(2, cloud.writes.count { it == ProfileKind.NOTES })
        val peer = ProfileReader(cloud).book(book)
        peer.pull()
        assertEquals(setOf(first, second), peer.history().facts)
    }

    @Test fun shelfRetryAfterLostReplyAcceptsPeerRenameWithoutReplayingCreation() {
        val cloud = Memory()
        val reader = ProfileReader(cloud)
        val handle = reader.shelves()
        val live = setOf(book)
        val shelf = ProfileShelf(item(), "Before", 1L, live)
        handle.queue(device, clock, live, emptyList(), listOf(shelf), emptySet())
        cloud.lose = ProfileKind.BOOKSHELVES
        handle.sync()
        assertNotNull(handle.warning)
        cloud.lose = null

        val peer = reader.shelves()
        peer.sync()
        val renamed = shelf.copy(name = "After")
        peer.queue(random(), clock.copy(deviceTime = clock.deviceTime + 1), live,
            peer.view(live), listOf(renamed), emptySet())
        peer.sync()
        assertNull(peer.warning)
        handle.sync()
        assertNull(handle.warning)
        assertEquals(listOf(renamed), handle.view(live))
        assertEquals(2, cloud.writes.size)
    }

    @Test fun outboxRejectsAChangedAccessBindingOrGenerationBeforeAnyRemoteRead() {
        val state = ProfileReader(Memory()).book(book)
        state.queuePosition(progressRow(book, device))
        val saved = state.checkpoint()
        for (changed in listOf(access.copy(grantId = random()), access.copy(role = "friend", isOwner = false), access.copy(accessRevision = 2),
            access.copy(owner = owner.copy(profileId = random())), access.copy(rootId = "1-3"))) {
            val cloud = Memory(changed)
            assertThrows(IllegalArgumentException::class.java) { ProfileReader(cloud).book(book, saved) }
            assertTrue(cloud.reads.isEmpty())
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProfileReader(Memory()).book(book.copy(generationId = item()), saved)
        }
    }

    @Test fun shelfClaimsSurviveRestartAndMembershipOnlyFollowsItsGeneration() {
        val cloud = Memory()
        val reader = ProfileReader(cloud)
        val remote = reader.shelves()
        val live = setOf(book)
        val shelf = ProfileShelf(item(), "Reading", 1L, live)
        remote.queue(device, clock, live, emptyList(), listOf(shelf), emptySet())
        val saved = remote.checkpoint()
        cloud.lose = ProfileKind.BOOKSHELVES
        remote.sync()
        assertNotNull(remote.warning)
        cloud.lose = null
        val resumed = reader.shelves(saved)
        resumed.sync()
        assertEquals(listOf(shelf), resumed.view(live))
        assertEquals(1, cloud.writes.size)
        assertTrue(resumed.view(setOf(book.copy(generationId = item()))).single().members.isEmpty())
        val renamed = shelf.copy(name = "Read", members = emptySet())
        resumed.queue(device, clock.copy(deviceTime = clock.deviceTime + 1), live, listOf(shelf), listOf(renamed), emptySet())
        resumed.sync()
        assertEquals(listOf(renamed), resumed.view(live))
        resumed.queue(device, clock, live, listOf(renamed), emptyList(), setOf(shelf.id))
        resumed.sync()
        assertTrue(resumed.view(live).isEmpty())
        assertEquals(3, cloud.writes.size)
    }

    @Test fun interruptedShelfEditsSurviveRetirementWithoutBlockingOtherEdits() {
        for (add in listOf(true, false)) {
            val cloud = Memory()
            val reader = ProfileReader(cloud)
            val first = reader.shelves()
            val live = setOf(book)
            val prior = ProfileShelf(item(), "Before", 1L, if (add) emptySet() else live)
            first.queue(device, clock, live, emptyList(), listOf(prior), emptySet())
            first.sync()
            val edit = prior.copy(name = "After", members = if (add) live else emptySet())
            first.queue(device, clock.copy(deviceTime = clock.deviceTime + 5), live,
                listOf(prior), listOf(edit), emptySet())
            val saved = first.checkpoint()
            cloud.retired = book
            val absent = cloud.scanShared().copy(books = emptyMap())
            val unresolved = reader.shelves(saved)
            unresolved.sync(absent)
            assertNotNull(unresolved.warning)
            assertEquals(1, cloud.writes.size)
            val retired = absent.copy(retired = setOf(book.bookHash))
            val recovered = reader.shelves(saved)
            recovered.sync(retired)
            assertNull(recovered.warning)
            assertEquals("After", recovered.view(emptySet()).single().name)
            assertEquals(2, cloud.writes.size)
            val restarted = reader.shelves(recovered.checkpoint())
            restarted.sync(retired)
            assertNull(restarted.warning)
            assertEquals(2, cloud.writes.size)
            assertEquals(edit, restarted.view(live).single())
            assertTrue(restarted.view(setOf(book.copy(generationId = item()))).single().members.isEmpty())
        }
    }
}
