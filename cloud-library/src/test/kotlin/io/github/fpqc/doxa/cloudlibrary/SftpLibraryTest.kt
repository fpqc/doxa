package io.github.fpqc.doxa.cloudlibrary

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

    @Test fun loopbackTransfersAndRejectsUntrustedOrCorruptData() = runBlocking {
        val root = temp.newFolder()
        root.resolve("doxa-v1").mkdir()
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
            client(fingerprint).open().use { connection ->
                assertEquals(listOf(book), connection.catalog())
                assertTrue(connection.legacy)
                try {
                    connection.migrate(temp.root)
                    fail("Corrupt source migrated")
                } catch (_: LibraryConflict) {
                    assertFalse(root.resolve("doxa-v2").exists())
                    assertEquals(setOf("doxa-v1"), root.list()!!.toSet())
                }
                root.resolve("doxa-v1/$id/content").writeBytes(bytes)
                connection.migrate(temp.root)
                assertFalse(connection.legacy)
                assertArrayEquals(bytes, root.resolve("doxa-v1/$id/content").readBytes())
            }
            client(fingerprint).open().use { connection ->
                val initial = connection.revisions().single()
                assertEquals(book, initial.book)
                val updated = bytes.copyOf(10000)
                val replacement = book.copy(id = MessageDigest.getInstance("SHA-256").digest(updated).hexDigest(),
                    size = updated.size.toLong())
                repeat(2) { connection.revise(initial, replacement, updated.inputStream()) }
                val revision = connection.revisions().single()
                assertEquals(initial.uuid, revision.uuid)
                assertEquals(replacement, revision.book)
                assertEquals(book.id, connection.rowKeys()[replacement.id])
                try {
                    connection.revise(initial, null, null)
                    fail("Stale delete accepted")
                } catch (_: LibraryConflict) {}
                connection.compact()
                connection.revise(revision, null, null)
                assertTrue(connection.catalog().isEmpty())
                connection.compact()
            }
            client(fingerprint).open().use { connection ->
                assertNull(connection.revisions().single().book)
            }
            val snapshots = root.resolve("doxa-v2/catalog/snapshots")
            snapshots.listFiles()!!.filterNot { it.name.startsWith("backup-") }.forEach { it.writeText("bad") }
            client(fingerprint).open().use { connection ->
                assertNull(connection.revisions().single().book)
            }
        } finally {
            server.stop(true)
        }
    }

    @Test fun privateKeyLoginChecksHostWithoutPasswordFallback() {
        val server = SshServer.setUpDefaultServer()
        server.host = "127.0.0.1"
        server.port = 0
        server.keyPairProvider = SimpleGeneratorHostKeyProvider(temp.root.resolve("key-host").toPath())
        server.fileSystemFactory = VirtualFileSystemFactory(temp.newFolder().toPath())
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
                SftpLibrary("127.0.0.1", server.port, "reader", "/", pin, secret, bytes).connect { it.catalog() }
            val pin = assertThrows(UntrustedServer::class.java) { login(null, "", plain) }.fingerprint
            assertEquals(0, attempts.get())
            assertTrue(login(pin, "", plain).isEmpty())
            assertTrue(login(pin, "secret", locked).isEmpty())
            assertThrows(com.jcraft.jsch.JSchException::class.java) { login(pin, "incorrect", locked) }
        } finally {
            server.stop(true)
            key.dispose()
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
                val largest = books.maxBy { it.size }
                val single = temp.newFile()
                it.transfer(listOf(largest), true) { worker, book ->
                    assertSame(it.primary, worker)
                    worker.download(book, single) {}
                }
                assertArrayEquals(data.getValue(largest), single.readBytes())
                assertEquals(1, logins.get())
                assertEquals(books.toSet(), it.catalog().toSet())

                val dir = root.resolve("doxa-v2/packs").apply { mkdir() }
                val packed = java.io.ByteArrayOutputStream()
                val index = java.io.ByteArrayOutputStream()
                java.io.DataOutputStream(index).use { output ->
                    for (b in books) {
                        output.write(MessageDigest.getInstance("SHA-256").digest(data.getValue(b)))
                        output.writeLong(packed.size().toLong())
                        output.writeLong(b.size)
                        packed.write(data.getValue(b))
                    }
                }
                val key = MessageDigest.getInstance("SHA-256").digest(index.toByteArray()).hexDigest()
                dir.resolve("$key.pack").writeBytes(packed.toByteArray())
                dir.resolve("$key.idx").writeBytes(index.toByteArray())
                val subset = listOf(books.last(), books[1], books[2])
                val read = mutableListOf<RemoteBook>()
                assertTrue(it.stream(subset, subset, BulkDownload.PACK) { worker, b ->
                    val target = temp.newFile()
                    worker.download(b, target) {}
                    assertArrayEquals(data.getValue(b), target.readBytes())
                    read.add(b)
                })
                assertEquals(subset.toSet(), read.toSet())
                val completedOnce = java.util.concurrent.ConcurrentHashMap.newKeySet<RemoteBook>()
                var cut = true
                assertFalse(it.downloadBatch(subset, subset, BulkDownload.PACK) { worker, b ->
                    if (cut && completedOnce.isNotEmpty()) {
                        cut = false
                        throw java.io.EOFException()
                    }
                    worker.download(b, temp.newFile()) {}
                    assertTrue(completedOnce.add(b))
                })
                assertEquals(subset.toSet(), completedOnce)
                assertFalse(it.stream(books, books, BulkDownload.TAR) { _, _ -> fail("No SSH exec") })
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
                assertEquals(2, logins.get())
                assertTrue(active.isEmpty())
                assertEquals(books.toSet(), it.catalog().toSet())

                val broken = books.first()
                val source = root.resolve("doxa-v2/objects/${broken.id.take(2)}/${broken.id.drop(2)}")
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
                assertEquals(3, logins.get())
            }
            assertFalse(connection.connected)

            val additions = (15..16).map { number ->
                val bytes = ByteArray(number) { number.toByte() }
                val id = MessageDigest.getInstance("SHA-256").digest(bytes).hexDigest()
                RemoteBook(id, "$number.epub", null, null, "EPUB", bytes.size.toLong()) to bytes
            }
            coroutineScope {
                for ((book, bytes) in additions) launch(Dispatchers.IO) {
                    client(pin).connect { worker -> worker.upload(book, bytes.inputStream()) {} }
                }
            }
            // A restricted server may also drop the entire SSH connection.
            org.apache.sshd.core.CoreModuleProperties.MAX_CONCURRENT_CHANNELS.set(server, 1)
            client(pin).open().use { restricted ->
                val books = restricted.catalog()
                assertEquals(data.keys + additions.map { it.first }, books.toSet())
                val workers = java.util.concurrent.ConcurrentHashMap.newKeySet<RemoteLibrary>()
                restricted.transfer(books, true) { worker, book ->
                    workers.add(worker)
                    worker.download(book, temp.root.resolve(book.name)) {}
                }
                assertEquals(1, workers.size)
                assertTrue(logins.get() in 6..7)
                val (book, bytes) = additions.first()
                val original = restricted.revisions().single { it.book == book }
                val path = root.resolve(book.objectPath())
                restricted.verifyCopy(book)
                path.writeBytes(ByteArray(bytes.size))
                assertThrows(LibraryConflict::class.java) { runBlocking { restricted.verifyCopy(book) } }
                path.writeBytes(bytes)
                restricted.deletePermanently(original)
                assertFalse(path.exists())
                assertFalse(book in restricted.catalog())
                restricted.transfer(listOf(book), false) { worker, item -> worker.upload(item, bytes.inputStream()) {} }
                assertThrows(LibraryConflict::class.java) { runBlocking { restricted.deletePermanently(original) } }
                assertArrayEquals(bytes, path.readBytes())
                assertEquals(books.toSet(), restricted.catalog().toSet())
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
