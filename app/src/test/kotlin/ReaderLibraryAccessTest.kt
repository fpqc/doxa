package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v4.ProfileProvider
import androidx.core.net.toUri
import androidx.room.Room
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.cloudlibrary.v3.*
import io.github.fpqc.doxa.cloudlibrary.v4.ProfileBook
import io.github.fpqc.doxa.cloudlibrary.v4.ProfileReader
import io.github.fpqc.doxa.cloudlibrary.v4.ProfileShelf
import io.github.fpqc.doxa.cloudlibrary.v4.ProfileShelves
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.data.RecentFilesRepository
import io.github.fpqc.doxa.shared.AnnotationIds
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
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
class ReaderLibraryAccessTest : CloudTextFixture() {
    private fun id() = UUID.randomUUID().toString()
    private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it) }

    /** Only shared catalog, record and content reads are available to this guest. */
    private inner class ReadOnlyLibrary(revision: Long? = null, role: String = "friend") : ProfileProvider {
        override val readOnly = true
        override val state = ConnectionState(Binding("host", 22, "test", "SHA256:test", "/books", id()),
            Mode.RESTRICTED, rootId = "1-2", profileKey = "a".repeat(64), profileId = id(),
            readerRole = revision?.let { role }, accessRevision = revision, grantId = revision?.let { id() })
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

    @Test fun roleRefreshRepairsExistingUploadAndUsesOneRoomRowAfterRestart() = roleRefresh("manager")
    @Test fun roleRefreshReusesDownloadedBytesButNeverPublishesGuestHistory() = roleRefresh("guest")
    @Test fun roleRefreshRejectsChangedBytesEvenWithMatchingNameAndSize() = roleRefresh("manager", corrupt = true)
    @Test fun roleRefreshDoesNotAdoptRetiredGeneration() = roleRefresh("manager", retired = true)

    @Test fun promotionReusesDetachedDownloadWithoutAVerificationBadge() =
        roleRefresh("friend", detached = true)
    @Test fun demotionRepairsDetachedUploadOnPreviouslyCheckedRevision() =
        roleRefresh("manager", detached = true, alreadyChecked = true)
    @Test fun detachedGuestDownloadNeverTransfersReadingOwnership() =
        roleRefresh("guest", detached = true)
    @Test fun detachedDownloadCannotBindToANewGeneration() =
        roleRefresh("friend", detached = true, retired = true)
    @Test fun detachedRepairDoesNotRepeatVerifiedCopyRepair() =
        roleRefresh("manager", alreadyChecked = true)

    private fun roleRefresh(
        oldRole: String, corrupt: Boolean = false, retired: Boolean = false,
        detached: Boolean = false, alreadyChecked: Boolean = false,
    ) = runBlocking<Unit> {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val store = RecentFilesRepository(context, db)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val file = BookImporter(context).createBookFile(id() + ".epub")
        suspend fun settle() = withTimeout(10000) { scope.coroutineContext.job.children.toList().joinAll() }
        try {
            val role = if (oldRole == "friend") "manager" else "friend"
            val peer = ReadOnlyLibrary(4, role)
            val record = peer.book
            val old = "b".repeat(64)
            val digest = record.scope.bookHash
            val lib = record.scope.libraryId
            val generation = if (retired) AnnotationIds.next() else record.scope.generationId
            val path = "$digest/$generation"
            val source = "$lib/$old"
            val rowId = if (oldRole != "manager") "cloud-$old-$digest-$generation" else digest
            file.writeBytes(if (corrupt) ByteArray(peer.original.size) else peer.original)
            val original = RecentFileItem(rowId, file.toUri().toString(), FileType.EPUB, record.name, 1,
                title = "Book", fileSize = file.length(), progressPercentage = 0.42f)
            check(rowId in store.insertDownloads(listOf(original)))
            val row = if (detached) {
                check(store.detachDownload(rowId, requireNotNull(original.uriString)))
                requireNotNull(store.getFileByBookId(rowId))
            } else original
            val setup = mockk<RemoteLibrarySetup>()
            val queue = TransferQueue()
            every { setup.state } returns null
            every { setup.queue } returns queue
            every { setup.readerRole } returns role
            every { setup.provider } returns peer
            every { peer.profileReader.profileId } returns requireNotNull(peer.state.profileId)
            every { peer.profileReader.accessKey } returns requireNotNull(peer.state.profileKey)
            every { peer.profileReader.previousBookKeys(null) } returns mapOf(old to oldRole)
            val ui = LibrarySftp(context, store, scope) {}
            val client = PrimaryLibrary(context, store, scope, ui, setup) {}
            settle()
            every { setup.state } returns peer.state
            val edit = client.prefs.edit().putString("$source/dirty/$rowId", "pending")
            val marker = "localBooks/$lib/${peer.state.profileId}/${peer.state.grantId}"
            if (alreadyChecked) edit.putLong(marker, 4)
            if (!detached) edit.putLong("$source/verified/$path", 1)
            if (oldRole == "manager") edit.putString("$source/id/$path", rowId)
                .putString("reader-owner/$rowId", "profiles/$old/$lib/$path/")
            check(edit.commit())
            client.display(peer.catalog)
            // Detached rows from an earlier grant are invisible until a matching generation rebinds.
            assertEquals(if (detached) 1 else 2, ui.catalog.value.merge(listOf(row)).size)
            client.accept(peer.catalog)
            assertTrue(client.prefs.getBoolean("$marker/detached", false))
            assertEquals(4L, client.prefs.getLong(marker, 0))
            assertEquals("pending", client.prefs.getString("$source/dirty/$rowId", null))
            assertFalse(client.prefs.contains(client.pref("dirty/$rowId")))
            assertTrue(queue.snapshot().isEmpty())
            if (corrupt || retired || (alreadyChecked && !detached)) {
                assertTrue(ui.catalog.value.downloadedIds().isEmpty())
                assertNotEquals(rowId, client.localId(record))
                return@runBlocking
            }
            assertEquals(rowId, client.localId(record))
            assertEquals(oldRole != "guest", client.reading.owns(rowId, record))
            fun assertSingleRow() {
                val projection = ui.catalog.value
                val merged = projection.merge(listOf(row)).single()
                if (detached) {
                    assertEquals(rowId, merged.bookId)
                    assertEquals(row.progressPercentage, merged.progressPercentage)
                    assertNull(merged.uriString)
                    assertFalse(merged.isAvailable)
                    assertTrue(projection.downloadedIds().isEmpty())
                    assertFalse(client.prefs.contains(client.pref("verified/$path")))
                } else {
                    assertEquals(setOf(rowId), projection.downloadedIds())
                    assertSame(row, merged)
                }
            }
            assertSingleRow()
            ui.catalog.value = SftpCatalog()
            val restarted = PrimaryLibrary(context, store, scope, ui, setup) {}
            withTimeout(10000) {
                while (rowId !in ui.catalog.value.books || (!detached && rowId !in ui.catalog.value.downloadedIds())) delay(10)
            }
            assertEquals(rowId, restarted.localId(record))
            assertEquals(oldRole != "guest", restarted.reading.owns(rowId, record))
            assertSingleRow()
            assertArrayEquals(peer.original, file.readBytes())
        } finally {
            scope.cancel()
            file.delete()
            db.close()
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
        val provider = mockk<ProfileProvider>()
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

    @Test fun peerMembershipNeedsNoDownloadAndRetirementClearsEveryShelf() = runBlocking<Unit> {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val store = RecentFilesRepository(context, db)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        mockkObject(AppDatabase.Companion)
        try {
            every { AppDatabase.getDatabase(any()) } returns db
            val friend = ReadOnlyLibrary()
            val setup = mockk<RemoteLibrarySetup>()
            val queue = TransferQueue()
            every { setup.state } returns null
            every { setup.queue } returns queue
            every { setup.readerRole } returns "friend"
            every { setup.provider } returns friend
            val ui = LibrarySftp(context, store, scope) {}
            val client = PrimaryLibrary(context, store, scope, ui, setup) {}
            withTimeout(10000) { scope.coroutineContext.job.children.toList().joinAll() }
            // Drive sync explicitly, without also starting the debounced Room watcher.
            scope.cancel()
            every { setup.state } returns friend.state
            val key = requireNotNull(friend.state.profileKey)
            val books = setOf(friend.book.scope)
            val incoming = listOf("Stories", "Next").mapIndexed { n, name ->
                ProfileShelf(AnnotationIds.next(), name, n.toLong(), books)
            }
            val remote = mockk<ProfileShelves>(relaxUnitFun = true)
            every { friend.profileReader.canWriteReading } returns true
            every { friend.profileReader.accessKey } returns key
            every { friend.profileReader.shelves(null) } returns remote
            every { friend.profileReader.shelves("{}") } returns remote
            every { remote.checkpoint() } returns "{}"
            every { remote.warning } returns null
            every { remote.view(books) } returns incoming
            client.display(friend.catalog)
            val id = client.localId(friend.book)
            client.reading.syncShelves()
            assertFalse(requireNotNull(store.getFileByBookId(id)).isAvailable)
            val dao = db.shelfDao()
            val shelves = incoming.map { "profile-$key-${it.id}" }
            for (shelf in shelves) assertEquals(id, dao.getCrossRefsForShelf(shelf).single().bookId)
            client.reading.syncShelves()
            verify(exactly = 1) {
                remote.queue(any(), any(), books, match { it.toSet() == incoming.toSet() },
                    match { it.toSet() == incoming.toSet() }, emptySet())
            }
            assertEquals(0, friend.calls)

            client.accept(friend.catalog.copy(books = emptyMap(), retired = setOf(friend.book.scope.bookHash),
                withoutSidecars = emptySet()))
            for (shelf in shelves) assertTrue(dao.getCrossRefsForShelf(shelf).isEmpty())
            val replacement = EntryRecord.create(friend.book.scope.copy(generationId = AnnotationIds.next()),
                friend.book.length, friend.book.name, friend.book.format, friend.book.metadata, 2,
                predecessor = "d".repeat(64))
            val hash = replacement.scope.bookHash
            client.display(friend.catalog.copy(books = mapOf(hash to replacement), retired = setOf(hash)))
            val newId = client.localId(replacement)
            assertNotEquals(id, newId)
            assertEquals(newId, ui.catalog.value.merge(listOf(requireNotNull(store.getFileByBookId(id)))).single().bookId)
        } finally {
            scope.cancel()
            unmockkObject(AppDatabase.Companion)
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
            every { profile.checkpoint() } returns buildJsonObject {
                put("key", requireNotNull(friend.state.profileKey))
                put("book", Json.encodeToJsonElement(friend.book.scope))
                putJsonArray("rows") {}
            }.toString()
            every { profile.warning } returns null
            every { setup.provider } returns friend
            client.reading.sync(id, false)
            assertEquals("visibility", queued.captured.single().kind)
            assertEquals(JsonPrimitive(true), queued.captured.single().payload["hidden"])
            verify(exactly = 1) { profile.deliver() }
            assertTrue(client.reading.hidden(friend.book))
            assertFalse(client.prefs.contains(client.pref("dirty/$id")))
            assertEquals("Private title", client.reading.metadata(friend.book, friend.catalog).editable().title)
        } finally {
            scope.cancel()
            db.close()
        }
    }
}
