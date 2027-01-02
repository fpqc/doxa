package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v3.Binding
import io.github.fpqc.doxa.cloudlibrary.v3.Mode
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerDevice
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class PublicKeyFileTest {
    private fun id() = UUID.randomUUID().toString()
    private val binding = Binding("books.example", 22, "reader", "SHA256:" + "A".repeat(43), "/books", id())
    private val publicData = KeyPairGenerator.getInstance("EC").run {
        initialize(ECGenParameterSpec("secp256r1"))
        Base64.getEncoder().encodeToString(publicBlob(generateKeyPair().public))
    }

    @Test fun manualAndLinkedKeysRetainTheExactLineAndOneLf() {
        val full = CloudKey(binding, id(), Mode.SHELL, publicData, "test")
        val linked = full.copy(requestedBy = id())
        val sftp = full.copy(purpose = Mode.SFTP)
        val owner = OwnerDevice(binding, id(), "1-2", id(), publicData)
        val lines = listOf(
            full.line() to "doxa-full-${full.id}.pub",
            linked.line() to "doxa-admin-${linked.requestedBy}.pub",
            sftp.line() to "doxa-device-${sftp.id}.pub",
            owner.line("/home/reader") to "doxa-device-${owner.grantId}.pub",
        )
        for ((line, expectedName) in lines) {
            val file = PublicKeyFile(line)
            assertEquals(expectedName, file.name)
            val labeled = line + " Doxa: reader - Pixel_8 - libre - debug - Owner"
            assertEquals(expectedName, PublicKeyFile(labeled).name)
            assertEquals(labeled + "\n", PublicKeyFile(labeled).bytes.decodeToString())
            assertArrayEquals((line + "\n").encodeToByteArray(), file.bytes)
            assertEquals(file.tag, PublicKeyFile(line).tag)
        }
        assertNotEquals(PublicKeyFile(owner.line("/home/reader")).tag, PublicKeyFile(owner.line("/srv/reader")).tag)
    }

    @Test fun importedRsaLineAlsoKeepsTheOriginalOptions() {
        val rsa = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val rsaData = Base64.getEncoder().encodeToString(publicBlob(rsa.public))
        val line = CloudKey(binding, id(), Mode.SHELL, rsaData, "test").line()
        assertTrue(line.startsWith("restrict ssh-rsa "))
        assertEquals(line + "\n", PublicKeyFile(line).bytes.decodeToString())
    }

    @Test fun neverExportMultipleLinesPrivateKeyTextOrUnsafeFilenames() {
        val key = CloudKey(binding, id(), Mode.SHELL, publicData, "test")
        val line = key.line()
        for (invalid in listOf("", "-----BEGIN PRIVATE KEY-----", "$line\n$line", "\r$line", "$line\n", "$line\u0000",
            line.replace(publicData, "-----BEGIN PRIVATE KEY-----"), "$line/../other",
            line.replace("doxa-full-", "../"), line.replace("doxa-full-", "doxa-other-"))) {
            assertTrue(runCatching { PublicKeyFile(invalid) }.exceptionOrNull() is IllegalArgumentException)
        }
    }
}
