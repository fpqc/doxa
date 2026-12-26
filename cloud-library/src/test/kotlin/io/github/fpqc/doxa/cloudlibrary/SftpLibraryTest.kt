package io.github.fpqc.doxa.cloudlibrary

import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import io.github.fpqc.doxa.cloudlibrary.v3.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.atomic.AtomicInteger

class SftpLibraryTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun privateKeyLoginChecksHostWithoutPasswordFallback() {
        val server = SshServer.setUpDefaultServer()
        server.host = "127.0.0.1"
        server.port = 0
        server.keyPairProvider = SimpleGeneratorHostKeyProvider(temp.root.resolve("key-host").toPath())
        val root = temp.newFolder()
        root.resolve("books").mkdir()
        server.fileSystemFactory = VirtualFileSystemFactory(root.toPath())
        server.subsystemFactories = listOf(SftpSubsystemFactory.Builder().build())
        val key = com.jcraft.jsch.KeyPair.genKeyPair(com.jcraft.jsch.JSch(), com.jcraft.jsch.KeyPair.RSA, 2048)
        val plain = java.io.ByteArrayOutputStream().also { key.writePrivateKey(it) }.toByteArray()
        val locked = java.io.ByteArrayOutputStream().also { key.writePrivateKey(it, "secret".encodeToByteArray()) }.toByteArray()
        val expected = java.io.ByteArrayOutputStream().also { key.writePublicKey(it, "test") }.toString()
        val attempts = AtomicInteger()
        server.setPublickeyAuthenticator { user, presented, _ ->
            attempts.incrementAndGet()
            user == "reader" && expected.startsWith(org.apache.sshd.common.config.keys.PublicKeyEntry.toString(presented))
        }
        server.start()
        try {
            fun login(pin: String?, secret: String, bytes: ByteArray) =
                SftpLibrary("127.0.0.1", server.port, "reader", "/books", pin, secret, bytes)
                    .prepareRemote(HelperBundle { error("No asset access") }, TransferQueue())
                    .use { it.propose(Mode.SFTP).warning }
            val pin = assertThrows(UntrustedServer::class.java) { login(null, "", plain) }.fingerprint
            assertEquals(0, attempts.get())
            assertTrue(login(pin, "", plain))
            assertTrue(login(pin, "secret", locked))
            assertThrows(com.jcraft.jsch.JSchException::class.java) { login(pin, "incorrect", locked) }
        } finally {
            server.stop(true)
            key.dispose()
        }
    }

    @Test fun invalidPathsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { SftpLibrary("localhost", 22, "reader", "/../", null, "") }
    }
}
