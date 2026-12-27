package io.github.fpqc.doxa

import android.content.Context
import androidx.room.Room
import io.github.fpqc.doxa.cloudlibrary.v3.*
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.data.RecentFilesRepository
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class RemoteLibraryRecoveryTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val prefs get() = context.getSharedPreferences("cloud_library_v3", Context.MODE_PRIVATE)
    private fun id() = UUID.randomUUID().toString()
    private val profile = ConnectionState(Binding("host", 22, "test", "SHA256:pin", "/books", id()), Mode.SFTP)
    private val upload = Pending(profile.binding.libraryId, "a".repeat(64), id(), "local", Work.UPLOAD, uncertain = true)

    @Test fun freshSetupAndValidInterruptedUploadsStillLoad() = runBlocking {
        assertNull(RemoteLibrarySetup(context, this).restoreError)
        check(prefs.edit().putString("binding", Json.encodeToString(profile))
            .putString("queue", Json.encodeToString(listOf(upload))).putBoolean("usedKey", true).commit())
        val setup = RemoteLibrarySetup(context, this)
        assertNull(setup.restoreError)
        assertEquals(profile, setup.state)
        assertEquals(listOf(upload), setup.queue.snapshot())
        assertTrue(setup.usedKey)
    }

    @Test fun unreadableOrMismatchedStateCannotBeOverwritten() = runBlocking {
        val valid = Json.encodeToString(profile)
        val queue = Json.encodeToString(listOf(upload))
        for ((binding, pending) in listOf(
            "private-corrupt-profile" to queue,
            valid to "[private-corrupt-queue",
            null to queue,
            valid to Json.encodeToString(listOf(upload.copy(libraryId = id()))),
            valid to Json.encodeToString(listOf(upload, upload))
        )) {
            check(prefs.edit().putString("binding", binding).putString("queue", pending).commit())
            val before = prefs.all
            val setup = RemoteLibrarySetup(context, this)
            val reason = requireNotNull(setup.restoreError)
            assertFalse(reason.contains("private-corrupt"))
            assertNull(setup.state)
            assertNull(setup.provider)
            assertThrows(SetupFailure::class.java) { setup.queue.enqueue(upload.copy(operationId = id())) }
            assertTrue(runCatching { setup.forget() }.exceptionOrNull() is SetupFailure)
            assertEquals(before, prefs.all)
        }
    }

    @Test fun invalidPreferenceTypeKeepsLocalLibraryUsableAndBlocksSignInAndDeletion() {
        check(prefs.edit().putString("binding", Json.encodeToString(profile)).putInt("usedKey", 1)
            .putString("sshAlias", "fixture").putString("sshPublic", "fixture").commit())
        val before = prefs.all
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val ui = LibrarySftp(context, RecentFilesRepository(context, db), scope) {}
            val reason = requireNotNull(ui.remote.restoreError)
            ui.onLibraryShown()
            ui.requireSignIn()
            assertFalse(ui.setup)
            assertEquals(reason, ui.message)
            ui.message = null
            ui.clearSignIn()
            assertEquals(reason, ui.message)
            ui.message = null
            ui.forgetRemote()
            assertEquals(reason, ui.message)
            assertFalse(ui.busy)
            assertTrue(ui.vault.saved)
            assertEquals(before, prefs.all)
        } finally {
            scope.cancel()
            db.close()
        }
    }
}
