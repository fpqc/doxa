package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v4.ProfileProvider
import android.content.Context
import androidx.room.Room
import io.github.fpqc.doxa.cloudlibrary.v3.*
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerEnrollment
import io.github.fpqc.doxa.cloudlibrary.v4.ReaderDevice
import io.github.fpqc.doxa.cloudlibrary.v4.ReaderEnrollment
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.data.RecentFilesRepository
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class RemoteLibraryRecoveryTest : CloudTextFixture() {
    private val context get() = RuntimeEnvironment.getApplication()
    private val prefs get() = context.getSharedPreferences("cloud_library_v4", Context.MODE_PRIVATE)
    private fun id() = UUID.randomUUID().toString()
    private val profile = ConnectionState(Binding("host", 22, "test", "SHA256:pin", "/books", id()), Mode.SFTP)
    private val upload = Pending(profile.binding.libraryId, "a".repeat(64), kotlin.uuid.Uuid.generateV7().toString(), "local", Work.UPLOAD, uncertain = true)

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

    @Test fun ownerReconnectPinsGrantBeforeExposingTheQueue() = runBlocking {
        val saved = profile.copy(mode = Mode.RESTRICTED, profileId = id(), profileKey = "a".repeat(64), rootId = "1-2")
        check(prefs.edit().putString("binding", Json.encodeToString(saved))
            .putString("queue", Json.encodeToString(listOf(upload))).commit())
        val setup = RemoteLibrarySetup(context, this)
        val owner = mockk<OwnerEnrollment>()
        val session = mockk<ProfileProvider>(relaxUnitFun = true)
        every { owner.device } returns mockk {
            every { binding } returns saved.binding
            every { profileId } returns requireNotNull(saved.profileId)
            every { rootId } returns requireNotNull(saved.rootId)
        }
        every { owner.openProvider(setup.queue) } returns session
        every { session.state } returns saved.copy(profileKey = "b".repeat(64))
        val refused = runCatching { setup.connectOwner(owner) { fail("No handoff") } }.exceptionOrNull()
        assertTrue(refused is SetupFailure)
        verify(exactly = 1) { session.close() }
        assertNull(setup.provider)
        assertEquals(saved, setup.state)
        assertEquals(listOf(upload), setup.queue.snapshot())
        every { session.state } returns saved
        setup.connectOwner(owner) { fail("Reconnect is not an upgrade") }
        assertSame(session, setup.provider)
        assertEquals(saved, RemoteLibrarySetup(context, this).state)
        setup.disconnect()
        assertNull(setup.provider)
    }

    private fun readerState(role: String) = profile.copy(
        binding = profile.binding.copy(fingerprint = "SHA256:" + "A".repeat(43)), mode = Mode.RESTRICTED,
        profileId = id(), profileKey = "b".repeat(64), rootId = "1-2", readerRole = role,
        grantId = id(), grantFingerprint = "SHA256:" + "B".repeat(43), accessRevision = 1
    )

    private fun readerLogin(
        approved: ConnectionState, session: ProfileProvider, prior: ConnectionState? = null,
    ): ReaderEnrollment {
        val device = mockk<ReaderDevice>()
        every { device.matches(any()) } answers {
            val candidate = firstArg<ConnectionState>()
            candidate == approved || candidate == prior
        }
        every { device.accessRevision } returns requireNotNull(approved.accessRevision)
        every { device.role } returns requireNotNull(approved.readerRole)
        val login = mockk<ReaderEnrollment>()
        every { login.device } returns device
        every { login.openProvider(any()) } returns session
        return login
    }

    @Test fun readerQueueResumesOnlyWithItsOwnGrantAndForgetClearsTheBinding() = runBlocking {
        for (role in listOf("guest", "friend", "manager")) {
            val saved = readerState(role)
            val session = mockk<ProfileProvider>(relaxUnitFun = true)
            every { session.state } returns saved
            val setup = RemoteLibrarySetup(context, this)
            val login = readerLogin(saved, session)
            setup.connectReader(login)
            val work = upload.copy(work = if (role == "manager") Work.UPLOAD else Work.DOWNLOAD,
                uncertain = false, profileKey = saved.profileKey)
            assertThrows(SetupFailure::class.java) { setup.queue.enqueue(work.copy(profileKey = "c".repeat(64))) }
            if (role != "manager") assertThrows(SetupFailure::class.java) { setup.queue.enqueue(upload) }
            setup.queue.enqueue(work)
            setup.disconnect()
            assertFalse(prefs.contains("queue"))
            assertTrue(prefs.contains("readerQueue"))

            val resumed = RemoteLibrarySetup(context, this)
            assertNull(resumed.restoreError)
            assertEquals(role, resumed.readerRole)
            assertEquals(listOf(work), resumed.queue.snapshot())
            val owner = mockk<OwnerEnrollment>()
            assertTrue(runCatching { resumed.connectOwner(owner) { fail("No reader upgrade") } }.exceptionOrNull() is SetupFailure)
            verify(exactly = 0) { owner.openProvider(any()) }
            val changed = saved.copy(profileKey = "c".repeat(64))
            val otherLogin = readerLogin(changed, session)
            assertTrue(runCatching { resumed.connectReader(otherLogin) }.exceptionOrNull() is SetupFailure)
            verify(exactly = 0) { otherLogin.openProvider(any()) }
            every { session.state } returns changed
            assertTrue(runCatching { resumed.connectReader(login) }.exceptionOrNull() is SetupFailure)
            assertNull(resumed.provider)
            assertEquals(saved, resumed.state)
            assertEquals(listOf(work), resumed.queue.snapshot())
            every { session.state } returns saved
            resumed.connectReader(login)
            assertSame(session, resumed.provider)
            assertTrue(runCatching { resumed.forget() }.isFailure)
            assertEquals(work, resumed.queue.start(work.libraryId, work.operationId))
            resumed.queue.finish(work.operationId, true)
            resumed.forget()
            assertFalse(prefs.contains("readerQueue"))
            assertFalse(prefs.contains("binding"))
            val fresh = RemoteLibrarySetup(context, this)
            assertNull(fresh.restoreError)
            assertNull(fresh.state)
        }
    }

    @Test fun demotionKeepsTheOldLedgerAndFencesItEvenAfterPromotion() = runBlocking<Unit> {
        val manager = readerState("manager")
        val session = mockk<ProfileProvider>(relaxUnitFun = true)
        every { session.state } returns manager
        val setup = RemoteLibrarySetup(context, this)
        setup.connectReader(readerLogin(manager, session))
        val old = setup.queue
        // A hash/retry may have captured this intent before Room/IO suspended.
        val originalRequest = TransferRequestScope(setup)
        assertSame(old, originalRequest.queue())
        val uncertain = upload.copy(profileKey = manager.profileKey)
        old.enqueue(uncertain)
        setup.disconnect()
        val original = prefs.getString("readerQueue", null)
        val guest = manager.copy(profileKey = "d".repeat(64), readerRole = "guest", accessRevision = 2)
        val guestSession = mockk<ProfileProvider>(relaxUnitFun = true)
        every { guestSession.state } returns guest
        val reduced = readerLogin(guest, guestSession, prior = manager)
        setup.connectReader(reduced)
        assertFalse(originalRequest.current())
        assertThrows(SetupFailure::class.java) { originalRequest.queue() }
        val guestRequest = TransferRequestScope(setup)
        assertTrue(guestRequest.current())
        assertEquals(original, prefs.getString("pausedReader/" + manager.profileKey, null))
        assertTrue(setup.queue.snapshot().isEmpty())
        assertThrows(IllegalStateException::class.java) { old.reconcile(uncertain.operationId, true) }
        setup.disconnect()
        val restored = RemoteLibrarySetup(context, this)
        val again = manager.copy(profileKey = "e".repeat(64), accessRevision = 3)
        every { session.state } returns again
        val promoted = readerLogin(again, session, prior = guest)
        restored.connectReader(promoted)
        assertEquals(again, restored.state)
        assertFalse(originalRequest.current())
        assertTrue(restored.queue.snapshot().isEmpty())
        assertEquals(original, prefs.getString("pausedReader/" + manager.profileKey, null))
        assertThrows(SetupFailure::class.java) { restored.queue.enqueue(uncertain) }
    }

    @Test fun readerCannotAdoptAnOwnerOrPersonalQueue() = runBlocking {
        val saved = readerState("friend")
        val login = readerLogin(saved, mockk<ProfileProvider>())
        for (other in listOf(saved.copy(readerRole = null), saved.copy(mode = Mode.SFTP, readerRole = null))) {
            check(prefs.edit().putString("binding", Json.encodeToString(other))
                .putString("queue", Json.encodeToString(listOf(upload))).commit())
            val setup = RemoteLibrarySetup(context, this)
            assertTrue(runCatching { setup.connectReader(login) }.exceptionOrNull() is SetupFailure)
            assertEquals(other, setup.state)
            assertEquals(listOf(upload), setup.queue.snapshot())
        }
        verify(exactly = 0) { login.openProvider(any()) }
    }

    @Test fun malformedReaderOrMisboundTransferLogIsPreservedAndPaused() = runBlocking {
        val saved = readerState("friend")
        val binding = Json.encodeToString(saved)
        val session = mockk<ProfileProvider>(relaxUnitFun = true)
        every { session.state } returns saved
        val initial = RemoteLibrarySetup(context, this)
        initial.connectReader(readerLogin(saved, session))
        initial.disconnect()
        val original = requireNotNull(prefs.getString("readerQueue", null))
        val ledger = Json.parseToJsonElement(original).jsonObject
        fun changed(state: ConnectionState) = JsonObject(ledger +
            ("state" to Json.parseToJsonElement(Json.encodeToString(state)))).toString()
        val forged = JsonObject(ledger + ("transfers" to Json.parseToJsonElement(Json.encodeToString(listOf(upload))))).toString()
        val invalid = listOf(
            saved.copy(readerRole = "owner"), saved.copy(readerRole = "unknown"),
            saved.copy(profileKey = "bad"), saved.copy(profileId = null),
            saved.copy(rootId = null), saved.copy(mode = Mode.SFTP)
        )
        for ((state, queue) in invalid.map { Json.encodeToString(it) to changed(it) } + listOf(
            binding to null, binding to forged, binding to "{",
            binding to changed(saved.copy(profileKey = "c".repeat(64))),
            binding to changed(saved.copy(readerRole = "manager")),
            Json.encodeToString(saved.copy(readerRole = null)) to original
        )) {
            check(prefs.edit().putString("binding", state).putString("readerQueue", queue).commit())
            val before = prefs.all
            val setup = RemoteLibrarySetup(context, this)
            assertNotNull(setup.restoreError)
            assertNull(setup.state)
            assertThrows(SetupFailure::class.java) { setup.queue.enqueue(upload) }
            assertEquals(before, prefs.all)
        }
        check(prefs.edit().putString("binding", binding).putString("readerQueue", original)
            .putString("queue", Json.encodeToString(listOf(upload))).commit())
        assertNotNull(RemoteLibrarySetup(context, this).restoreError)
    }

    @Test fun unreadableOrMismatchedStateCannotBeOverwritten() = runBlocking {
        val valid = Json.encodeToString(profile)
        val queue = Json.encodeToString(listOf(upload))
        val row = Json.parseToJsonElement(queue).jsonArray.single().jsonObject
        assertEquals(JsonPrimitive(upload.operationId), row["operationId"])
        fun savedRow(fields: Map<String, JsonElement>) =
            JsonArray(listOf(JsonObject(fields))).toString()
        for ((binding, pending) in listOf(
            valid to savedRow(row - "operationId"),
            valid to savedRow(row + ("generationId" to JsonPrimitive(id()))),
            valid to savedRow(row + ("work" to JsonPrimitive("DOWNLOAD"))), // uncertain downloads cannot exist
            valid to savedRow(row + ("work" to JsonPrimitive("DELETE"))),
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
            ui.forgetAccess(null, connection = true, confirmedAbsent = false)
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
