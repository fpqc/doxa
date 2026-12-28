package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.SftpLibrary
import io.github.fpqc.doxa.cloudlibrary.UntrustedServer
import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.sftp.common.SftpConstants.*
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.UUID
import kotlin.uuid.Uuid

/** K5 single-generation workload. Set DOXA_K5_37=1 to include the four comparison sizes. */
class K5SftpTest {
    @get:Rule val temp = TemporaryFolder()
    private val library = UUID.randomUUID().toString()
    private val meter = MeasuredSftp()

    @Test fun compareCatalogRefreshes() {
        val root = temp.newFolder()
        val password = UUID.randomUUID().toString()
        val server = SshServer.setUpDefaultServer()
        server.host = "127.0.0.1"
        server.port = 0
        server.keyPairProvider = SimpleGeneratorHostKeyProvider(temp.root.resolve("host").toPath())
        server.fileSystemFactory = VirtualFileSystemFactory(root.toPath())
        server.subsystemFactories = listOf(meter)
        server.setPasswordAuthenticator { user, secret, _ -> user == "reader" && secret == password }
        server.start()
        try {
            fun login(folder: String, pin: String?) =
                SftpLibrary("127.0.0.1", server.port, "reader", folder, pin, password)
                    .prepareRemote(HelperBundle { error("Unexpected helper") }, TransferQueue(), libraryId = library)
            val pin = assertThrows(UntrustedServer::class.java) { login("/probe", null) }.fingerprint
            // Always exercise a batch boundary. Use the smoke case to warm up the full run.
            val sizes = if (System.getenv("DOXA_K5_37") == "1") listOf(33, 100, 1000, 5000, 20000) else listOf(33)
            for ((index, size) in sizes.withIndex()) {
                compare(root, size, ownerFirst = index % 2 == 0) { login("/${it.name}", pin) }
            }
        } finally {
            server.stop(true)
        }
    }

    private fun compare(root: File, size: Int, ownerFirst: Boolean, open: (File) -> RemoteSetup) {
        val legacy = root.resolve("v3-$size").also { check(it.mkdir()) }
        val personal = root.resolve("v4-$size").also { check(it.mkdir()) }
        fun baseline() = open(legacy).use { it.accept(it.propose(Mode.SFTP), acknowledged = true) }
        baseline().close()
        val identity = open(personal).use { it.personal(create = true, acknowledged = true) }.use { it.identity }

        // As in MeasureV3, seed identical bundles directly without upload history or a shared
        // snapshot. Retain only the digests to avoid a second decoded inventory in the test JVM.
        val expected = linkedMapOf<BookGeneration, String>()
        repeat(size) { i ->
            val content = "test-$i".encodeToByteArray()
            val key = BookGeneration(library, content.sha(), Uuid.generateV7().toString())
            val record = EntryRecord.create(key, content.size.toLong(), "book$i.epub", "EPUB",
                buildJsonObject { put("title", "Book $i") }, 1800000000000L).encoded()
            check(record.size <= 32768 && expected.put(key, record.sha()) == null)
            for (store in listOf(legacy, personal)) {
                val dir = store.resolve("objects/${key.bookHash}.${key.generationId}")
                check(dir.mkdir())
                dir.resolve("content").writeBytes(content)
                dir.resolve("record.json").writeBytes(record)
            }
        }
        val changed = expected.keys.first()
        val row = titleRow(changed, "Edited")
        val edited = buildJsonObject { put("title", "Edited") }
        val trace = SftpTrace()
        meter.recording = trace

        fun measure(schema: Int, phase: String, refresh: () -> Inventory): Inventory {
            trace.requests.clear()
            trace.replies.clear()
            val before = trace.dataBytes
            val start = System.nanoTime()
            val view = refresh()
            val micros = (System.nanoTime() - start) / 1000
            val hasEdit = phase == "edited"
            check(view.library == library && view.projected && view.problems.isEmpty() && view.retired.isEmpty())
            check(view.revision == if (schema == 3 && hasEdit) 2L else 0L)
            check(view.books.size == size)
            if (schema == 4) check(view.views.keys == view.books.keys)
            for ((book, digest) in expected) {
                val hash = book.bookHash
                val record = view.books.getValue(hash)
                check(record.scope == book && record.digest == digest)
                val projection = view.views[hash]
                check(projection?.hidden != true)
                val metadata = projection?.metadata ?: record.metadata
                check(metadata == if (hasEdit && book == changed) edited else record.metadata)
            }
            val counters = trace.metrics(size, phase == "cold", hasEdit, before)
            println("K5-perf books=$size schema=$schema phase=$phase us=$micros $counters")
            return view
        }

        fun v3() = baseline().use { client ->
            val prior = measure(3, "cold") {
                client.discover().also { check(it.source == Discovery.SCAN) }.inventory
            }
            measure(3, "warm") {
                client.discover(prior).also { check(it.source == Discovery.LOCAL) }.inventory
            }
            val event = LibraryEvent.mint(row)
            client.push(Journal(changed), event.device, listOf(event)) { _, _ -> }
            measure(3, "edited") {
                client.discover(prior).also { check(it.source == Discovery.REPAIRED) }.inventory
            }
        }

        fun v4() = open(personal).use {
            it.personal(create = false, acknowledged = true, expected = identity)
        }.use { client ->
            val sync = ProfileSync(client.access) {}
            val observed = measure(4, "cold") { sync.catalog(client) }
            measure(4, "warm") { sync.catalog(client) }
            check(client.publishRecords(observed) == Publication.PUBLISHED)
            open(personal).use { it.personal(false, true, identity) }.use { fresh ->
                measure(4, "snapshot") { ProfileSync(fresh.access) {}.catalog(fresh) }
                trace.checkShared(identity)
            }
            // Publish outside the measured refresh. A catalog reader must see this edit even
            // though the bundle revision remains unchanged and the queue has no pending work.
            client.replace(ProfileFile(ProfileKind.METADATA, changed), null, JsonArray(listOf(row)))
            measure(4, "edited") { sync.catalog(client) }
        }

        if (ownerFirst) v4()
        v3()
        if (!ownerFirst) v4()
        meter.recording = null
    }

    private fun SftpTrace.metrics(size: Int, scanned: Boolean, edited: Boolean, before: Long): String {
        check(requests.isNotEmpty() && requests.size == replies.size)
        check(requests.none { it.type == SSH_FXP_WRITE })
        val lists = requests.count { it.type == SSH_FXP_OPENDIR }
        val readDir = requests.count { it.type == SSH_FXP_READDIR } // Includes EOF.
        val records = requests.count { it.type == SSH_FXP_OPEN && it.path!!.endsWith("/record.json") }
        val count = if (scanned) size else 0
        if (scanned) check(lists > 0 && readDir > 0 && dataBytes > before)
        if (!edited) check(records == count)
        else check(records >= count + 1)
        // Each short record fits one READ. SftpBatch.records issues three LSTATs per
        // book (parent, two children), then OPEN, READ, CLOSE in five waves per batch.
        // Charge other requests serially. Exclude SSH setup, framing and bandwidth.
        val batches = (count + 31) / 32
        val waves = requests.size - count * 6 + 5 * batches
        check(waves > 0)
        return "requests=${requests.size} lists=$lists readDir=$readDir records=$records " +
            "tx=${requests.sumOf { it.bytes }} rx=${replies.sum()} payload=${dataBytes - before} " +
            "batches=$batches waves=$waves virtualMs=${waves * 100L}"
    }
}
