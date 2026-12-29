package io.github.fpqc.doxa

import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import io.github.fpqc.doxa.cloudlibrary.v3.Binding
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerJoin
import io.github.fpqc.doxa.cloudlibrary.v4.ReaderDevice
import io.github.fpqc.doxa.cloudlibrary.v4.ReaderRequest
import java.util.Base64
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

/** A real pair of QR symbols and the same luminance decoder used by the offline camera. */
class ReaderLinkQrTest {
    private fun id() = UUID.randomUUID().toString()
    private fun request(): ReaderRequest {
        val pair = KeyPair.genKeyPair(JSch(), KeyPair.ECDSA, 256)
        return try {
            ReaderRequest(Base64.getEncoder().encodeToString(pair.publicKeyBlob), "Tablet · ספרים")
        } finally {
            pair.dispose()
        }
    }

    private fun scan(render: ((ByteArray) -> Unit) -> Unit): ByteArray {
        lateinit var code: CloudInviteCode
        lateinit var bytes: ByteArray
        render {
            bytes = it
            code = CloudInviteCode.encode(it)
        }
        assertTrue(bytes.all { it == 0.toByte() })
        val side = code.size * 5
        val rotated = code.use {
            ByteArray(side * side) { index ->
                if (code[index / side / 5, (side - 1 - index % side) / 5]) 0 else -1
            }
        }
        return try {
            requireNotNull(CloudInviteCode.scan(rotated, side))
        } finally {
            rotated.fill(0)
        }
    }

    private fun grant(request: ReaderRequest, role: String) = ReaderDevice(
        Binding("books.example", 2222, "reader", "SHA256:" + "A".repeat(43), "/books", id()),
        id(), "17-31", id(), role, request.publicData
    )

    @Test fun rotatedRequestAndApprovalRoundTripPreservesFingerprintAndSelectedRole() {
        val local = request()
        val submitted = scan(local::render)
        val scanned = ReaderRequest.parse(submitted)
        assertTrue(submitted.all { it == 0.toByte() })
        assertEquals(local, scanned)
        for (role in listOf("guest", "friend", "manager")) {
            val approved = grant(scanned, role)
            val approval = scan(approved::render)
            val result = ReaderDevice.parse(approval, local)
            assertTrue(approval.all { it == 0.toByte() })
            assertEquals(approved, result)
            assertEquals(local.fingerprint, result.fingerprint)
        }
    }

    @Test fun scannerRejectsWrongPhoneAndMixingEnrollmentSteps() {
        val local = request()
        val approval = grant(local, "friend")
        val mismatch = scan(approval::render)
        assertThrows(SetupFailure::class.java) { ReaderDevice.parse(mismatch, request()) }
        assertTrue(mismatch.all { it == 0.toByte() })
        assertThrows(SetupFailure::class.java) { ReaderRequest.parse(scan(approval::render)) }
        assertThrows(SetupFailure::class.java) { ReaderDevice.parse(scan(local::render), local) }
        assertThrows(SetupFailure::class.java) { OwnerJoin.parse(scan(local::render)) }
        assertThrows(SetupFailure::class.java) { OwnerJoin.parse(scan(approval::render)) }
    }
}
