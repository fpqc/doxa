package io.github.fpqc.doxa.cloudlibrary.v3

import io.github.fpqc.doxa.cloudlibrary.v4.*
import java.io.InputStream
import java.io.OutputStream
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import org.junit.Assert.*
import org.junit.Test

class SftpLimitTest {
    private val library = Uuid.random().toString()
    private val generation = Uuid.generateV7().toString()
    private val hash = "a".repeat(64)
    private val live = (1..SFTP_BOOK_LIMIT).mapTo(hashSetOf()) { it.toString().padStart(64, '0') }

    @Test fun warnOnlyOnNewDistinctSftpBooks() {
        assertFalse(needsSftpSizeWarning(Mode.SFTP, live - live.first(), listOf(hash, hash)))
        assertFalse(needsSftpSizeWarning(Mode.SFTP, live + hash, listOf(hash)))
        assertTrue(needsSftpSizeWarning(Mode.SFTP, live, listOf(hash)))
        assertTrue(needsSftpSizeWarning(Mode.SFTP, live + "b".repeat(64), listOf(hash)))
        assertFalse(needsSftpSizeWarning(Mode.SHELL, live, listOf(hash)))
        assertFalse(needsSftpSizeWarning(Mode.RESTRICTED, live, listOf(hash)))
    }

    @Test fun publisherChecksBeforeOpeningContent() {
        fun record(h: String) = EntryRecord.create(BookGeneration(library, h, generation),
            1, "book.epub", "EPUB", buildJsonObject {}, 1)
        val snapshot = Inventory(library, 2, live.associateWith(::record), emptyMap(), emptySet(), 1, projected = true)
        val client = object : ProfileProvider {
            override val state = ConnectionState(Binding("host", 22, "owner", "SHA256:pin", "/books", library),
                Mode.SFTP, sftpWarningAccepted = true)
            override val profileReader = ProfileReader(object : ProfileStore {
                override val access = ProfileAccess(OwnerIdentity(state.binding, Uuid.random().toString()),
                    "manager", Uuid.random().toString(), "1-2", isOwner = true)
                override fun sharedRevision() = snapshot.revision
                override fun scanShared() = snapshot
                override fun read(file: ProfileFile): ProfileValue? = null
                override fun replace(file: ProfileFile, expected: ProfileValue?, payload: JsonElement): ProfileValue =
                    error("No profile writes before opening content")
            })
            override val readOnly = false
            override fun close() = Unit
            override fun request(command: Command, args: JsonObject, operation: String?, input: InputStream?,
                                 output: OutputStream?) = buildJsonObject {
                check(command == Command.STAT)
                put("libraryId", library)
                put("revision", 2)
            }
        }
        var opened = false
        fun send(approved: Boolean) = client.publish(record(hash), Uuid.random().toString(), null, {
            opened = true
            throw java.io.EOFException()
        }, snapshot, allowLargeSftp = approved) { fail() }
        assertThrows(SftpSizeWarning::class.java) { send(false) }
        assertFalse(opened)
        assertThrows(java.io.EOFException::class.java) { send(true) }
        assertTrue(opened)
    }

    @Test fun cancellationPreservesStartedUncertainAndUnrelatedOperations() {
        fun pending() = Pending(library, hash, generation, "local", Work.UPLOAD)
        val active = pending()
        val waiting = pending()
        val preserved = listOf(pending().copy(uncertain = true), pending().copy(work = Work.DOWNLOAD),
            pending().copy(libraryId = Uuid.random().toString()))
        val initial = listOf(active, waiting) + preserved
        val writes = mutableListOf<List<Pending>>()
        val queue = TransferQueue(initial) { writes.add(it) }
        assertEquals(active, queue.start(library))
        queue.cancelUploads(library, initial.mapTo(hashSetOf()) { it.operationId })
        assertEquals(listOf(active.copy(uncertain = true)) + preserved, queue.snapshot())
        assertEquals(2, writes.size)
        assertEquals(queue.snapshot(), writes.last())
    }
}
