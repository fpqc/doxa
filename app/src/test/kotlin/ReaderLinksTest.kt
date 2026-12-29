package io.github.fpqc.doxa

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

    @Test fun separateRequestsRestoreOnlyTheOriginalPlanAfterRestart() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("cloud_owner_v4", Context.MODE_PRIVATE)
        val binding = Binding("books.example", 22, "reader", "SHA256:" + "A".repeat(43), "/books", id())
        val owner = OwnerDevice(binding, id(), "1-2", id(), key())
        val request = ReaderRequest(key(), "Tablet")
        val status = OwnerStatus(binding, owner.profileId, owner.rootId, 6, true)
        val plan = ReaderAssignment.create(status, request, "friend")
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
        assertEquals(plan, link.assignment)
        link.setAside()
        assertNull(link.assignment)
        val reopened = ReaderLinks(context, ui, this)
        reopened.openOwner()
        val other = ReaderRequest(key(), "Tablet")
        other.render(reopened::scanRequest)
        assertEquals(other, reopened.request)
        assertNull(reopened.assignment)
        request.render(reopened::scanRequest)
        assertEquals(plan, reopened.assignment)
        assertNull(reopened.device)
        reopened.setAside()
        reopened.forgetApproval(owner.grantId)
        assertFalse(prefs.all.keys.any { it.startsWith(slot) })
    }
}
