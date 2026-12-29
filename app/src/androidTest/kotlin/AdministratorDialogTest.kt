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
    private val candidate = run {
        fun id() = UUID.randomUUID().toString()
        val binding = Binding("books.example", 2222, "reader", "SHA256:" + "A".repeat(43), "/library", id())
        val keys = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
        val pair = keys.generateKeyPair()
        val blob = publicBlob(pair.public)
        val owner = OwnerDevice(binding, id(), "1-2", id(), Base64.getEncoder().encodeToString(blob))
        val enrollment = OwnerEnrollment(owner, SshSigner(pair.private, blob))
        enrollment.requestAdministrator(Base64.getEncoder().encodeToString(publicBlob(keys.generateKeyPair().public)))
    }

    private var request by mutableStateOf<AdministratorRequest?>(null)
    private var verified by mutableStateOf(false)
    private var submitted by mutableStateOf(false)
    private var busy by mutableStateOf(false)
    private var approved: String? = null

    private fun show(approving: Boolean) {
        compose.setContent {
            MaterialTheme {
                AdministratorPanel(
                    approving, request, submitted, verified, busy, message = null, canAuthenticate = true,
                    onGenerate = { request = candidate },
                    onScan = { request = candidate },
                    onReset = { request = null },
                    onApprove = { approved = it; submitted = true },
                    onVerify = { verified = true },
                    onDismiss = {},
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
                assertEquals(candidate.device, scanned.device)
                assertEquals(candidate.publicData, scanned.publicData)
                assertEquals(candidate.fingerprint, scanned.fingerprint)
            }
        }
    }

    @Test fun scanRequiresExplicitGrantAndEndsWithVerificationOnOtherPhone() {
        show(approving = true)
        tap("Test full access")
        compose.onNodeWithText("This phone signed in with its Full-access key.").assertExists()
        tap("Scan administrator request")
        compose.onNodeWithText("reader@books.example:2222").assertExists()
        compose.onNodeWithText(candidate.device.grantId, substring = true).assertExists()
        compose.onNodeWithText("full shell access", substring = true, ignoreCase = true).assertExists()
        compose.onNodeWithText("nobody else is editing", substring = true).assertExists()
        compose.runOnIdle { assertNull(approved); busy = true }
        compose.onNodeWithText("Grant full SSH access").assertIsNotEnabled()
        compose.runOnIdle { busy = false }
        tap("Grant full SSH access")
        compose.onNodeWithText("Verify on the new phone").assertIsDisplayed()
        compose.onNodeWithText("Full access verified").assertDoesNotExist()
        compose.onNodeWithText("Grant full SSH access").assertDoesNotExist()
        compose.runOnIdle { assertEquals(candidate.fingerprint, approved) }
    }

    @Test fun newPhoneShowsItsOwnCodeAndWaitsForSignIn() {
        show(approving = false)
        tap("Generate request")
        compose.onNodeWithContentDescription("Administrator request. Scan on the administrator’s phone.")
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("10 minutes", substring = true).assertExists()
        compose.onNodeWithText("Grant full SSH access").assertDoesNotExist()
        compose.onNodeWithText("Full access verified").assertDoesNotExist()
        tap("Verify full access")
        compose.onNodeWithText("Full access verified").assertIsDisplayed()
        compose.onNodeWithText("Generate request").assertDoesNotExist()
        compose.onNodeWithText("Verify full access").assertDoesNotExist()
    }
}
