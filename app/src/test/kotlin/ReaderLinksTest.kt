package io.github.fpqc.doxa

import android.app.Activity
import android.content.Context
import io.github.fpqc.doxa.cloudlibrary.v3.Binding
import io.github.fpqc.doxa.cloudlibrary.v3.ConnectionState
import io.github.fpqc.doxa.cloudlibrary.v3.Mode
import io.github.fpqc.doxa.cloudlibrary.v4.*
import io.mockk.every
import io.mockk.mockk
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

    @Test fun separateRequestsRestoreOnlyTheOriginalPlanAfterRestart() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("cloud_owner_v4", Context.MODE_PRIVATE)
        val binding = Binding("books.example", 22, "reader", "SHA256:" + "A".repeat(43), "/books", id())
        val owner = OwnerDevice(binding, id(), "1-2", id(), key())
        val request = ReaderRequest(key(), "Tablet")
        val status = OwnerStatus(binding, owner.profileId, owner.rootId, 6, true)
        val plan = ReaderAssignment.create(status, request, "friend", "Rosa")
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
        val slot = "review.reader/" + owner.grantId
        check(prefs.edit().putString(slot, Json.encodeToString(ReaderApproval(plan))).commit())
        val link = ReaderLinks(context, ui, this)
        link.openOwner()
        link.changeRecipient()
        assertEquals(plan, link.assignment)
        val original = ReaderDraft("Rosa", ReaderRole.FRIEND)
        assertEquals(original, link.review)
        link.setAside()
        assertNull(link.assignment)
        val reopened = ReaderLinks(context, ui, this)
        reopened.openOwner()
        val other = ReaderRequest(key(), "Tablet")
        assertTrue(reopened.hasHeldRequest)
        other.render { reopened.scanRequest(it, resumeOnly = true) }
        assertNull(reopened.request)
        assertNotNull(reopened.message)

        // A draft belongs to the person, not the phone label. Scanning alone grants nothing.
        val draft = ReaderDraft("Kim", ReaderRole.MANAGER)
        reopened.editDraft(draft)
        assertEquals(draft, reopened.review)
        other.render(reopened::scanRequest)
        assertEquals(other, reopened.request)
        assertEquals(draft, reopened.review)
        assertNull(reopened.assignment)
        val activity = mockk<Activity>()
        reopened.assign(activity, other, draft, compared = false)
        reopened.editDraft(draft.copy(role = ReaderRole.GUEST))
        reopened.assign(activity, other, draft, compared = true)
        reopened.assign(activity, request, reopened.review, compared = true)
        assertNull(reopened.assignment)
        assertFalse(prefs.contains(slot))

        request.render { reopened.scanRequest(it, resumeOnly = true) }
        assertEquals(plan, reopened.assignment)
        reopened.editDraft(draft)
        assertEquals(original, reopened.review)
        assertNull(reopened.device)
        reopened.setAside()
        assertEquals(ReaderDraft(), reopened.review)
        reopened.forgetApproval(owner.grantId)
        assertFalse(prefs.all.keys.any { it.startsWith(slot) })

        val existing = mockk<LibraryUser>()
        val profile = id()
        every { existing.isOwner } returns false
        every { existing.status } returns "active"
        every { existing.profileId } returns profile
        every { existing.displayName } returns "Rosa"
        every { existing.role } returns "friend"
        reopened.openOwner(existing)
        reopened.editDraft(draft)
        other.render(reopened::scanRequest)
        assertEquals(existing, reopened.recovery)
        assertTrue(reopened.existingMode)
        assertTrue(reopened.canScan)
        assertEquals(original, reopened.review)
        assertEquals(other, reopened.request)
        reopened.changeRecipient()
        assertFalse(reopened.existingMode)
        assertFalse(reopened.canScan)
        assertNull(reopened.request)
        assertNull(reopened.recovery)
        assertEquals(ReaderDraft(), reopened.review)
        reopened.editDraft(original)
        reopened.assign(activity, other, original, compared = true)
        assertNull(reopened.assignment)
    }
}
