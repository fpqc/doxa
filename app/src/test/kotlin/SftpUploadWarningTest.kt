package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v4.ProfileProvider
import io.github.fpqc.doxa.cloudlibrary.v4.ProfileReader
import io.github.fpqc.doxa.cloudlibrary.v4.ProfileShelves
import io.mockk.every
import io.mockk.mockk
import androidx.core.net.toUri
import androidx.room.Room
import io.github.fpqc.doxa.cloudlibrary.v3.*
import io.github.fpqc.doxa.data.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID
import kotlin.uuid.Uuid

@RunWith(RobolectricTestRunner::class)
class SftpUploadWarningTest : CloudTextFixture() {
    private fun id() = UUID.randomUUID().toString()
    private val binding = Binding("host", 22, "test", "SHA256:pin", "/books", id())
    private val state = ConnectionState(binding, Mode.SFTP, sftpWarningAccepted = true,
        profileKey = "f".repeat(64), profileId = id())
    private val live = (1..1000).mapTo(linkedSetOf()) { it.toString().padStart(64, '0') }
    private fun upload(hash: String) = Pending(binding.libraryId, hash, Uuid.generateV7().toString(), id(), Work.UPLOAD)

    @Test fun distinctAdditionsWarnOnceAndAuthorizeOnlyTheReviewedOperations() {
        val first = upload("a".repeat(64))
        val copy = upload(first.bookHash)
        val second = upload("b".repeat(64))
        val retired = upload("c".repeat(64))
        val others = listOf(upload(live.first()), retired, upload("d".repeat(64)).copy(work = Work.DOWNLOAD),
            upload("e".repeat(64)).copy(libraryId = id()))
        val fewer = live - live.last()
        val queue = others + first + copy
        val removed = setOf(retired.bookHash)
        assertNull(sftpUploadWarning(state, fewer, removed, queue))
        assertNull(sftpUploadWarning(state, live, removed, others))
        val prompt = requireNotNull(sftpUploadWarning(state, fewer, removed, queue + second))
        assertFalse(prompt.atLimit)
        assertEquals(setOf(first, copy, second), prompt.uploads)
        assertNull(sftpUploadWarning(state, live, removed, queue + second, approved = prompt))
        assertTrue(prompt.covers(state, first))
        for (mode in listOf(Mode.SHELL, Mode.RESTRICTED)) {
            val other = state.copy(mode = mode)
            assertNull(sftpUploadWarning(other, live, removed, queue))
            assertFalse(prompt.covers(other, first))
        }
        assertFalse(prompt.covers(state.copy(binding = binding.copy(root = "/new")), first))
        assertFalse(prompt.covers(state, first.copy(generationId = Uuid.generateV7().toString())))
        val retry = first.copy(operationId = id())
        val more = requireNotNull(sftpUploadWarning(state, live, removed, queue + retry, approved = prompt))
        assertTrue(more.atLimit)
        assertEquals(setOf(retry), more.uploads)
        val race = requireNotNull(sftpUploadWarning(state, fewer, removed, queue, rejectedByPublisher = true))
        assertTrue(race.atLimit)
        assertEquals(setOf(first, copy), race.uploads)
    }

    @Test fun restoredAndAutomaticUploadsStopBeforeStagingUntilExplicitlyApproved() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val store = RecentFilesRepository(context, db)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        suspend fun settle() = withTimeout(15000) {
            while (scope.coroutineContext.job.children.any()) scope.coroutineContext.job.children.toList().joinAll()
        }
        val file = BookImporter(context).createBookFile(id() + ".epub")
        try {
            val staged = mutableListOf<String>()
            val shelfStore = mockk<ProfileShelves>(relaxUnitFun = true) {
                every { checkpoint() } returns "{}"
                every { view(any()) } returns emptyList()
                every { warning } returns null
            }
            val reader = mockk<ProfileReader> {
                every { accessKey } returns requireNotNull(this@SftpUploadWarningTest.state.profileKey)
                every { profileId } returns requireNotNull(this@SftpUploadWarningTest.state.profileId)
                every { managesLibrary } returns true
                every { canWriteReading } returns true
                every { shelves(null) } returns shelfStore
                every { shelves("{}") } returns shelfStore
            }
            val peer = object : ProfileProvider {
                override val profileReader = reader
                override val state = this@SftpUploadWarningTest.state
                override val readOnly = false
                override fun close() = Unit
                override fun request(command: Command, args: JsonObject, operation: String?, input: InputStream?,
                                     output: OutputStream?): JsonObject = when (command) {
                    Command.STAT -> buildJsonObject { put("libraryId", binding.libraryId); put("revision", 0) }
                    Command.STAGE -> {
                        staged.add(requireNotNull(operation))
                        throw IOException("Stop at the first staging request")
                    }
                    else -> error("Unexpected $command")
                }
            }
            val ui = LibrarySftp(context, store, scope) {}
            val content = "queued original".encodeToByteArray()
            file.writeBytes(content)
            val hash = MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }
            val row = RecentFileItem(hash, file.toUri().toString(), FileType.EPUB, file.name, 1, fileSize = file.length())
            check(hash in store.insertDownloads(listOf(row)))
            val interrupted = upload(hash).copy(localId = hash, uncertain = true)
            RemoteLibrarySetup(context, scope, peer).queue.enqueue(interrupted)
            val manager = RemoteLibrarySetup(context, scope, peer)
            val client = PrimaryLibrary(context, store, scope, ui, manager) {}
            settle()
            val records = live.associateWith {
                val book = BookGeneration(binding.libraryId, it, Uuid.generateV7().toString())
                EntryRecord.create(book, 1, "book.epub", "EPUB", buildJsonObject {}, 1)
            }
            client.index = Inventory(binding.libraryId, 0, records, emptyMap(), emptySet(), 0,
                withoutSidecars = live, projected = true)
            every { reader.catalog(any(), any()) } returns requireNotNull(client.index)
            client.remember("wifi", false)
            client.refresh(afterLogin = true)
            settle()
            val restored = requireNotNull(client.uploadWarning)
            assertNotEquals(interrupted.operationId, restored.uploads.single().operationId)
            assertFalse(client.working)
            assertTrue(staged.isEmpty())
            client.answerSizeWarning(restored, false)
            settle()
            assertNull(client.uploadWarning)
            assertTrue(manager.queue.snapshot().isEmpty())
            assertEquals(row.uriString, store.getFileByBookId(hash)?.uriString)
            assertArrayEquals(content, file.readBytes())

            check(client.prefs.edit().putString(client.pref("import"), "upload").commit())
            client.added(listOf(hash))
            settle()
            val automatic = requireNotNull(client.uploadWarning)
            client.answerSizeWarning(restored, true)
            settle()
            assertSame(automatic, client.uploadWarning)
            assertTrue(staged.isEmpty())
            client.answerSizeWarning(automatic, true)
            settle()
            assertNull(client.uploadWarning)
            assertEquals(listOf(automatic.uploads.single().operationId), staged)
            assertTrue(manager.queue.snapshot().single().uncertain)
        } finally {
            scope.cancel()
            db.close()
            file.delete()
        }
    }
}
