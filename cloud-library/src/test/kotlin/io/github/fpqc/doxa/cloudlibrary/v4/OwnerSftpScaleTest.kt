package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.SftpLibrary
import io.github.fpqc.doxa.cloudlibrary.UntrustedServer
import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.*
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.UUID
import kotlin.uuid.Uuid

class OwnerSftpScaleTest {
    @get:Rule val temp = TemporaryFolder()
    private fun id() = UUID.randomUUID().toString()
    private val library = id()
    private val shelves = ProfileFile(ProfileKind.BOOKSHELVES)

    @Test fun personalColdRebuild() = compare(null)

    @Test fun withdrawnColdRebuild() =
        compare(GateFixture(temp, Binding("test", 22, "reader", "SHA256:pin", "/books", library)))

    private fun withdraw(fixture: GateFixture, owner: OwnerIdentity): OwnerFallback {
        fixture.install()
        val receipt = GateAdmin(fixture.hostFor(null), fixture.endpoint).use { admin ->
            val status = admin.inspect()
            assertEquals(owner.profileId, status.owner.profileId)
            val grant = GateGrant(status.owner, status.rootId, newDevicePublicKey())
            admin.grant(grant)
            admin.activate(status, grant, exclusive = true)
            admin.withdraw(admin.planWithdrawal(admin.roster()), confirmed = true, exclusive = true)
        }
        check(fixture.gate.delete())
        // The local process sees the absolute temp directory. The pinned loopback
        // account exposes that same store as /books inside the SSHD virtual root.
        return receipt.copy(plan = receipt.plan.copy(owner = owner))
    }

    private fun history(keys: List<BookGeneration>, label: String, page: Int) = buildMap<ProfileFile, JsonArray> {
        for (key in keys)
            put(ProfileFile(ProfileKind.PROGRESS, key), JsonArray(listOf(progressRow(key, page = page))))
        val first = keys.first()
        val version = Uuid.generateV7().toString()
        val note = fact(first, "note", buildJsonObject {
            put("versionId", version)
            put("text", "$label note")
            putJsonArray("supersedes") {}
        }, version)
        put(ProfileFile(ProfileKind.NOTES, first), JsonArray(listOf(note)))
        val visibility = fact(first, "visibility", buildJsonObject { put("hidden", true) })
        put(ProfileFile(ProfileKind.VISIBILITY, first), JsonArray(listOf(visibility)))
        val create = shelfRow(library, "$label shelf")
        val add = requireNotNull(Shelves.draft(library, create.text("deviceId"), 2,
            EventClock(1_700_000_000_001, 0), create.text("shelfId"), Shelves.Add(first), keys.toSet()))
        put(shelves, Shelves.merge(library, JsonArray(listOf(create)), JsonArray(listOf(add))))
    }

    private fun compare(gate: GateFixture?) {
        val root = gate?.account ?: temp.newFolder()
        val store = gate?.folder ?: root.resolve("books").also { check(it.mkdir()) }
        val password = id()
        val meter = MeasuredSftp()
        val server = SshServer.setUpDefaultServer()
        server.host = "127.0.0.1"
        server.port = 0
        server.keyPairProvider = SimpleGeneratorHostKeyProvider(temp.root.resolve("host").toPath())
        server.fileSystemFactory = VirtualFileSystemFactory(root.toPath())
        server.subsystemFactories = listOf(meter)
        server.setPasswordAuthenticator { user, secret, _ -> user == "reader" && secret == password }
        server.start()
        try {
            fun login(pin: String?, path: String = "/books") =
                SftpLibrary("127.0.0.1", server.port, "reader", path, pin, password)
                    .prepareRemote(HelperBundle { error("SFTP only") }, TransferQueue(), libraryId = library)
            val pin = assertThrows(UntrustedServer::class.java) { login(null) }.fingerprint
            val books = (1..3).associate { index ->
                val bytes = ByteArray(32_768) { (it + index).toByte() }
                val key = BookGeneration(library, bytes.sha(), Uuid.generateV7().toString())
                EntryRecord.create(key, bytes.size.toLong(), "book$index.epub", "EPUB",
                    buildJsonObject { put("title", "Book $index") }, 1) to bytes
            }
            val keys = books.keys.map { it.scope }
            val first = keys.first()
            val personal = history(keys, "Owner", 6)
            val expected = mutableMapOf<ProfileFile, ProfileValue>()
            val identity = login(pin).use { it.personal(create = true, acknowledged = true) }.use { owner ->
                // Exercise the actual cold rebuild (including the record batch channel).
                // K5SftpTest measures the separate, populated snapshot case.
                for ((record, bytes) in books)
                    owner.publish(record, id(), null, { bytes.inputStream() }, updateCatalog = false) {}
                val meta = ProfileFile(ProfileKind.METADATA, first)
                owner.replace(meta, null, JsonArray(listOf(titleRow(first, "Shared"))))
                for ((file, rows) in personal) expected[file] = owner.replace(file, null, rows)
                owner.identity
            }
            val receipt = gate?.let { withdraw(it, identity) }
            val mode = if (receipt == null) "personal" else "withdrawn"

            fun rebuild(label: String): Pair<Inventory, SftpTrace> {
                val trace = SftpTrace()
                meter.recording = trace
                val connected = login(pin).use { setup ->
                    if (receipt == null) setup.personal(false, true, identity)
                    else setup.ownerFallback(receipt, fullAccessApproved = true, exclusive = true)
                }
                val catalog = connected.use { owner ->
                    val restored = mutableMapOf<ProfileFile, ProfileValue?>()
                    val fresh = ProfileSync(owner.access) { restored[it.file] = it.lastGood }
                    val shared = fresh.catalog(owner)
                    assertEquals(books.keys.associateBy { it.scope.bookHash }, shared.books)
                    assertTrue(shared.problems.isEmpty())
                    val view = shared.views.getValue(first.bookHash)
                    assertEquals("Shared", view.metadata.text("title"))
                    assertFalse(view.hidden)
                    assertTrue(restored.keys.all { it.kind == ProfileKind.METADATA })
                    trace.checkShared(identity)
                    restored.clear()
                    val results = fresh.sync(owner, personal.keys)
                    assertTrue(results.toString(), results.all { it.warning == null })
                    assertEquals(expected, restored)
                    assertEquals(true, fresh.reading(first).hidden)
                    assertEquals(setOf(first), fresh.shelves(keys.toSet()).single().members)
                    shared.copy(checked = 0L) // Exclude only the local wall clock.
                }
                meter.recording = null
                trace.report("owner-sftp mode=$mode $label")
                trace.checkScope(identity, personal.keys)
                return catalog to trace
            }

            val profiles = store.resolve("profiles")
            fun addForeign(n: Int): File {
                val folder = profiles.resolve(id())
                for ((file, rows) in history(keys, "Reader $n", n)) {
                    val target = folder.resolve(file.relativePath())
                    target.parentFile.mkdirs()
                    target.writeBytes(file.encode(library, folder.name, 1L, rows))
                }
                return folder
            }
            val baseline = rebuild("foreign=0")
            val other = addForeign(1)
            assertEquals(baseline, rebuild("foreign=1"))
            for (n in 2..101) addForeign(n)
            assertEquals(102, profiles.list()!!.size)
            assertEquals(baseline, rebuild("foreign=101"))
            other.resolve(shelves.relativePath()).writeText("{")
            // Force a deterministic denial even when CI runs as a privileged account.
            val path = "/books/profiles/${other.name}/books"
            meter.denied = path
            login(pin, path).use { setup ->
                val denied = assertThrows(com.jcraft.jsch.SftpException::class.java) { setup.personal(false, true) }
                assertEquals(com.jcraft.jsch.ChannelSftp.SSH_FX_PERMISSION_DENIED, denied.id)
            }
            assertTrue(meter.refusals.get() > 0)
            meter.refusals.set(0)
            assertEquals(baseline, rebuild("foreign=101 corruptShelf=true deniedBooks=true"))
            assertEquals(0, meter.refusals.get())
        } finally {
            server.stop(true)
        }
    }
}
