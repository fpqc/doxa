package io.github.fpqc.doxa

import android.app.Activity
import android.content.Context
import io.github.fpqc.doxa.cloudlibrary.v3.Binding
import io.github.fpqc.doxa.cloudlibrary.v3.ConnectionState
import io.github.fpqc.doxa.cloudlibrary.v3.Mode
import io.github.fpqc.doxa.cloudlibrary.v4.*
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ReaderLinksTest {
    private fun id() = UUID.randomUUID().toString()
    private fun key(): String {
        val keys = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
        return Base64.getEncoder().encodeToString(publicBlob(keys.generateKeyPair().public))
    }

    @Test fun existingUserListIsActiveNonOwnersOnlyAndKeepsDuplicateNamesDistinct() {
        fun user(id: String, name: String, state: String = "active", owner: Boolean = false): LibraryUser {
            val person = mockk<LibraryUser>()
            every { person.profileId } returns id
            every { person.displayName } returns name
            every { person.status } returns state
            every { person.isOwner } returns owner
            return person
        }
        val rows = listOf(user("z", "Rosa"), user("b", "anna"), user("a", "Rosa"),
            user("owner", "Me"), user("other", "Admin", owner = true),
            user("old", "Old", "revoked"), user("wait", "Pending", "pending"))
        assertEquals(listOf("b", "a", "z"), eligibleReaders(rows, "owner").map { it.profileId })
        assertTrue(eligibleReaders(emptyList(), "owner").isEmpty())
    }

    @Test fun newReaderNeedsAValidPersonNameAndDefaultsToGuest() {
        assertEquals(ReaderRole.GUEST, ReaderDraft().role)
        assertFalse(ReaderDraft("   ").ready)
        assertFalse(ReaderDraft("A\nB").ready)
        assertTrue(ReaderDraft("é".repeat(32)).ready)
        assertFalse(ReaderDraft("é".repeat(33)).ready)
        assertEquals("Rosa", ReaderDraft("  Rosa  ").displayName)
    }

    @Test fun lostReaderInvitationRestoresOnlyItsPublicTrackingAndOriginalRecipient() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("cloud_owner_v4", Context.MODE_PRIVATE)
        val binding = Binding("books.example", 22, "reader", "SHA256:" + "A".repeat(43), "/books", id())
        val owner = OwnerDevice(binding, id(), "1-2", id(), key())
        val plan = ReaderInvitation(owner, id(), "Rosa", "friend", null)
        val state = ConnectionState(binding, Mode.RESTRICTED, rootId = owner.rootId, profileId = owner.profileId)
        val ui = mockk<LibrarySftp>()
        val enrollment = mockk<CloudEnrollment>()
        val remote = mockk<RemoteLibrarySetup>()
        every { ui.enrollment } returns enrollment
        every { ui.remote } returns remote
        every { ui.busy } returns false
        every { enrollment.device } returns owner
        every { enrollment.verified } returns true
        every { enrollment.invitationId } returns null
        every { remote.state } returns state
        val slot = "invite.reader/" + owner.grantId
        check(prefs.edit().putString(slot, Json.encodeToString(plan)).commit())
        val reopened = ReaderLinks(context, ui, this)
        reopened.openOwner()
        reopened.changeRecipient()
        assertEquals(plan, reopened.pending)
        val original = ReaderDraft("Rosa", ReaderRole.FRIEND)
        assertEquals(original, reopened.review)
        assertFalse(reopened.canIssue)
        val draft = ReaderDraft("Kim", ReaderRole.MANAGER)
        reopened.editDraft(draft)
        assertEquals(original, reopened.review)
        assertNull(reopened.receipt)
        reopened.forgetInvitation(plan.copy(invitationId = id()))
        assertEquals(plan, reopened.pending)
        assertTrue(prefs.contains(slot))
        reopened.forgetInvitation(plan)
        assertNull(reopened.pending)
        assertFalse(prefs.contains(slot))

        val existing = mockk<LibraryUser>()
        val profile = id()
        every { existing.isOwner } returns false
        every { existing.status } returns "active"
        every { existing.profileId } returns profile
        every { existing.displayName } returns "Rosa"
        every { existing.role } returns "friend"
        reopened.openOwner(existing)
        reopened.editDraft(draft)
        assertEquals(existing, reopened.recovery)
        assertTrue(reopened.existingMode)
        assertTrue(reopened.canIssue)
        assertEquals(original, reopened.review)
        reopened.changeRecipient()
        assertFalse(reopened.existingMode)
        assertFalse(reopened.canIssue)
        assertNull(reopened.request)
        assertNull(reopened.recovery)
        assertEquals(ReaderDraft(), reopened.review)
        reopened.editDraft(original)
        // Authorization for a stale draft must never use the current profile.
        reopened.issue(mockk<Activity>(), draft, InvitationDisplay())
        assertNull(reopened.pending)
        assertFalse(prefs.contains(slot))
    }

    @Test fun readerClaimConnectsAutomaticallyButLostRepliesKeepTheSavedKeyForRetry() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("cloud_owner_v4", Context.MODE_PRIVATE)
        val binding = Binding("books.example", 22, "reader", "SHA256:" + "A".repeat(43), "/books", id())
        val reader = ReaderDevice(binding, id(), "1-2", id(), "guest", key())
        val record = ReaderRecord(ReaderRequest(reader.publicData, "Tablet"), reader, keyId = id())
        check(prefs.edit().putString("reader", Json.encodeToString(record)).commit())
        val ui = mockk<LibrarySftp>(relaxUnitFun = true)
        every { ui.busy } returns false
        every { ui.remote } returns mockk { every { state } returns null }
        every { ui.enrollment } returns mockk { every { device } returns null }
        every { ui.vault } returns mockk {
            every { hasAdmin } returns false
            every { saved } returns false
        }
        val interrupted = ReaderLinks(context, ui, this)
        interrupted.finishClaim("Retry")
        assertEquals("Retry", interrupted.message)
        assertTrue(interrupted.showing)
        assertFalse(interrupted.verified)
        assertEquals(reader, interrupted.device)
        verify(exactly = 0) { ui.useReader(any()) }

        val linked = ReaderLinks(context, ui, this)
        linked.finishClaim(null)
        verify(exactly = 1) { ui.useReader(false) }
        assertFalse(linked.ownerPanel)
        assertFalse(linked.canLink)
        assertEquals(reader, linked.device)
    }
}
