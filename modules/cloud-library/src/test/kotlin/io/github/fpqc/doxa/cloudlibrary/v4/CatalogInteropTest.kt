package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.SftpLibrary
import io.github.fpqc.doxa.cloudlibrary.UntrustedServer
import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.sftp.common.SftpConstants.SSH_FXP_OPEN
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.uuid.Uuid

class CatalogInteropTest {
    @get:Rule val temp = TemporaryFolder()
    private fun id() = UUID.randomUUID().toString()

    @Test fun personalRecordsAndGate() {
        val library = id()
        val fixture = GateFixture(temp, Binding("test", 22, "reader", "SHA256:pin", "/books", library))
        val bytes = "Original EPUB bytes".encodeToByteArray()
        val key = BookGeneration(library, bytes.sha(), Uuid.generateV7().toString())
        val record = EntryRecord.create(key, bytes.size.toLong(), "book.epub", "EPUB", buildJsonObject {}, 1)
        val progress = ProfileFile(ProfileKind.PROGRESS, key)
        val payload = JsonArray(listOf(progressRow(key)))
        val password = id()
        val meter = MeasuredSftp()
        val server = SshServer.setUpDefaultServer()
        server.host = "127.0.0.1"
        server.port = 0
        server.keyPairProvider = SimpleGeneratorHostKeyProvider(temp.root.resolve("host").toPath())
        server.fileSystemFactory = VirtualFileSystemFactory(fixture.account.toPath())
        server.subsystemFactories = listOf(meter)
        server.setPasswordAuthenticator { user, secret, _ -> user == "reader" && secret == password }
        server.start()
        val identity = try {
            fun login(pin: String?) = SftpLibrary("127.0.0.1", server.port, "reader", "/books", pin, password)
                .prepareRemote(HelperBundle { error("Unexpected helper in personal SFTP") }, TransferQueue(),
                    libraryId = library)
            val pin = assertThrows(UntrustedServer::class.java) { login(null) }.fingerprint
            val owner = login(pin).use { it.personal(create = true, acknowledged = true) }.use { writer ->
                writer.publish(record, id(), null, { bytes.inputStream() }) {}
                writer.replace(progress, null, payload)
                writer.replace(ProfileFile(ProfileKind.METADATA, key), null, JsonArray(listOf(titleRow(key, "Edited"))))
                writer.identity
            }
            val slot = fixture.folder.resolve("catalog/current")
            val snapshot = CatalogCodec.readRecords(slot.readBytes(), library, 2L)
            assertEquals(mapOf(key.bookHash to record), snapshot.books)
            fun refresh(scan: Boolean) {
                val trace = SftpTrace()
                meter.recording = trace
                login(pin).use { it.personal(false, true, owner) }.use { reader ->
                    // Measure only snapshot selection. Opening the metadata sidecar separately
                    // requires checking its live book record, even on a snapshot hit.
                    val records = reader.recordsForCatalog(rebuild = false)
                    assertEquals(snapshot.books, records.books)
                    assertEquals(2L, records.revision)
                    val opened = trace.requests.filter { it.type == SSH_FXP_OPEN }.mapNotNull { it.path }
                    assertTrue("/books/catalog/current" in opened)
                    assertEquals(scan, opened.any { it.endsWith("/record.json") })
                    trace.checkShared(owner)
                    val catalog = reader.discover().inventory
                    assertEquals("Edited", catalog.views.getValue(key.bookHash).metadata.text("title"))
                    if (scan) assertEquals(Publication.PUBLISHED, reader.publishRecords(catalog))
                }
            }
            refresh(scan = false)
            slot.writeText("{")
            refresh(scan = true)
            refresh(scan = false)
            owner
        } finally {
            server.stop(true)
        }

        // The same physical directory now has its absolute Linux path. No SFTP sessions remain.
        fixture.install()
        val bundle = keyFixtureBundle()
        assertArrayEquals(bundle.bytes(bundle.artifact(Architecture.X64)), fixture.gate.readBytes())
        val admin = GateAdmin(fixture.hostFor(null), fixture.endpoint)
        val status = admin.inspect()
        assertEquals(OwnerIdentity(fixture.endpoint, identity.profileId), status.owner)
        assertEquals(2L, status.revision)
        val grant = GateGrant(status.owner, status.rootId, newDevicePublicKey())
        admin.grant(grant)
        admin.activate(status, grant, exclusive = true)
        GateProvider.open(fixture.hostFor(grant), grant).use { reader ->
            val catalog = reader.discover().inventory
            assertEquals(mapOf(key.bookHash to record), catalog.books)
            assertEquals("Edited", catalog.views.getValue(key.bookHash).metadata.text("title"))
            assertEquals(payload, reader.read(progress)!!.payload)
            val output = ByteArrayOutputStream()
            reader.verify(record, output)
            assertArrayEquals(bytes, output.toByteArray())
        }
    }
}
