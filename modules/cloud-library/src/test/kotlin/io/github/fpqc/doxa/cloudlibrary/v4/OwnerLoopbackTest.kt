package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.SftpLibrary
import io.github.fpqc.doxa.cloudlibrary.UntrustedServer
import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.uuid.Uuid

class OwnerLoopbackTest {
    @get:Rule val temp = TemporaryFolder()
    private fun id() = UUID.randomUUID().toString()

    @Test fun personalStoreRoundTripAndWriterFence() {
        val root = temp.newFolder()
        val books = root.resolve("books").also { check(it.mkdir()) }
        val legacy = root.resolve("legacy").also { check(it.mkdir()) }
        val password = id()
        val libraryId = id()
        val server = SshServer.setUpDefaultServer()
        server.host = "127.0.0.1"
        server.port = 0
        server.keyPairProvider = SimpleGeneratorHostKeyProvider(temp.root.resolve("host").toPath())
        server.fileSystemFactory = VirtualFileSystemFactory(root.toPath())
        server.subsystemFactories = listOf(SftpSubsystemFactory.Builder().build())
        server.setPasswordAuthenticator { user, secret, _ -> user == "reader" && secret == password }
        server.start()
        try {
            fun login(pin: String?, folder: String = "/books") =
                SftpLibrary("127.0.0.1", server.port, "reader", folder, pin, password)
                    .prepareRemote(HelperBundle { error("SFTP must never load a helper") }, TransferQueue(),
                        libraryId = libraryId)
            val pin = assertThrows(UntrustedServer::class.java) { login(null) }.fingerprint
            val bytes = ByteArray(98_127) { it.toByte() }
            val key = BookGeneration(libraryId, bytes.sha(), Uuid.generateV7().toString())
            val cover = byteArrayOf(1, 2, 3)
            val record = EntryRecord.create(key, bytes.size.toLong(), "sample.epub", "EPUB",
                buildJsonObject { put("title", "Sample") }, 1, cover)
            val progress = ProfileFile(ProfileKind.PROGRESS, key)
            val payload = kotlinx.serialization.json.JsonArray(listOf(progressRow(key)))
            val identity = login(pin).use { it.personal(create = true, acknowledged = true) }.use { owner ->
                assertEquals(0L, owner.inventory().revision)
                assertEquals(libraryId, owner.identity.binding.libraryId)
                assertNotEquals(libraryId, owner.identity.profileId)
                val published = owner.publish(record, id(), cover, { bytes.inputStream() }) {}
                assertEquals(2L, published.revision)
                assertNull(owner.read(progress))
                val saved = owner.replace(progress, null, payload)
                assertEquals(1L, saved.revision)
                assertEquals(payload, saved.payload)
                assertEquals(saved, owner.read(progress))
                assertEquals(published.revision, owner.inventory().revision)
                owner.identity
            }
            val bundle = books.resolve("objects/${key.bookHash}.${key.generationId}")
            assertArrayEquals(bytes, bundle.resolve("content").readBytes())
            assertArrayEquals(cover, bundle.resolve("cover").readBytes())
            val profile = books.resolve("profiles/${identity.profileId}/books/${key.bookHash}/${key.generationId}")
            val progressBytes = profile.resolve("progress.json").readBytes()
            assertTrue(books.resolve("sidecars").list()!!.isEmpty())

            // Historical folder with the same library UUID must never be adopted.
            for (name in requiredDirs) check(legacy.resolve(name).mkdir())
            for (name in listOf("revision", "lock")) check(legacy.resolve(name).createNewFile())
            legacy.resolve("library.json").writeBytes(buildJsonObject {
                put("schema", 3); put("encoding", 1); put("layout", "bundle1")
                put("libraryId", libraryId); put("createdAtMillis", 0)
            }.canonical())
            val original = legacy.resolve("library.json").readBytes()
            login(pin, "/legacy").use { setup ->
                assertThrows(SetupFailure::class.java) { setup.planOwner(false) }
                assertThrows(SetupFailure::class.java) { setup.personal(create = false, acknowledged = true) }
            }
            assertArrayEquals(original, legacy.resolve("library.json").readBytes())
            assertFalse(legacy.resolve("profiles").exists())

            login(pin).use { it.personal(create = false, acknowledged = true, expected = identity) }.use { owner ->
                assertEquals(identity, owner.identity)
                assertEquals(payload, owner.read(progress)!!.payload)
                val refreshed = owner.inventory()
                assertEquals(mapOf(key.bookHash to record), refreshed.books)
                val out = ByteArrayOutputStream()
                owner.verify(refreshed.books.getValue(key.bookHash), out)
                assertArrayEquals(bytes, out.toByteArray())

                val meta = ProfileFile(ProfileKind.METADATA, key)
                val q = ProfileSync(owner.access) {}
                q.enqueue(meta, titleRow(key, "Shared title"))
                assertNull(q.sync(owner).single().warning)
                val projection = q.catalog(owner)
                assertEquals("Shared title", projection.views.getValue(key.bookHash).metadata.text("title"))
                assertEquals(refreshed.revision, projection.revision)
                val override = books.resolve("sidecars/" + meta.relativePath())
                assertFalse(override.readText().contains(identity.profileId))
                override.writeText("{")
                val damaged = q.catalog(owner)
                assertTrue(key.bookHash in damaged.problems)
                assertEquals(projection.views, damaged.views)
                q.enqueue(meta, titleRow(key, "Keep offline"))
                assertNotNull(q.sync(owner).single().warning)
                assertEquals("{", override.readText())

                // A stale SFTP session loses write permission as soon as a helper appears.
                check(root.resolve(".local/lib/doxa-remote/installed").mkdirs())
                val notes = ProfileFile(ProfileKind.NOTES, key)
                val blocked = assertThrows(SetupFailure::class.java) { owner.replace(notes, null, payload) }
                assertTrue(blocked.reason.contains("helper", ignoreCase = true))
                assertFalse(profile.resolve("notes.json").exists())
                assertArrayEquals(progressBytes, profile.resolve("progress.json").readBytes())
                assertArrayEquals(bytes, bundle.resolve("content").readBytes())
            }
        } finally {
            server.stop(true)
        }
    }
}
