package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.UntrustedServer
import io.github.fpqc.doxa.cloudlibrary.v3.Binding
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import io.github.fpqc.doxa.cloudlibrary.v4.LinkCandidate
import io.github.fpqc.doxa.cloudlibrary.v4.LinkState
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerBootstrap
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerStatus
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerDevice
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerEnrollment
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerInvitation
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerJoin
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class CloudEnrollmentTest : CloudTextFixture() {
    private fun id() = UUID.randomUUID().toString()
    private val binding = Binding("example.org", 22, "reader", "SHA256:" + "A".repeat(43), "/books", id())
    private val profile = id()
    private val root = "17-31"
    private val invite = id()
    private val signer = mockk<OwnerEnrollment>()
    private val owner = OwnerDevice(binding, profile, root, id(), Base64.getEncoder().encodeToString(
        publicBlob(KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair().public)
    ))
    private val candidate = LinkCandidate(id(), "SHA256:" + "E".repeat(43), "Phone")

    private inner class Keys(var record: EnrollmentRecord? = null) : EnrollmentKeys {
        var unreadable = false
        var creations = 0
        override fun read(): EnrollmentRecord? {
            check(!unreadable)
            return record
        }
        override fun create(binding: Binding, profileId: String, rootId: String, claimId: String?, claimLabel: String?): OwnerDevice {
            creations++
            check(record == null && binding == owner.binding && profileId == profile && rootId == root)
            record = EnrollmentRecord(owner, claimId = claimId, claimLabel = claimLabel)
            return owner
        }
        override fun createRecovery(binding: Binding, profileId: String, rootId: String, label: String): OwnerDevice {
            val device = create(binding, profileId, rootId, null, null)
            record = requireNotNull(record).copy(recoveryLabel = label)
            return device
        }
        override fun save(before: EnrollmentRecord, after: EnrollmentRecord) {
            check(record == before)
            record = after
        }
        override fun owner(device: OwnerDevice): OwnerEnrollment {
            check(device == owner)
            return signer
        }
        override fun forget(record: EnrollmentRecord) {
            check(record == this.record)
            this.record = null
        }
    }

    private val active get() = OwnerStatus(binding, profile, root, 6L, true)

    @Test fun lostRecoveryReplyReusesTheSameKeyUntilRestrictedVerification() = runTest {
        val keys = Keys()
        val admin = mockk<OwnerBootstrap>()
        val state = active
        val pairs = mutableListOf<OwnerDevice>()
        every { admin.recover(state, owner, "New phone", true) } throws IOException("lost reply")
        val failure = runCatching {
            admin.recoverPhone(state, CloudEnrollment(keys), "New phone", true, false, {}) { pairs.add(it) }
        }.exceptionOrNull()
        assertTrue(failure is SetupFailure)
        assertTrue((failure as SetupFailure).reason.contains("Set up with SSH"))
        val pending = requireNotNull(keys.record)
        assertEquals("New phone", pending.recoveryLabel)
        assertFalse(pending.verified)
        keys.record = Json.decodeFromString<EnrollmentRecord>(Json.encodeToString(pending))
        val retry = CloudEnrollment(keys)
        every { admin.recover(state, owner, "New phone", true) } returns state
        admin.recoverPhone(state, retry, "New phone", true, false, {}) { pairs.add(it) }
        assertEquals(1, keys.creations)
        assertEquals(listOf(owner, owner), pairs)
        verify(exactly = 2) { admin.recover(state, owner, "New phone", true) }
        verify(exactly = 0) { admin.enableLinks(any(), any(), any()) }
        every { signer.verify() } throws IOException("offline")
        retry.verify()
        assertFalse(retry.verified)
        assertEquals("New phone", retry.recoveryLabel)
        every { signer.verify() } returns Unit
        retry.verify()
        assertTrue(CloudEnrollment(keys).verified)
        assertNull(keys.record?.recoveryLabel)
    }

    @Test fun recoveryNeedsConsentCleanGateAndTheOriginalIdentity() = runTest {
        val keys = Keys()
        val admin = mockk<OwnerBootstrap>()
        suspend fun denied(state: OwnerStatus = active, name: String = "Phone", approved: Boolean = true) {
            val error = runCatching {
                admin.recoverPhone(state, CloudEnrollment(keys), name, approved, false, {}) { fail() }
            }.exceptionOrNull()
            assertTrue(error is SetupFailure)
        }
        denied(approved = false)
        denied(active.copy(gated = false))
        denied(active.copy(revision = 7L))
        denied(name = " ")
        denied(name = "a\nb")
        denied(name = "é".repeat(33))
        assertTrue(validRecoveryLabel("é".repeat(32)))
        assertEquals(0, keys.creations)
        keys.record = EnrollmentRecord(owner, recoveryLabel = "Phone")
        denied(name = "Other")
        denied(active.copy(rootId = "2-9"))
        denied(active.copy(profileId = id()))
        denied(active.copy(binding = binding.copy(libraryId = id())))
        keys.record = EnrollmentRecord(owner, claimId = invite, claimLabel = "Phone")
        denied()
        keys.record = EnrollmentRecord(owner, verified = true)
        denied()
        assertEquals(0, keys.creations)
        verify(exactly = 0) { admin.recover(any(), any(), any(), any()) }
    }

    @Test fun recoveryRechecksAuthorizationAndOnlyEnablesLinksWithConsent() = runTest {
        val keys = Keys()
        val admin = mockk<OwnerBootstrap>()
        val link = CloudEnrollment(keys)
        var checks = 0
        val error = runCatching {
            admin.recoverPhone(active, link, "Phone", true, true, {
                if (++checks > 1) throw SetupFailure("Expired")
            }) { fail() }
        }.exceptionOrNull()
        assertTrue(error is SetupFailure)
        verify(exactly = 0) { admin.enableLinks(any(), any(), any()) }
        verify(exactly = 0) { admin.recover(any(), any(), any(), any()) }
        val updated = active.copy(revision = 8L)
        every { admin.enableLinks(active, true, true) } returns updated
        every { admin.recover(updated, owner, "Phone", true) } returns updated
        admin.recoverPhone(active, link, "Phone", true, true, {}) { assertEquals(owner, it) }
        verify(exactly = 1) { admin.recover(updated, owner, "Phone", true) }
        assertFalse(link.verified)
    }

    private fun ticket() = mockk<OwnerJoin>(relaxUnitFun = true) {
        every { binding } returns this@CloudEnrollmentTest.binding
        every { profileId } returns profile
        every { rootId } returns root
        every { invitationId } returns invite
        every { expiresAtMillis } returns 1000L
        every { role } returns "manager"
        every { ownerProfile } returns true
        every { singleScan } returns true
    }

    private fun reply(desiredState: LinkState, id: String = invite) = mockk<OwnerInvitation> {
        every { invitationId } returns id
        every { state } returns desiredState
        every { expiresAtMillis } returns 1000L
        every { singleScan } returns true
        every { candidate } returns this@CloudEnrollmentTest.candidate
    }

    @Test fun manualSetupRequiresConsentThenFreshVerification() = runTest {
        val keys = Keys()
        val flow = CloudEnrollment(keys)
        flow.prepare(binding, profile, root, approved = false)
        assertNull(flow.device)
        flow.prepare(binding, profile, root, approved = true)
        flow.prepare(binding, profile, root, approved = true)
        assertEquals(1, keys.creations)
        flow.issue(true) { fail() }
        assertNull(flow.invitationId)
        assertFalse(flow.verified)
        every { signer.verify() } returns Unit
        flow.verify()
        assertTrue(CloudEnrollment(keys).verified)
        verify(exactly = 1) { signer.verify() }
        verify(exactly = 0) { signer.issue(any(), any(), any(), any()) }
    }

    @Test fun readerInvitationsCannotCreateAnOwnerEnrollment() = runTest {
        for (role in listOf("guest", "friend", "manager")) {
            val keys = Keys()
            val ticket = ticket()
            every { ticket.role } returns role
            every { ticket.ownerProfile } returns false
            every { ticket.redeem(true, "Phone", any()) } answers {
                thirdArg<(OwnerJoin) -> OwnerDevice>()(ticket)
            }
            val flow = CloudEnrollment(keys, { ticket }, { 1L })
            flow.scan(byteArrayOf(1))
            assertEquals(role, flow.offer?.role)
            assertEquals(false, flow.offer?.ownerProfile)
            var submitted = false
            flow.redeem(true, "Phone") { offer, name ->
                assertSame(ticket, offer)
                assertEquals("Phone", name)
                submitted = true
                owner
            }
            assertTrue(submitted)
            assertNull(flow.device)
            assertNull(flow.message)
            assertFalse(flow.verified)
            assertEquals(0, keys.creations)
        }
    }

    @Test fun oneScanVerifiesThePermanentDeviceKeyWithoutOverwritingIt() = runTest {
        val keys = Keys()
        val ticket = ticket()
        every { ticket.redeem(true, "Phone", any()) } answers {
            thirdArg<(OwnerJoin) -> OwnerDevice>()(ticket)
        }
        val flow = CloudEnrollment(keys, { ticket }, { 1L })
        flow.scan(byteArrayOf(1))
        every { signer.verify() } returns Unit
        flow.redeem(true, "Phone")
        assertNull(flow.message)
        assertEquals(owner, flow.device)
        assertTrue(flow.verified)
        assertNull(flow.claimLabel)
        verify(exactly = 1) { signer.verify() }
        val another = byteArrayOf(9)
        flow.scan(another)
        assertArrayEquals(ByteArray(1), another)
        assertNull(flow.offer)
        assertEquals(1, keys.creations)
        verify(exactly = 1) { ticket.close() }
    }

    @Test fun lostIssueReplyLeavesOnlyPublicIdAndCanBeCancelledAfterRestart() = runTest {
        val keys = Keys(EnrollmentRecord(owner, verified = true))
        val flow = CloudEnrollment(keys)
        var issued: String? = null
        every { signer.issue(any(), true, true, any()) } answers {
            issued = firstArg<String>()
            assertEquals(issued, keys.record?.invitationId)
            throw IOException("never show private details")
        }
        flow.issue(false) { fail() }
        assertNull(flow.invitationId)
        flow.issue(true) { fail() }
        val id = requireNotNull(issued)
        assertEquals(id, flow.invitationId)
        assertFalse(requireNotNull(flow.message).contains("private details"))
        val record = Json.decodeFromString<EnrollmentRecord>(Json.encodeToString(keys.record!!))
        assertEquals(EnrollmentRecord(owner, verified = true, invitationId = id), record)
        val restarted = CloudEnrollment(keys)
        restarted.issue(true) { fail() }
        verify(exactly = 1) { signer.issue(any(), any(), any(), any()) }
        every { signer.cancel(id) } returns reply(LinkState.CANCELLED, id)
        restarted.cancel()
        assertNull(restarted.invitationId)
        assertEquals(LinkState.CANCELLED, restarted.invitation?.state)
    }

    @Test fun offlineIssueAndDeniedLookupsRequireExplicitLocalForgetBeforeReissuing() = runTest {
        val original = EnrollmentRecord(owner, verified = true)
        val keys = Keys(original)
        every { signer.issue(any(), true, true, any()) } throws IOException("Offline before invite")
        CloudEnrollment(keys).issue(true) { fail() }
        val id = requireNotNull(keys.record?.invitationId)
        val reopened = CloudEnrollment(keys)
        every { signer.status(id) } throws SetupFailure("DENIED")
        every { signer.cancel(id) } throws SetupFailure("DENIED")
        repeat(2) {
            reopened.refresh()
            reopened.cancel()
            assertEquals(id, reopened.invitationId)
        }
        reopened.forgetInvitation(id, confirmed = false)
        reopened.forgetInvitation(UUID.randomUUID().toString(), confirmed = true)
        reopened.issue(true) { fail() }
        assertEquals(original.copy(invitationId = id), keys.record)
        verify(exactly = 1) { signer.issue(any(), true, true, any()) }

        reopened.forgetInvitation(id, confirmed = true)
        assertEquals(original, keys.record)
        assertNull(reopened.invitation)
        verify(exactly = 2) { signer.cancel(id) }
        val next = CloudEnrollment(keys)
        every { signer.issue(any(), true, true, any()) } answers { reply(LinkState.ISSUED, firstArg<String>()) }
        next.issue(true) {}
        assertEquals(LinkState.ISSUED, next.invitation?.state)
        assertNotEquals(id, requireNotNull(next.invitationId))
        assertEquals(owner, next.device)
        verify(exactly = 2) { signer.issue(any(), true, true, any()) }
    }

    @Test fun staleForgetCannotRemoveAReplacementInvitation() = runTest {
        val original = EnrollmentRecord(owner, verified = true, invitationId = invite)
        val keys = Keys(original)
        val stale = CloudEnrollment(keys)
        val replacement = original.copy(invitationId = id())
        keys.record = replacement
        stale.forgetInvitation(invite, confirmed = true)
        assertEquals(replacement, keys.record)
        assertEquals(replacement.invitationId, stale.invitationId)
        verify(exactly = 0) { signer.cancel(any()) }
    }

    @Test fun previousApprovalCodesAreDiscardedBeforeConnecting() = runTest {
        val keys = Keys()
        val old = ticket()
        every { old.singleScan } returns false
        val flow = CloudEnrollment(keys, { old }, { 1L })
        flow.scan(byteArrayOf(1))
        flow.redeem(true, "Phone")
        assertNull(flow.offer)
        assertNull(flow.device)
        assertNotNull(flow.message)
        verify(exactly = 1) { old.close() }
        verify(exactly = 0) { old.redeem(any(), any(), any()) }
    }

    @Test fun refreshShowsTheCompletedLinkWithoutASecondApproval() = runTest {
        val keys = Keys(EnrollmentRecord(owner, verified = true, invitationId = invite))
        val flow = CloudEnrollment(keys)
        every { signer.status(invite) } returns reply(LinkState.CONFIRMED)
        flow.refresh()
        assertNull(flow.invitationId)
        assertEquals(LinkState.CONFIRMED, flow.invitation?.state)
        verify(exactly = 0) { signer.confirm(any(), any(), any()) }
    }

    @Test fun singleUseDisplayForgetsTheSymbolOnDismissalOrIfBackgrounded() = runTest {
        val display = InvitationDisplay { 999L }
        suspend fun draw() = display.show { render ->
            render(byteArrayOf(0, 0, 0, 1, 65, 66))
            reply(LinkState.ISSUED)
        }
        draw()
        assertNull(display.code)
        display.active = true
        draw()
        val qr = requireNotNull(display.code)
        assertTrue((0 until qr.size).any { x -> (0 until qr.size).any { y -> qr[x, y] } })
        display.clear()
        assertNull(display.code)
        for (x in 0 until qr.size) for (y in 0 until qr.size) assertFalse(qr[x, y])
    }

    @Test fun returningToTheScreenCannotRedisplayAnInterruptedOrExpiredInvitation() = runTest {
        var clock = 999L
        val display = InvitationDisplay { clock }.apply { active = true }
        suspend fun issue(beforeReply: () -> Unit) = display.show { render ->
            render(byteArrayOf(0, 0, 0, 1, 65, 66))
            beforeReply()
            reply(LinkState.ISSUED)
        }
        issue {
            display.active = false
            display.clear()
            display.active = true
        }
        assertNull(display.code)
        issue { clock = 1000L }
        assertNull(display.code)
    }

    @Test fun scanIsOfflineRejectsDuplicatesAndDisposesSecretsOnDismissalOrExpiry() = runTest {
        val keys = Keys()
        val ticket = ticket()
        var clock = 999L
        var scans = 0
        val flow = CloudEnrollment(keys, {
            scans++
            ticket
        }, { clock })
        val frame = byteArrayOf(4, 3, 2, 1)
        flow.scan(frame)
        assertArrayEquals(ByteArray(4), frame)
        assertEquals(binding, flow.offer?.binding)
        val duplicate = byteArrayOf(7)
        flow.scan(duplicate)
        assertArrayEquals(ByteArray(1), duplicate)
        assertEquals(1, scans)
        flow.redeem(true, "é".repeat(33))
        assertNotNull(flow.offer)
        clock++
        flow.redeem(true, "Phone")
        assertNull(flow.offer)
        flow.scan(byteArrayOf(1))
        assertNull(flow.offer)
        clock--
        flow.scan(byteArrayOf(2))
        flow.redeem(false, "Phone")
        flow.scan(byteArrayOf(3))
        flow.close()
        verify(exactly = 4) { ticket.close() }
        verify(exactly = 0) { ticket.redeem(any(), any(), any()) }
        assertEquals(0, keys.creations)
    }

    @Test fun invalidFrameOrChangedPinNeverCreatesADevice() = runTest {
        val keys = Keys()
        val invalid = byteArrayOf(9, 8, 7)
        CloudEnrollment(keys).scan(invalid)
        assertArrayEquals(ByteArray(3), invalid)
        val ticket = ticket()
        every { ticket.redeem(any(), any(), any()) } throws UntrustedServer("different")
        val flow = CloudEnrollment(keys, { ticket }, { 1L })
        flow.scan(byteArrayOf(1))
        flow.redeem(true, "Phone")
        assertNull(flow.offer)
        assertNull(flow.device)
        assertTrue(requireNotNull(flow.message).contains("server fingerprint", ignoreCase = true))
        assertEquals(0, keys.creations)
        verify(exactly = 1) { ticket.close() }
    }

    @Test fun permanentKeySurvivesLostClaimButAccessNeedsSeparateVerification() = runTest {
        val keys = Keys()
        val ticket = ticket()
        every { ticket.redeem(true, "Phone", any()) } answers {
            thirdArg<(OwnerJoin) -> OwnerDevice>()(ticket)
            assertEquals(EnrollmentRecord(owner, claimId = invite, claimLabel = "Phone"), keys.record)
            throw IOException()
        }
        val flow = CloudEnrollment(keys, { ticket }, { 1L })
        flow.scan(byteArrayOf(1))
        flow.redeem(true, "Phone")
        assertNull(flow.offer)
        assertFalse(flow.verified)
        verify(exactly = 1) { ticket.close() }
        val reopened = CloudEnrollment(keys)
        assertEquals(owner, reopened.device)
        assertEquals("Phone", reopened.claimLabel)
        every { signer.verify() } throws IOException()
        reopened.verify()
        assertFalse(reopened.verified)
        every { signer.verify() } returns Unit
        reopened.verify()
        assertTrue(reopened.verified)
        assertNull(keys.record?.claimId)
        assertEquals(1, keys.creations)
    }

    @Test fun unreadableRecordCannotBeOverwrittenAndLocalDeletionIsExplicit() = runTest {
        val record = EnrollmentRecord(owner, verified = true, invitationId = invite)
        val keys = Keys(record).apply { unreadable = true }
        val flow = CloudEnrollment(keys, { error("No scan while unreadable") })
        flow.clearMessage()
        assertNotNull(flow.message)
        flow.prepare(binding, profile, root, true)
        flow.forget(true)
        flow.scan(byteArrayOf(1))
        assertEquals(0, keys.creations)
        assertEquals(record, keys.record)
        keys.unreadable = false
        val reopened = CloudEnrollment(keys)
        reopened.forget(false)
        assertEquals(record, keys.record)
        reopened.forget(true)
        assertNull(keys.record)
        verify(exactly = 0) { signer.cancel(any()) }
    }

    @Test fun ownerAliasBindsProfileRootGrantAndEndpointSeparatelyFromV3() {
        val grant = owner.grantId
        val alias = ownerAlias(binding, profile, root, grant)
        assertNotEquals(alias, ownerAlias(binding.copy(host = "other"), profile, root, grant))
        assertNotEquals(alias, ownerAlias(binding, id(), root, grant))
        assertNotEquals(alias, ownerAlias(binding, profile, "17-32", grant))
        assertNotEquals(alias, ownerAlias(binding, profile, root, id()))
        assertNotEquals(alias, cloudSshAlias(binding, "RESTRICTED:$grant"))
    }
}
