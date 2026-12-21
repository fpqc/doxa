package io.github.fpqc.doxa.sync

import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import kotlinx.coroutines.*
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

    @Test fun pooledCatalogAndTransfersShareOneLogin() = runBlocking {
        val root = temp.newFolder()
        val logins = AtomicInteger()
        val server = SshServer.setUpDefaultServer()
        server.host = "127.0.0.1"
        server.port = 0
        server.keyPairProvider = SimpleGeneratorHostKeyProvider(temp.root.resolve("batch-host").toPath())
        server.fileSystemFactory = VirtualFileSystemFactory(root.toPath())
        server.subsystemFactories = listOf(SftpSubsystemFactory.Builder().build())
        val password = UUID.randomUUID().toString()
        server.setPasswordAuthenticator { user, secret, _ ->
            logins.incrementAndGet()
            user == "reader" && secret == password
        }
        server.start()
        try {
            fun client(key: String?) = SftpLibrary("127.0.0.1", server.port, "reader", "/", key, password)
            val pin = assertThrows(UntrustedServer::class.java) { client(null).open() }.fingerprint
            val data = (1..14).associate { number ->
                val bytes = ByteArray(if (number == 14) 2_000_000 else number * 20317) { (it + number).toByte() }
                val id = MessageDigest.getInstance("SHA-256").digest(bytes).hexDigest()
                RemoteBook(id, "$number.epub", null, null, "EPUB", bytes.size.toLong()) to bytes
            }
            val connection = client(pin).open()
            connection.use {
                assertTrue(it.catalog().isEmpty())
                it.transfer(data.keys.toList(), false) { worker, book ->
                    worker.upload(book, data.getValue(book).inputStream()) {}
                }
                val books = it.catalog()
                assertEquals(data.keys, books.toSet())
                val active = java.util.concurrent.ConcurrentHashMap.newKeySet<RemoteLibrary>()
                val peak = AtomicInteger()
                it.transfer(books, true) { worker, book ->
                    assertTrue(active.add(worker))
                    peak.accumulateAndGet(active.size, ::maxOf)
                    delay(15)
                    val target = temp.root.resolve(book.name)
                    worker.download(book, target) {}
                    assertArrayEquals(data.getValue(book), target.readBytes())
                    active.remove(worker)
                }
                assertTrue(peak.get() in 2..6)
                assertEquals(1, logins.get())
                assertTrue(active.isEmpty())
                assertEquals(books, it.catalog())

                val broken = books.first()
                val source = root.resolve("doxa-v1/${broken.id}/content")
                source.writeBytes(ByteArray(broken.size.toInt()))
                try {
                    it.transfer(books, true) { worker, book ->
                        worker.download(book, temp.root.resolve(book.name)) {}
                    }
                    fail("Expected corrupt content to fail the batch")
                } catch (_: LibraryConflict) {
                    assertArrayEquals(data.getValue(broken), temp.root.resolve(broken.name).readBytes())
                    assertTrue(temp.root.listFiles()!!.none { file -> file.name.endsWith(".part") })
                }
                source.writeBytes(data.getValue(broken))

                val completed = java.util.concurrent.ConcurrentHashMap.newKeySet<RemoteBook>()
                val interrupt = java.util.concurrent.atomic.AtomicBoolean(true)
                it.transfer(books, true) { worker, book ->
                    worker.download(book, temp.root.resolve(book.name)) {
                        if (completed.size >= 2 && interrupt.compareAndSet(true, false)) {
                            server.activeSessions.single().close(true)
                        }
                    }
                    assertTrue(completed.add(book))
                }
                assertEquals(data.keys, completed)
                assertEquals(2, logins.get())
            }
            assertFalse(connection.connected)

            // A restricted server may also drop the entire SSH connection.
            org.apache.sshd.core.CoreModuleProperties.MAX_CONCURRENT_CHANNELS.set(server, 1)
            client(pin).open().use { restricted ->
                val books = restricted.catalog()
                assertEquals(data.keys, books.toSet())
                val workers = java.util.concurrent.ConcurrentHashMap.newKeySet<RemoteLibrary>()
                restricted.transfer(books, true) { worker, book ->
                    workers.add(worker)
                    worker.download(book, temp.root.resolve(book.name)) {}
                }
                assertEquals(1, workers.size)
                assertTrue(logins.get() in 3..4)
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
