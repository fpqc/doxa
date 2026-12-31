package io.github.fpqc.doxa.cloudlibrary.v3

import io.github.fpqc.doxa.cloudlibrary.SftpLibrary
import io.github.fpqc.doxa.cloudlibrary.UntrustedServer
import io.github.fpqc.doxa.cloudlibrary.v4.*
import kotlinx.serialization.json.*
import org.junit.*
import java.io.*
import java.security.MessageDigest
import java.util.UUID
import kotlin.uuid.Uuid

/** Only the explicit Linux task starts a new, loopback-only OpenSSH server. */
class OpenSshIntegration {
    private fun id() = UUID.randomUUID().toString()
    private fun generation() = Uuid.generateV7().toString()
    private lateinit var base: File
    private lateinit var assets: File
    private lateinit var config: JsonObject
    private lateinit var device: OwnerDevice
    private val root get() = base.resolve("books")
    private val library = id()
    private val queue = TransferQueue()
    private var noExec = false
    private var execs = 0

    private fun login(key: String, pin: String = config.text("pin")) =
        SftpLibrary("127.0.0.1", config.long("port").toInt(), config.text("account"),
            root.path, pin, "", base.resolve(key).readBytes()).prepareRemote(
                HelperBundle { assets.resolve(it).inputStream() }, queue, libraryId = library)

    private fun open() = login("device").use { it.openGate(device.grant) }

    private fun setup(): RemoteSetup {
        val account = login("client")
        val raw = account.host
        // SFTP starts in the disposable account. Point admin exec and the key utility
        // at exactly that same home. Restricted keys use unmodified SSH forced commands.
        val host = object : Host by raw {
            override val home get() = base.path
            override fun <T> execute(command: String, request: InputStream, consume: (InputStream) -> T): T {
                execs++
                check(command in setOf("uname -m", "./$GATE --admin", "./$GATE --key-transaction companion"))
                if (noExec && command != "uname -m") {
                    val mount = File("/run/lock")
                    check(File("/proc/mounts").readLines().any {
                        val fields = it.split(' ')
                        fields[1] == mount.path && "noexec" in fields[3].split(',')
                    })
                    val dir = java.nio.file.Files.createTempDirectory(mount.toPath(), "doxa-noexec-").toFile()
                    val exe = dir.resolve("helper")
                    try {
                        base.resolve(GATE).copyTo(exe)
                        check(exe.setExecutable(true, true) && !exe.canExecute())
                        return raw.execute("'${exe.path}' --admin", request, consume)
                    } finally {
                        exe.delete()
                        check(dir.delete())
                    }
                }
                return raw.execute("cd '${base.path}' && HOME='${base.path}' $command", request, consume)
            }
        }
        return RemoteSetup(host, account.bundle, account.endpoint, null, queue)
    }

    private fun admin() = setup().use { it.administer(it.planOwner(true), approved = true) }

    private fun install(owner: OwnerIdentity) {
        val before = snapshot()
        setup().use {
            val plan = it.planOwner(true)
            check(plan.action == Approval.INSTALL && plan.profileId == owner.profileId)
            Assert.assertThrows(SetupFailure::class.java) { it.administer(plan, approved = false) }
            check(!base.resolve(GATE).exists())
        }
        noExec = true
        try {
            admin().use { blocked -> Assert.assertThrows(IOException::class.java) { blocked.inspect() } }
        } finally {
            noExec = false
        }
        check(snapshot() == before)
        admin().use {
            val state = it.inspect()
            check(!state.gated && state.profileId == owner.profileId)
            val key = base.resolve("device.pub").readText().split(" ")[1]
            device = OwnerDevice(state.binding, state.profileId, state.rootId, id(), key)
            val active = it.activate(state, device, approved = true, exclusive = true)
            it.installCompanion(active, device, base.path, confirmed = true)
            check(device.line(base.path) in base.resolve(".ssh/authorized_keys").readLines())
        }
    }
    private fun File.hash(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        inputStream().use { java.security.DigestInputStream(it,digest).transferTo(OutputStream.nullOutputStream()) }
        return digest.digest().hex()
    }
    private fun snapshot() = root.walk().filter { it.isFile && it.relativeTo(root).path.substringBefore('/') != "catalog" }
        .associate { it.relativeTo(root).path to it.hash() }

    private fun roundTrip(client: RemoteProvider, mb: Int): EntryRecord {
        val src = base.resolve("source")
        val partial = base.resolve("partial")
        val dest = base.resolve("download")
        val bytes = ByteArray(1024 * 1024)
        val random = java.util.Random(mb.toLong() + client.state.mode.ordinal)
        src.outputStream().use { out -> repeat(mb) { random.nextBytes(bytes); out.write(bytes) } }
        val digest = src.hash()
        val key = BookGeneration(client.state.binding.libraryId,digest,generation())
        val record = EntryRecord.create(key,src.length(),"$mb.epub","EPUB",buildJsonObject {},1)
        val op = id()
        var reads = 0
        val observed = object : RemoteProvider by client {
            override fun request(command:Command,args:JsonObject,operation:String?,input:InputStream?,output:OutputStream?):JsonObject {
                if (command == Command.READ && args["kind"] == JsonPrimitive("content")) reads++
                return client.request(command,args,operation,input,output)
            }
        }
        var intent: JsonObject? = null
        client.publish(record,op,null,src::inputStream) {
            intent = it
            check(root.resolve("staging/$op/content").hash() == digest)
        }
        check(root.resolve("objects/$digest.${key.generationId}/content").hash() == digest)
        check(client.request(Command.STATUS,requireNotNull(intent),op).text("recordDigest") == record.digest)
        observed.verify(record)
        check(reads == if (client.state.mode != Mode.SFTP) 0 else 1)
        partial.outputStream().use { observed.verify(record,it) }
        check(partial.hash() == digest && partial.renameTo(dest) && dest.hash() == digest)
        println("${client.state.mode} $mb MiB verified at all five boundaries")
        check(dest.delete() && src.delete())
        return record
    }

    private fun reading(store: ProfileStore, key: BookGeneration): Map<ProfileFile, ProfileValue> {
        val edits = mapOf(
            ProfileKind.METADATA to listOf(titleRow(key, "Edited")),
            ProfileKind.VISIBILITY to listOf(fact(key, "visibility", buildJsonObject { put("hidden", true) })),
            ProfileKind.PROGRESS to listOf(progressRow(key), progressRow(key, page = 43)),
            ProfileKind.NOTES to listOf(fact(key, "bookmark", buildJsonObject {
                put("action", "create")
                putJsonObject("fields") { putJsonObject("locator") { put("offset", 27) } }
            }))
        )
        return edits.mapKeys { ProfileFile(it.key, key) }.mapValues { (file, rows) ->
            val payload = file.merge(library, JsonArray(emptyList()), JsonArray(rows))
            store.replace(file, null, payload).also { check(it.payload == payload) }
        }
    }

    private fun restore(client: RemoteProvider, records: List<EntryRecord>, reading: Map<ProfileFile, ProfileValue>) {
        val expected = records.associateBy { it.scope.bookHash }
        val before = snapshot()
        val catalog = root.resolve("catalog")
        check(catalog.parentFile == root && !java.nio.file.Files.isSymbolicLink(catalog.toPath()))
        if (catalog.exists()) check(catalog.deleteRecursively())
        repeat(2) {
            val scan = client.discover(rebuild = true).inventory
            check(scan.books == expected && scan.problems.isEmpty()) { scan.problems.toString() }
            val view = scan.views.getValue(records.first().scope.bookHash)
            check(view.metadata.text("title") == "Edited")
            for ((file, value) in reading) check((client as ProfileStore).read(file) == value)
        }
        check(before == snapshot())
        println("${client.state.mode} catalog rebuild and profile round trip OK")
    }

    private fun handoff(records: List<EntryRecord>, reading: Map<ProfileFile, ProfileValue>) {
        fun inspect() = setup().use { it.reviewHandoff(device, null, true) }
        fun change(review: HandoffReview, action: HandoffAction) =
            setup().use { it.changeHandoff(review, action, true, true) {} }
        val prior = open().use { it.state }
        change(inspect(), HandoffAction.WITHDRAW)
        val withdrawn = inspect()
        val tree = snapshot()
        change(withdrawn, HandoffAction.UNINSTALL)
        check(!base.resolve(GATE).exists() && snapshot() == tree)
        val personal = inspect()
        setup().use { session ->
            Assert.assertThrows(IllegalArgumentException::class.java) {
                session.openHandoff(personal, prior, emptyMap(), true, false)
            }
        }
        setup().use { it.openHandoff(personal, prior, emptyMap(), true, true) }.use { client ->
            restore(client, records, reading)
            check(client.finishHandoff() == personal.revision)
        }
        change(personal, HandoffAction.REINSTALL)
        change(inspect(), HandoffAction.REACTIVATE)
        open().use { client ->
            check(client.state == prior)
            restore(client, records, reading)
        }
    }

    private fun readd(client: GateProvider, record: EntryRecord): EntryRecord {
        val plan = client.prepareRemoval(record, id(), null, 1800000000000)
        Assert.assertThrows(IllegalArgumentException::class.java) { client.removeConfirmed(plan, "wrong") }
        client.verify(record)
        check(client.removeConfirmed(plan, plan.digest) == "complete")
        check(record.scope.bookHash in client.inventory().retired)
        val head = client.deletionHead(record.scope.bookHash)
        check(head == plan.scope.getValue("tombstone").jsonObject.canonical().sha())
        val successor = EntryRecord.create(record.scope.copy(generationId=generation()), record.length,
            record.name, record.format, record.metadata, 2, predecessor = head)
        val src = base.resolve("readd")
        val random = java.util.Random(200L + client.state.mode.ordinal)
        val bytes = ByteArray(1024 * 1024)
        src.outputStream().use { out -> repeat(200) { random.nextBytes(bytes); out.write(bytes) } }
        check(src.hash() == record.scope.bookHash)
        client.publish(successor, id(), null, src::inputStream) {}
        check(src.delete())
        check(client.read(ProfileFile(ProfileKind.NOTES, successor.scope)) == null)
        return successor
    }

    private fun interrupted() {
        val bytes = ByteArray(2 * 1024 * 1024) { it.toByte() }
        val key = BookGeneration(library, bytes.sha(), generation())
        val book = EntryRecord.create(key, bytes.size.toLong(), "short.epub", "EPUB", buildJsonObject {}, 1)
        val op = id()
        val revision = open().use { client ->
            val start = client.cleanRevision()
            val error = Assert.assertThrows(SetupFailure::class.java) {
                client.publish(book, op, null, { bytes.inputStream(0, bytes.size / 2) }) { error("Short upload committed") }
            }
            check(error.reason == "INCOMPLETE") { error.reason }
            start
        }
        open().use { client ->
            val scan = client.inventory()
            check(scan.revision == revision && key.bookHash !in scan.books)
            check("Leftover files" in scan.problems.values)
            check(client.request(Command.STATUS, book.publication(revision), op).text("state") == "staging")
            client.publish(book, id(), null, bytes::inputStream) {}
            client.verify(book)
        }
    }

    private fun revoke() {
        open().use { client ->
            client.checkUserAccess()
            admin().use {
                val state = it.inspect()
                val grant = it.roster(state).single { row -> row.grantId == device.grantId }
                it.revoke(state, grant, confirmed = true)
            }
            Assert.assertThrows(SetupFailure::class.java) { client.checkUserAccess() }
        }
        Assert.assertThrows(SetupFailure::class.java) { open().close() }
    }
    private fun damage(records: List<EntryRecord>) {
        fun objectFile(n: Int, name: String) = records[n].scope.run {
            root.resolve("objects/$bookHash.$generationId/$name")
        }
        val bad = objectFile(0,"content")
        val deleted = objectFile(1,"record.json")
        val truncated = objectFile(2,"record.json")
        val missing = objectFile(3,"content")
        val saved = base.resolve("saved")
        val orphan = root.resolve("staging/${id()}")
        fun flip() = RandomAccessFile(bad,"rw").use {
            val value = it.read()
            it.seek(0)
            it.write(value xor 1)
        }
        check(deleted.delete())
        truncated.writeText("{")
        check(missing.renameTo(saved) && orphan.mkdir())
        orphan.resolve("content").writeText("orphan")
        flip()
        val damaged = snapshot()
        open().use { client ->
            val inventory = client.inventory()
            check(inventory.books.values.single() == records.first())
            val issues = inventory.problems.values
            check(issues.any { it.contains("missingRecord") } && issues.any { it.contains("malformedRecord") } &&
                "Missing content" in issues && "Leftover files" in issues) { issues.toString() }
            val mismatch = Assert.assertThrows(IntegrityFailure::class.java) { client.verify(records.first()) }
            check(mismatch.reason == "Digest mismatch")
            check(client.cleanRevision() == inventory.revision && snapshot() == damaged)
        }
        flip()
        deleted.writeBytes(records[1].encoded())
        truncated.writeBytes(records[2].encoded())
        check(saved.renameTo(missing) && orphan.resolve("content").delete() && orphan.delete())
    }

    private fun race(sameHash: Boolean) {
        open().use { first ->
            open().use { second ->
                val before = first.inventory()
                val barrier = java.util.concurrent.CyclicBarrier(2)
                val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
                try {
                    // Stage sequentially. Race only the commits on the same clean revision.
                    val commits = listOf(first, second).mapIndexed { i, client ->
                        val bytes = "concurrent-$sameHash-${if (sameHash) 0 else i}".toByteArray()
                        val key = BookGeneration(before.library, bytes.sha(), generation())
                        val book = EntryRecord.create(key, bytes.size.toLong(), "race.epub", "EPUB", buildJsonObject {}, 1)
                        val op = id()
                        client.stage(op, "content", bytes)
                        client.stage(op, "record", book.encoded())
                        val commit = {
                            try {
                                client.request(Command.COMMIT, book.publication(before.revision), op).text("state")
                            } catch (e: SetupFailure) {
                                e.reason
                            }
                        }
                        commit
                    }
                    val attempts = commits.map { commit ->
                        pool.submit(java.util.concurrent.Callable {
                            barrier.await(15, java.util.concurrent.TimeUnit.SECONDS)
                            commit()
                        })
                    }
                    val results = attempts.map { it.get(45, java.util.concurrent.TimeUnit.SECONDS) }
                    val outcomes = results.mapIndexed { i, result -> if (result == "BUSY") commits[i]() else result }
                    check(outcomes.toSet() == setOf("complete", if (sameHash) "duplicate" else "STALE")) { outcomes.toString() }
                    val after = first.inventory()
                    check(after.revision == before.revision+2 && after.books.size == before.books.size+1)
                    val added = (after.books-before.books.keys).values.single()
                    second.verify(added)
                    println("Concurrent publication sameHash=$sameHash OK")
                } finally {
                    pool.shutdownNow()
                }
            }
        }
    }

    private fun exercise() {
        check(root.mkdir())
        val refused = Assert.assertThrows(UntrustedServer::class.java) { login("client", "wrong-pin").close() }
        check(refused.fingerprint == config.text("pin"))
        setup().use { session ->
            val plan = session.planOwner(false)
            Assert.assertThrows(SetupFailure::class.java) { session.openPersonal(plan, acknowledged = false) }
        }
        check(root.list()!!.isEmpty())
        val records = mutableListOf<EntryRecord>()
        val owner = setup().use { it.personal(create = true, acknowledged = true) }.use { client ->
            for (size in listOf(150, 200)) records += roundTrip(client, size)
            Assert.assertThrows(SetupFailure::class.java) {
                client.prepareRemoval(records.first(), id(), null, 1800000000000)
            }
            client.identity
        }
        check(execs == 0)
        val saved = setup().use { it.personal(false, true, owner) }.use { client ->
            val reading = reading(client, records.first().scope)
            restore(client, records, reading)
            reading
        }
        install(owner)
        setup().use { session ->
            Assert.assertThrows(SetupFailure::class.java) { session.personal(false, true, owner) }
        }
        open().use { client ->
            for (size in listOf(150, 200)) records += roundTrip(client, size)
            restore(client, records, saved)
            records[records.lastIndex] = readd(client, records.last())
        }
        handoff(records, saved)
        damage(records)
        race(true)
        race(false)
        interrupted()
        revoke()
        println("OpenSSH v4 pin, personal writer, handoff, interruption, deletion and revocation OK")
    }
    @Test fun roundTrips() {
        assets = File(requireNotNull(System.getProperty("stage4.assets")))
        val script = System.getProperty("stage4.server")
        val proc = ProcessBuilder("python3","-B",script,"host").redirectError(ProcessBuilder.Redirect.INHERIT).start()
        try {
            config = Json.parseToJsonElement(proc.inputStream.bufferedReader().readLine()).jsonObject
            base = File(config.text("base"))
            check(base.parentFile == File(System.getProperty("user.home")) && base.name.matches(Regex("doxa-test-[a-z0-9_]+")))
            exercise()
        } finally {
            proc.outputStream.close()
            check(proc.waitFor(30,java.util.concurrent.TimeUnit.SECONDS) && proc.exitValue()==0)
        }
    }
}
