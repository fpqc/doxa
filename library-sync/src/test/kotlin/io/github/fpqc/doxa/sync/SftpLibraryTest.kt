package io.github.fpqc.doxa.sync

import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

class SftpLibraryTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun loopbackTransfersAndRejectsUntrustedOrCorruptData() {
        val root = temp.newFolder()
        val password = UUID.randomUUID().toString()
        val logins = AtomicInteger()
        val server = SshServer.setUpDefaultServer()
        server.host = "127.0.0.1"
        server.port = 0
        server.keyPairProvider = SimpleGeneratorHostKeyProvider(temp.root.resolve("host").toPath())
        server.fileSystemFactory = VirtualFileSystemFactory(root.toPath())
        server.subsystemFactories = listOf(SftpSubsystemFactory.Builder().build())
        server.setPasswordAuthenticator { user, secret, _ ->
            logins.incrementAndGet()
            user == "reader" && secret == password
        }
        server.start()
        try {
            fun client(key: String?) = SftpLibrary("127.0.0.1", server.port, "reader", "/", key, password)
            val fingerprint = assertThrows(UntrustedServer::class.java) { client(null).connect { it.catalog() } }.fingerprint
            assertThrows(UntrustedServer::class.java) { client("other").connect { it.catalog() } }
            assertEquals(0, logins.get())
            val bytes = ByteArray(240001) { it.toByte() }
            val id = MessageDigest.getInstance("SHA-256").digest(bytes).hexDigest()
            val book = RemoteBook(id, "A.epub", "Été", "An author", "EPUB", bytes.size.toLong())
            val progress = mutableListOf<Long>()
            client(fingerprint).connect { library ->
                assertTrue(library.catalog().isEmpty())
                assertThrows(LibraryConflict::class.java) {
                    library.upload(book, bytes.copyOf(123).inputStream()) {}
                }
                assertTrue(root.resolve("doxa-v1").list()!!.isEmpty())
                library.upload(book, bytes.inputStream()) { progress.add(it) }
                assertEquals(book.size, progress.last())
                library.upload(book, bytes.inputStream()) {}
            }
            client(fingerprint).connect { library ->
                assertEquals(listOf(book), library.catalog())
                val destination = temp.newFile()
                library.download(book, destination) {}
                assertArrayEquals(bytes, destination.readBytes())
                root.resolve("doxa-v1/$id/content").writeBytes(ByteArray(bytes.size))
                assertThrows(LibraryConflict::class.java) { library.download(book, destination) {} }
                assertArrayEquals(bytes, destination.readBytes())
                assertThrows(LibraryConflict::class.java) { library.upload(book, bytes.inputStream()) {} }
            }
        } finally {
            server.stop(true)
        }
    }

    @Test fun invalidPathsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { SftpLibrary("localhost", 22, "reader", "/../", null, "") }
        assertThrows(IllegalArgumentException::class.java) { RemoteBook("../id", "bad", null, null, "EPUB", 1) }
    }
}
