package io.github.fpqc.doxa

import androidx.room.Room
import io.github.fpqc.doxa.cloudlibrary.v3.*
import io.github.fpqc.doxa.cloudlibrary.v4.ProfileBook
import io.github.fpqc.doxa.cloudlibrary.v4.ProfileReader
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.data.RecentFilesRepository
import io.github.fpqc.doxa.shared.AnnotationIds
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class ReaderLibraryAccessTest {
    private fun id() = UUID.randomUUID().toString()
    private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it) }

    /** Only shared catalog, record and content reads are available to this guest. */
    private inner class ReadOnlyLibrary : RemoteProvider {
        override val readOnly = true
        override val state = ConnectionState(Binding("host", 22, "test", "SHA256:test", "/books", id()),
            Mode.RESTRICTED, rootId = "1-2", profileKey = "a".repeat(64), profileId = id())
        val original = "guest book".encodeToByteArray()
        private val scope = BookGeneration(state.binding.libraryId, hash(original), AnnotationIds.next())
        val book = EntryRecord.create(scope, original.size.toLong(), "book.epub", "EPUB",
            buildJsonObject { put("title", "Book") }, 1)
        val catalog = Inventory(scope.libraryId, 0, mapOf(scope.bookHash to book), emptyMap(), emptySet(), 0,
            withoutSidecars = setOf(scope.bookHash), projected = true)
        override val profileReader = mockk<ProfileReader> {
            every { canWriteReading } returns false
            every { managesLibrary } returns false
            every { catalog(false, false) } returns this@ReadOnlyLibrary.catalog
        }
        var corrupt = false
        var calls = 0
        override fun close() = Unit
        override fun request(command: Command, args: JsonObject, operation: String?,
                             input: InputStream?, output: OutputStream?): JsonObject {
            calls++
            return when (command) {
                Command.STAT -> buildJsonObject { put("libraryId", scope.libraryId); put("revision", 0) }
                Command.READ -> {
                    val bytes = when (args["kind"]?.jsonPrimitive?.content) {
                        "record" -> book.encoded()
                        "content" -> if (corrupt) ByteArray(original.size) else original
                        else -> error("Only live book parts are readable")
                    }
                    requireNotNull(output).write(bytes)
                    buildJsonObject { put("length", bytes.size); put("sha256", hash(bytes)) }
                }
                else -> error("Unexpected guest operation: $command")
            }
        }
    }

    @Test fun savedAndLivePermissionsMustBothAllowTheOperation() {
        val guest = LibraryPermissions(false, false)
        val friend = LibraryPermissions(false, true)
        val manager = LibraryPermissions(true, true)
        assertEquals(guest, libraryPermissions("guest", null))
        assertEquals(friend, libraryPermissions("friend", null))
        assertEquals(manager, libraryPermissions("manager", null))
        assertEquals(guest, libraryPermissions("unknown", null))
        val reader = mockk<ProfileReader>()
        val provider = mockk<RemoteProvider>()
        every { provider.profileReader } returns reader
        every { reader.canWriteReading } returns true
        every { reader.managesLibrary } returns false
        every { provider.readOnly } returns true
        assertEquals(friend, libraryPermissions("friend", provider))
        assertEquals(friend, libraryPermissions("manager", provider))
        every { reader.managesLibrary } returns true
        every { provider.readOnly } returns false
        assertEquals(manager, libraryPermissions("manager", provider))
        assertEquals(manager, libraryPermissions(null, provider))
        assertEquals(friend, libraryPermissions("friend", provider))
        assertEquals(guest, libraryPermissions("guest", provider))
        assertEquals(guest, libraryPermissions("manager", ReadOnlyLibrary()))
    }

    @Test fun guestVerifiesDownloadsAndNeverQueuesReadingOrSharedChanges() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val store = RecentFilesRepository(context, db)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        suspend fun settle() = withTimeout(10000) { scope.coroutineContext.job.children.toList().joinAll() }
        try {
            val guest = ReadOnlyLibrary()
            val queue = TransferQueue()
            val setup = mockk<RemoteLibrarySetup>()
            every { setup.state } returns null
            every { setup.queue } returns queue
            every { setup.readerRole } returns "guest"
            every { setup.provider } returns guest
            val ui = LibrarySftp(context, store, scope) {}
            val client = PrimaryLibrary(context, store, scope, ui, setup) {}
            settle()
            every { setup.state } returns guest.state
            client.display(guest.catalog)
            val id = client.localId(guest.book)
            val row = requireNotNull(ui.catalog.value.books.getValue(id).row(id))

            guest.corrupt = true
            client.request(listOf(row))
            settle()
            assertTrue(ui.catalog.value.downloadedIds().isEmpty())
            assertNull(store.getFileByBookId(id))
            assertEquals(Work.DOWNLOAD, queue.snapshot().single().work)

            guest.corrupt = false
            client.refresh()
            settle()
            assertEquals(setOf(id), ui.catalog.value.downloadedIds())
            assertTrue(queue.snapshot().isEmpty())
            val saved = requireNotNull(store.getFileByBookId(id))
            val calls = guest.calls
            client.request(listOf(saved))
            client.added(listOf("local"))
            client.remove(listOf(saved), permanent = true)
            client.refresh(force = true)
            client.audit()
            client.opened(id)
            client.dirty(id)
            client.leave(id)
            client.hide(id, true)
            client.reading.deleted(id, listOf(AnnotationIds.next()))
            client.reading.sync(id, true)
            settle()
            assertTrue(id in client.hidden)
            assertNull(client.removal)
            assertTrue(client.batch.isEmpty())
            assertTrue(queue.snapshot().isEmpty())
            assertEquals(calls, guest.calls)
            verify(exactly = 0) { guest.profileReader.book(any(), any()) }
            verify(exactly = 0) { guest.profileReader.shelves(any()) }

            every { setup.provider } returns null
            client.hide(id, false)
            client.edit(saved, saved.editable().copy(title = "Private title"), null)
            assertEquals("Private title", client.reading.metadata(guest.book, guest.catalog).editable().title)
            assertFalse(client.prefs.all.keys.any { it.endsWith("/visibility") || it.endsWith("/override") ||
                "/dirty/" in it || "/delete/" in it || it.endsWith("/shelfPending") })

            every { setup.provider } returns guest
            client.remove(listOf(saved), permanent = false)
            settle()
            assertFalse(requireNotNull(store.getFileByBookId(id)).isAvailable)
            assertTrue(ui.catalog.value.downloadedIds().isEmpty())
        } finally {
            scope.cancel()
            db.close()
        }
    }

    @Test fun offlineFriendSyncsVisibilityButKeepsTitleEditsPrivate() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val store = RecentFilesRepository(context, db)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val friend = ReadOnlyLibrary()
            val queue = TransferQueue()
            val setup = mockk<RemoteLibrarySetup>()
            every { setup.state } returns null
            every { setup.queue } returns queue
            every { setup.readerRole } returns "friend"
            every { setup.provider } returns null
            val ui = LibrarySftp(context, store, scope) {}
            val client = PrimaryLibrary(context, store, scope, ui, setup) {}
            withTimeout(10000) { scope.coroutineContext.job.children.toList().joinAll() }
            every { setup.state } returns friend.state
            client.display(friend.catalog)
            val id = client.localId(friend.book)
            val row = requireNotNull(ui.catalog.value.books.getValue(id).row(id))
            client.edit(row, row.editable().copy(title = "Private title"), null)
            client.hide(id, true)
            assertTrue(client.prefs.contains(client.pref("dirty/$id")))
            assertFalse(client.prefs.all.keys.any { it.endsWith("/override") })

            val profile = mockk<ProfileBook>(relaxUnitFun = true)
            val queued = slot<List<LibraryEvent>>()
            every { friend.profileReader.canWriteReading } returns true
            every { friend.profileReader.profileId } returns requireNotNull(friend.state.profileId)
            every { friend.profileReader.accessKey } returns requireNotNull(friend.state.profileKey)
            every { friend.profileReader.book(friend.book.scope, null) } returns profile
            every { profile.history() } answers {
                EventHistory(friend.book.scope, if (queued.isCaptured) queued.captured else emptyList())
            }
            every { profile.queue(capture(queued)) } returns Unit
            every { profile.annotationsAvailable } returns true
            every { profile.metadataAvailable } returns true
            every { profile.metadataPending } returns false
            every { profile.checkpoint() } returns "{}"
            every { profile.warning } returns null
            every { setup.provider } returns friend
            client.reading.sync(id, false)
            assertEquals("visibility", queued.captured.single().kind)
            assertEquals(JsonPrimitive(true), queued.captured.single().payload["hidden"])
            verify(exactly = 1) { profile.deliver() }
            assertTrue(client.reading.hidden(friend.book, friend.catalog))
            assertFalse(client.prefs.contains(client.pref("dirty/$id")))
            assertEquals("Private title", client.reading.metadata(friend.book, friend.catalog).editable().title)
        } finally {
            scope.cancel()
            db.close()
        }
    }
}
