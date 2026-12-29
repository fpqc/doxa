package io.github.fpqc.doxa

import android.content.Context
import io.github.fpqc.doxa.cloudlibrary.v3.Mode
import io.github.fpqc.doxa.cloudlibrary.v3.TransferQueue
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerDevice
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerKeyInvitation
import io.mockk.every
import io.mockk.mockk
import java.security.KeyPairGenerator
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class InvitedOwnerTest : CloudTextFixture() {
    private fun id() = UUID.randomUUID().toString()
    private fun key() = KeyPairGenerator.getInstance("EC").run {
        initialize(256)
        Base64.getEncoder().encodeToString(publicBlob(generateKeyPair().public))
    }
    private val account = SftpDestination("books.example", 22, "reader", "/books",
        "SHA256:" + "A".repeat(43)).adminBinding()
    private val issuer = OwnerDevice(account.copy(libraryId = id()), id(), "1-2", id(), key())
    private val offer = OwnerKeyInvitation.create(issuer)
    private val plan = InvitedOwnerCheckpoint(offer, "Tablet")
    private val owner = CloudKey(account, plan.keyId, Mode.SHELL, key(), "fixture", generatedHere = true)
    private val saved = plan.copy(fingerprint = owner.fingerprint)

    @Test fun aReservedIdCanOnlyResumeTheOriginalGeneratedOwnerKey() {
        assertTrue(plan.matches(owner))
        assertTrue(saved.matches(owner))
        assertTrue(owner.line().endsWith(" doxa-full-" + plan.keyId))
        for (other in listOf(owner.copy(id = id()), owner.copy(binding = account.copy(account = "other")),
            owner.copy(purpose = Mode.SFTP), owner.copy(generatedHere = false), owner.copy(requestedBy = id()))) {
            assertFalse(plan.matches(other))
        }
        assertFalse(saved.matches(owner.copy(publicData = key())))
        assertThrows(IllegalArgumentException::class.java) { plan.copy(label = " ") }
        assertThrows(IllegalArgumentException::class.java) { plan.copy(keyId = "invalid") }
    }

    private fun CoroutineScope.restore(context: Context): InvitedOwner {
        val ui = mockk<LibrarySftp>(relaxUnitFun = true)
        val vault = CloudVault(context)
        val link = CloudEnrollment(context)
        val remote = mockk<RemoteLibrarySetup>()
        val client = mockk<PrimaryLibrary>()
        val readers = mockk<ReaderLinks>()
        val queue = TransferQueue()
        val auth = CloudAuthorization { 1L }
        every { ui.enrollment } returns link
        every { ui.vault } returns vault
        every { ui.remote } returns remote
        every { ui.client } returns client
        every { ui.readers } returns readers
        every { ui.authorization } returns auth
        every { ui.linking } returns true
        every { ui.busy } returns false
        every { client.working } returns false
        every { readers.saved } returns false
        every { readers.showing } returns false
        every { remote.restoreError } returns null
        every { remote.state } returns null
        every { remote.proposal } returns null
        every { remote.provider } returns null
        every { remote.queue } returns queue
        return InvitedOwner(context, ui, this)
    }

    @Test fun interruptionAndRescanKeepTheNameKeyAndPinnedLibrary() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("cloud_library_v4", Context.MODE_PRIVATE)
        val new = restore(context)
        offer.render(new::scan)
        assertTrue(new.showing)
        assertFalse(new.pending)
        assertFalse(new.canVerify)
        assertFalse(prefs.contains("sshAdminV1"))

        check(prefs.edit().putString("invitedOwnerV4", Json.encodeToString(plan)).commit())
        val reserved = restore(context)
        assertTrue(reserved.pending)
        assertEquals(offer, reserved.invitation)
        assertFalse(reserved.canVerify)
        check(prefs.edit().putString("sshAdminV1", Json.encodeToString(owner)).commit())
        val generated = restore(context)
        assertNull(generated.problem)
        assertFalse(generated.canVerify)

        check(prefs.edit().putString("invitedOwnerV4", Json.encodeToString(saved)).commit())
        val retry = restore(context)
        assertTrue(retry.canVerify)
        assertNull(retry.reply)
        for (other in listOf(issuer.copy(profileId = id()), issuer.copy(rootId = "2-3"),
            issuer.copy(binding = issuer.binding.copy(account = "other")),
            issuer.copy(binding = issuer.binding.copy(libraryId = id())))) {
            OwnerKeyInvitation.create(other).render(retry::scan)
            assertNotNull(retry.message)
            assertEquals(offer, retry.invitation)
        }
        val fresh = OwnerKeyInvitation.create(issuer)
        fresh.render(retry::scan)
        assertNull(retry.message)
        assertEquals(fresh, retry.invitation)
        assertEquals(plan.label, retry.savedName)
        assertTrue(retry.canVerify)
        retry.dismiss()
        assertEquals(offer, retry.invitation)
        assertTrue(retry.pending)
        retry.cancel()
        assertFalse(prefs.contains("invitedOwnerV4"))
        assertEquals(Json.encodeToString(owner), prefs.getString("sshAdminV1", null))
    }

    @Test fun deletingOrReplacingTheOwnerKeyCannotReuseTheOldApproval() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("cloud_library_v4", Context.MODE_PRIVATE)
        check(prefs.edit().putString("invitedOwnerV4", Json.encodeToString(saved)).commit())
        assertNotNull(restore(context).problem)
        check(prefs.edit().putString("sshAdminV1", Json.encodeToString(owner.copy(id = id()))).commit())
        val changed = restore(context)
        assertFalse(changed.canVerify)
        assertNotNull(changed.problem)
        assertTrue(changed.pending)
    }

    @Test fun onlyACompletedMatchingPairClearsTheCheckpointOnRestart() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("cloud_library_v4", Context.MODE_PRIVATE)
        val device = issuer.copy(grantId = id(), publicData = key())
        val pair = OwnerKeyPair.bind(null, owner, device, verified = false)
        check(prefs.edit().putString("invitedOwnerV4", Json.encodeToString(saved))
            .putString("sshAdminV1", Json.encodeToString(owner)).putString(OWNER_PAIR, Json.encodeToString(pair)).commit())
        check(context.getSharedPreferences("cloud_owner_v4", Context.MODE_PRIVATE).edit()
            .putString("owner", Json.encodeToString(EnrollmentRecord(device, verified = true))).commit())
        assertTrue(restore(context).pending)
        check(prefs.edit().putString(OWNER_PAIR, Json.encodeToString(pair.copy(verified = true))).commit())
        assertFalse(restore(context).pending)
        assertTrue(prefs.contains("sshAdminV1"))
        assertTrue(prefs.contains(OWNER_PAIR))
    }
}
