package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v3.*
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class PersonalSftpFilesTest : CloudTextFixture() {
    private val account = Binding("example.org", 22, "books", "SHA256:" + "A".repeat(43), "/books",
        UUID.randomUUID().toString())
    private val state = ConnectionState(account, Mode.SFTP, sftpWarningAccepted = true)
    private val fixture = "test file".encodeToByteArray()
    private val file = PersonalFile(account, "content://files/test", sftpFileDigest(fixture), true, true)

    @Test fun onlyPersonalSftpAtTheSamePinnedLibraryCanReopenAFile() {
        assertTrue(file.matches(state))
        assertFalse(file.matches(null))
        assertFalse(file.matches(state.copy(mode = Mode.SHELL)))
        assertFalse(file.matches(state.copy(mode = Mode.RESTRICTED)))
        assertFalse(file.matches(state.copy(rootId = "34-12")))
        assertFalse(file.matches(state.copy(readerRole = "manager")))
        for (changed in listOf(account.copy(host = "elsewhere"), account.copy(account = "other"),
            account.copy(port = 2222), account.copy(root = "/another"),
            account.copy(fingerprint = "SHA256:" + "B".repeat(43)), account.copy(libraryId = UUID.randomUUID().toString()))) {
            assertFalse(file.matches(state.copy(binding = changed)))
            assertNotEquals(file.passwordId, file.copy(binding = changed).passwordId)
        }
    }

    @Test fun changedFilesAndOtherPasswordEntriesAreRejected() {
        assertTrue(file.accepts(fixture))
        val changed = "another file".encodeToByteArray()
        assertFalse(file.accepts(changed))
        val other = file.copy(digest = sftpFileDigest(changed))
        assertNotEquals(file.passwordId, other.passwordId)
        assertEquals("example", file.checkedPassphrase(file.passwordId, "example"))
        assertThrows(SetupFailure::class.java) { file.checkedPassphrase(other.passwordId, "example") }
        assertThrows(SetupFailure::class.java) { file.checkedPassphrase(file.passwordId, "") }
        assertThrows(SetupFailure::class.java) { file.checkedPassphrase(null, null) }
    }

    @Test fun onlyFileReferenceScopeAndFlagsPersist() {
        val data = Json.encodeToString(file)
        assertEquals(setOf("binding", "uri", "digest", "encrypted", "releaseGrant"),
            Json.parseToJsonElement(data).jsonObject.keys)
        val restored = Json.decodeFromString<PersonalFile>(data)
        assertEquals(file, restored)
        assertEquals(file.passwordId, restored.passwordId)
        assertFalse(data.contains(fixture.decodeToString()))
        assertEquals("", runBlocking { file.copy(encrypted = false).passphrase(null) })
    }

    @Test fun cancelledPasswordSaveReleasesOnlyNewPermissionAndNeverCommits() {
        for (alreadyHeld in listOf(false, true)) {
            val events = mutableListOf<String>()
            assertThrows(CancellationException::class.java) {
                runBlocking {
                    retainPersonalFile(
                        { events.add("take") }, { throw CancellationException() }, { events.add("save") },
                        { if (!alreadyHeld) events.add("release") }
                    )
                }
            }
            assertEquals(if (alreadyHeld) listOf("take") else listOf("take", "release"), events)
        }
    }

    @Test fun keyFileReadsAreBounded() {
        val limit = ByteArray(128 * 1024) { 13 }
        assertArrayEquals(limit, readSftpKey(limit.inputStream()))
        for (size in listOf(0, limit.size + 1)) {
            assertThrows(IllegalArgumentException::class.java) { readSftpKey(ByteArray(size).inputStream()) }
        }
    }
}
