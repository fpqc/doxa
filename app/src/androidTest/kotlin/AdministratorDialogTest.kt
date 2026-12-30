package io.github.fpqc.doxa

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import io.github.fpqc.doxa.cloudlibrary.SshSigner
import io.github.fpqc.doxa.cloudlibrary.v3.Binding
import io.github.fpqc.doxa.cloudlibrary.v4.*
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/** Public QR and UI callbacks only. No device keys, camera, sign-in or SSH connection. */
class AdministratorDialogTest {
    @get:Rule val compose = createComposeRule()
    private val exchange = run {
        fun id() = UUID.randomUUID().toString()
        val binding = Binding("books.example", 2222, "reader", "SHA256:" + "A".repeat(43), "/library", id())
        val keys = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
        val pair = keys.generateKeyPair()
        val blob = publicBlob(pair.public)
        val owner = OwnerDevice(binding, id(), "1-2", id(), Base64.getEncoder().encodeToString(blob))
        val enrollment = OwnerEnrollment(owner, SshSigner(pair.private, blob))
        fun newKey() = Base64.getEncoder().encodeToString(publicBlob(keys.generateKeyPair().public))
        val issuer = OwnerDevice(binding, owner.profileId, owner.rootId, id(), newKey())
        val challenge = OwnerKeyInvitation.create(issuer, linkedUpgrade = true)
        challenge to enrollment.requestAdministrator(newKey(), challenge)
    }

    private val candidate = exchange.second
    private var invitation by mutableStateOf<OwnerKeyInvitation?>(null)
    private var request by mutableStateOf<AdministratorRequest?>(null)
    private var verified by mutableStateOf(false)
    private var submitted by mutableStateOf(false)
    private var busy by mutableStateOf(false)
    private var approved: String? = null

    private fun show(approving: Boolean) {
        if (approving) invitation = exchange.first
        compose.setContent {
            MaterialTheme {
                AdministratorPanel(
                    approving, request, submitted, verified, busy, message = null, canAuthenticate = true,
                    onGenerate = { request = candidate },
                    onScan = { if (approving) request = candidate else invitation = exchange.first },
                    onReset = { request = null },
                    onApprove = { approved = it; submitted = true },
                    onVerify = { verified = true },
                    onDismiss = {}, invitation = invitation, pending = false,
                )
            }
        }
    }

    private fun tap(label: String) = compose.onNodeWithText(label).performScrollTo().performClick()

    @Test fun signedRequestSurvivesTheQrCodec() {
        candidate.render { frame ->
            CloudInviteCode.encode(frame).use { code ->
                val side = 6 * code.size
                val pixels = ByteArray(side * side) { i -> if (code[i % side / 6, i / side / 6]) 0 else -1 }
                val scanned = AdministratorRequest.parse(requireNotNull(CloudInviteCode.scan(pixels, side)))
                scanned.checkInvitation(exchange.first)
                assertEquals(candidate.device, scanned.device)
                assertEquals(candidate.publicData, scanned.publicData)
                assertEquals(candidate.fingerprint, scanned.fingerprint)
            }
        }
    }

    @Test fun scanRequiresExplicitGrantAndEndsWithVerificationOnOtherPhone() {
        show(approving = true)
        compose.onNodeWithContentDescription("Owner invitation. Scan on the linked phone.").assertExists()
        tap("Verify Owner key")
        compose.onNodeWithText("This phone signed in with its Owner key.").assertExists()
        tap("Scan key request")
        compose.onNodeWithText("reader@books.example:2222").assertExists()
        compose.onNodeWithText(candidate.device.grantId, substring = true).assertExists()
        compose.onNodeWithText(cloudText(R.string.cl_enroll_full_warning)).assertExists()
        compose.onNodeWithText("does not remove SSH access", substring = true).assertExists()
        compose.onNodeWithText("nobody else is editing", substring = true).assertExists()
        compose.runOnIdle { assertNull(approved); busy = true }
        val authorize = compose.onNode(hasText("Authorize full SSH access") and hasClickAction())
        authorize.assertIsNotEnabled()
        compose.runOnIdle { busy = false }
        authorize.performScrollTo().performClick()
        compose.onNodeWithText("Verify on the new phone").assertIsDisplayed()
        compose.onNodeWithText("Owner key verified").assertDoesNotExist()
        compose.onNodeWithText("Authorize full SSH access").assertDoesNotExist()
        compose.runOnIdle { assertEquals(candidate.fingerprint, approved) }
    }

    @Test fun newPhoneShowsItsOwnCodeAndWaitsForSignIn() {
        show(approving = false)
        compose.onNodeWithText("Generate request").assertDoesNotExist()
        tap("Scan invitation")
        tap("Generate request")
        compose.onNodeWithContentDescription("Owner key request. Scan on the phone with an Owner key.")
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("10 minutes", substring = true).assertExists()
        compose.onNodeWithText("Authorize full SSH access").assertDoesNotExist()
        compose.onNodeWithText("Owner key verified").assertDoesNotExist()
        tap("Verify Owner key")
        compose.onNodeWithText("Owner key verified").assertIsDisplayed()
        compose.onNodeWithText("Generate request").assertDoesNotExist()
        compose.onNodeWithText("Verify Owner key").assertDoesNotExist()
    }
}
