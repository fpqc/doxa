package io.github.fpqc.doxa

import android.app.Activity
import android.content.Context
import io.github.fpqc.doxa.cloudlibrary.v3.Binding
import io.github.fpqc.doxa.cloudlibrary.v3.ConnectionState
import io.github.fpqc.doxa.cloudlibrary.v3.Mode
import io.github.fpqc.doxa.cloudlibrary.v4.*
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import io.mockk.coEvery
import io.mockk.coVerify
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
class ReaderLinksTest : CloudTextFixture() {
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

    @Test fun invitationLimitsAndCancellationGuidanceDependOnTheRequest() {
        val delegated = requireNotNull(InvitationAction.LINK_DEVICE.feedback("LIMIT"))
        val admin = requireNotNull(InvitationAction.INVITE_READER.feedback("LIMIT"))
        assertTrue(delegated.contains("5 invitations"))
        assertTrue(delegated.contains("hour"))
        assertTrue(admin.contains("5 active reading devices"))
        assertFalse(admin.contains("hour"))
        assertTrue(requireNotNull(InvitationAction.CANCEL.feedback("CONFLICT")).contains("Check invitation"))
        assertNull(InvitationAction.INVITE_READER.feedback("CONFLICT"))
        assertTrue(requireNotNull(InvitationAction.INVITE_READER.feedback("STALE")).contains("permission"))
        assertTrue(requireNotNull(InvitationAction.REFRESH.feedback("DENIED")).contains("no invitation is open"))
        assertNull(InvitationAction.REFRESH.feedback("UNKNOWN"))
    }

    @Test fun rejectionAfterSubmissionAndLostReplyRequireDifferentAdvice() = runBlocking {
        val keys = mockk<EnrollmentKeys>()
        every { keys.read() } returns null
        val ticket = mockk<OwnerJoin>(relaxUnitFun = true)
        every { ticket.binding } returns Binding("books.example", 22, "reader", "SHA256:" + "A".repeat(43), "/books", id())
        every { ticket.profileId } returns id()
        every { ticket.rootId } returns "1-2"
        every { ticket.invitationId } returns id()
        every { ticket.expiresAtMillis } returns Long.MAX_VALUE
        every { ticket.role } returns "friend"
        every { ticket.ownerProfile } returns false
        every { ticket.singleScan } returns true
        val device = mockk<OwnerDevice>()
        suspend fun attempt(reason: String, prepared: Boolean): String {
            every { ticket.redeem(true, "Tablet", any()) } answers {
                if (prepared) thirdArg<(OwnerJoin) -> OwnerDevice>()(ticket)
                throw SetupFailure(reason)
            }
            val flow = CloudEnrollment(keys, parse = { ticket })
            flow.scan(byteArrayOf(1))
            flow.redeem(true, "Tablet") { _, _ -> device }
            return requireNotNull(flow.message)
        }
        val rejected = attempt("DENIED", true)
        assertTrue(rejected.contains("invitation has been used"))
        assertTrue(rejected.contains("create a new invitation"))
        assertTrue(attempt("Remote command did not complete", true).contains("Verify access"))
        assertFalse(attempt("DENIED", false).contains("invitation has been used"))

        // Local key creation can fail before the invitation reaches the helper.
        val flow = CloudEnrollment(keys, parse = { ticket })
        flow.scan(byteArrayOf(1))
        every { ticket.redeem(true, "Tablet", any()) } answers {
            thirdArg<(OwnerJoin) -> OwnerDevice>()(ticket)
        }
        flow.redeem(true, "Tablet") { _, _ ->
            requireCloudHardware(android.security.keystore.KeyProperties.SECURITY_LEVEL_SOFTWARE)
            device
        }
        assertEquals(cloudText(R.string.cl_setup_hardware_required), flow.message)
    }

    @Test fun cancellationConflictKeepsTrackingUntilRefreshConfirmsTheDeviceJoined() = runBlocking {
        val binding = Binding("books.example", 22, "reader", "SHA256:" + "A".repeat(43), "/books", id())
        val owner = OwnerDevice(binding, id(), "1-2", id(), key())
        val invite = id()
        val saved = EnrollmentRecord(owner, verified = true, invitationId = invite)
        var record = saved
        val keys = mockk<EnrollmentKeys>()
        val signer = mockk<OwnerEnrollment>()
        every { keys.read() } answers { record }
        every { keys.owner(owner) } returns signer
        every { keys.save(saved, saved.copy(invitationId = null)) } answers { record = secondArg() }
        every { signer.cancel(invite) } throws SetupFailure("CONFLICT")
        val confirmed = mockk<OwnerInvitation>()
        every { confirmed.invitationId } returns invite
        every { confirmed.state } returns LinkState.CONFIRMED
        every { signer.status(invite) } returns confirmed
        val flow = CloudEnrollment(keys)
        flow.cancel()
        assertEquals(invite, flow.invitationId)
        assertTrue(requireNotNull(flow.message).contains("Check invitation"))
        flow.refresh()
        assertNull(flow.invitationId)
        assertNull(flow.message)
        assertEquals(LinkState.CONFIRMED, flow.invitation?.state)
    }

    @Test fun issuingAgainChecksTheSavedDeviceTicketBeforeWritingAnotherId() = runBlocking {
        val binding = Binding("books.example", 22, "reader", "SHA256:" + "A".repeat(43), "/books", id())
        val owner = OwnerDevice(binding, id(), "1-2", id(), key())
        val old = id()
        var record = EnrollmentRecord(owner, verified = true, invitationId = old)
        val keys = mockk<EnrollmentKeys>()
        val signer = mockk<OwnerEnrollment>()
        every { keys.read() } answers { record }
        every { keys.owner(owner) } returns signer
        every { keys.save(any(), any()) } answers {
            assertEquals(record, firstArg<EnrollmentRecord>())
            record = secondArg()
        }
        val previous = mockk<OwnerInvitation>()
        every { signer.status(old) } returns previous
        every { previous.state } returns LinkState.ISSUED
        val flow = CloudEnrollment(keys)
        flow.issue(true) {}
        assertEquals(old, flow.invitationId)
        verify(exactly = 0) { keys.save(any(), any()) }
        every { previous.state } returns LinkState.CONFIRMED
        every { signer.issue(any(), true, true, any()) } answers {
            val next = firstArg<String>()
            assertEquals(next, record.invitationId)
            mockk<OwnerInvitation> {
                every { invitationId } returns next
                every { state } returns LinkState.ISSUED
            }
        }
        flow.issue(true) {}
        assertNull(flow.message)
        assertNotNull(flow.invitationId)
        assertNotEquals(old, flow.invitationId)
    }

    @Test fun newReaderNeedsAValidPersonNameAndDefaultsToGuest() {
        assertEquals(ReaderRole.GUEST, ReaderDraft().role)
        assertFalse(ReaderDraft("   ").ready)
        assertFalse(ReaderDraft("A\nB").ready)
        assertTrue(ReaderDraft("é".repeat(32)).ready)
        assertFalse(ReaderDraft("é".repeat(33)).ready)
        assertEquals("Rosa", ReaderDraft("  Rosa  ").displayName)
    }

    @Test fun verifiedReaderReauthenticatesOnceAndMarksOnlyTheAttachedRevision() = runBlocking<Unit> {
        val context = RuntimeEnvironment.getApplication()
        val binding = Binding("books.example", 22, "reader", "SHA256:" + "A".repeat(43), "/books", id())
        val friend = ReaderDevice(binding, id(), "1-2", id(), "friend", key())
        val before = ReaderRecord(ReaderRequest(friend.publicData, "Tablet"), friend, true, id())
        val manager = friend.copy(role = "manager", accessRevision = 2)
        val updated = before.refreshed(manager)
        val state = ConnectionState(binding, Mode.RESTRICTED, rootId = friend.rootId, profileId = friend.profileId,
            readerRole = friend.role, accessRevision = 1, grantId = friend.grantId, grantFingerprint = friend.fingerprint,
            profileKey = "c".repeat(64))
        val ui = mockk<LibrarySftp>(relaxed = true)
        every { ui.remote.state } returns state
        every { ui.remote.provider } returns null
        val credentials = mockk<ReaderCredentials>()
        val old = mockk<ReaderEnrollment>()
        val fresh = mockk<ReaderEnrollment>()
        val live = mockk<ReaderDevice>()
        every { live.matches(state) } returns true
        every { live.accessRevision } returns 2L
        every { credentials.read() } returns before
        every { credentials.enrollment(before) } returns old
        every { old.verify() } returns live
        every { credentials.refreshAccess(before, live) } returns updated
        every { credentials.enrollment(updated) } returns fresh
        every { credentials.markVerified(updated) } returns updated
        val client = ui.client
        coEvery { client.connectReader(old) } throws UserAccessChanged()
        coEvery { client.connectReader(fresh) } returns Unit
        val links = ReaderLinks(context, ui, this, credentials)
        assertEquals(ReaderRole.MANAGER, links.login(interactive = false))
        assertEquals(manager, links.device)
        coVerify(exactly = 1) { client.connectReader(fresh) }
        verify(exactly = 1) { credentials.markVerified(updated) }
        verify(exactly = 0) { credentials.markVerified(before) }

        // A second change races the new login. Do not loop or mark the failed revision verified.
        coEvery { client.connectReader(fresh) } throws UserAccessChanged()
        val retry = ReaderLinks(context, ui, this, credentials)
        val failure = runCatching { retry.login(interactive = false) }.exceptionOrNull()
        assertTrue(failure is SetupFailure && failure.reason.contains("changed again"))
        coVerify(exactly = 2) { client.connectReader(fresh) }
        verify(exactly = 1) { credentials.markVerified(updated) }

        // Revocation ends the attempt before the grant can be refreshed.
        coEvery { client.connectReader(old) } throws SetupFailure("ACCESS_DENIED")
        val revoked = ReaderLinks(context, ui, this, credentials)
        assertEquals("ACCESS_DENIED", (runCatching { revoked.login(false) }.exceptionOrNull() as SetupFailure).reason)
        verify(exactly = 2) { old.verify() }
        coVerify(exactly = 2) { client.connectReader(fresh) }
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
        assertNull(reopened.pending)
        assertEquals(ReaderDraft(), reopened.review)
        assertTrue(reopened.hasSavedInvitation)
        assertTrue(reopened.tracks(plan.invitationId))
        reopened.openOwner(resume = true)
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
