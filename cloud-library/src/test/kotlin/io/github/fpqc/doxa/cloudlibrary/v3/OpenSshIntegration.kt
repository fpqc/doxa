package io.github.fpqc.doxa.cloudlibrary.v3

import com.jcraft.jsch.JSch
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
    private val root get() = base.resolve("books")
    private val queue = TransferQueue()
    private var prior: ConnectionState? = null
    private var noExec = false
    private var execs = 0

    private fun setup(): RemoteSetup {
        val port = config.long("port").toInt()
        val login = config.text("account")
        val key = base.resolve("host.pub").readText().split(" ")
        val jsch = JSch()
        jsch.setKnownHosts("[127.0.0.1]:$port ${key[0]} ${key[1]}\n".byteInputStream())
        jsch.addIdentity(base.resolve("client").path)
        val session = jsch.getSession(login, "127.0.0.1", port)
        session.setConfig("StrictHostKeyChecking", "yes")
        session.setConfig("PreferredAuthentications", "publickey")
        session.timeout = 30_000
        session.connect(10_000)
        val raw = JschHost(session)
        // The temporary SFTP starting directory and exec cwd must agree. Do not install into a real home.
        val host = object : Host by raw {
            override val home get() = base.path
            override fun <T> execute(command: String, request: InputStream, consume: (InputStream) -> T): T {
                execs++
                check(command == "uname -m" ||
                    Regex("[.]/[.]local/lib/doxa-remote/[0-9a-f]{64}/doxa-remote( --version)?").matches(command))
                val launch = if (noExec && command != "uname -m") "exit 126" else command
                return raw.execute("cd '${base.path}' && $launch", request, consume)
            }
        }
        val endpoint = prior?.binding ?: Binding("127.0.0.1",port,login,config.text("pin"),root.path,id())
        return RemoteSetup(host, HelperBundle { assets.resolve(it).inputStream() }, endpoint, prior, queue)
    }

    private fun connect(mode: Mode): RemoteProvider = setup().use {
        val n = execs
        val proposal = it.propose(mode)
        if (proposal.warning) Assert.assertThrows(IllegalArgumentException::class.java) { it.accept(proposal) }
        it.accept(proposal, true).also { provider ->
            if (mode == Mode.SFTP) check(n == execs)
            check(prior == null || prior!!.binding == provider.state.binding)
            prior = provider.state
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
        observed.publish(record,op,null,src::inputStream) {
            intent = it
            check(root.resolve("staging/$op/content").hash() == digest)
        }
        check(root.resolve("objects/$digest/${key.generationId}/content").hash() == digest)
        check(client.request(Command.STATUS,requireNotNull(intent),op).text("recordDigest") == record.digest)
        observed.verify(record)
        check(reads == if (client.state.mode == Mode.SHELL) 0 else 1)
        partial.outputStream().use { observed.verify(record,it) }
        check(partial.hash() == digest && partial.renameTo(dest) && dest.hash() == digest)
        println("${client.state.mode} $mb MiB verified at all five boundaries")
        check(dest.delete() && src.delete())
        return record
    }

    private fun reading(client: RemoteProvider, r: EntryRecord) {
        val key = r.scope
        val clock = EventClock(1800000000000,0)
        val item = generation()
        repeat(2) { i ->
            val device = id()
            val writer = EventWriter(key,device,true)
            val events = mutableListOf<LibraryEvent>()
            fun add(kind:String, target:String, fields:JsonObject, version:String=generation()) {
                events += writer.draft(clock,events.size+1L,kind,target,null,fields,version)!!
            }
            if (i == 0) {
                add("metadata",generation(),buildJsonObject {
                    put("origin","user"); putJsonObject("fields") { put("title","Edited") }
                })
                add("visibility",generation(),buildJsonObject { put("hidden",true) })
                for (kind in listOf("bookmark","highlight")) add(kind,if(kind=="highlight") item else generation(),buildJsonObject {
                    put("action","create"); putJsonObject("fields") { putJsonObject("locator") { put("offset",27) } }
                })
            }
            val version = generation()
            add("note",item,buildJsonObject {
                put("versionId",version); put("text","version $i"); putJsonArray("supersedes") {}
            },version)
            val sent = client.push(client.pull(key),device,events) { _,_ -> }
            check(client.push(sent,device,events) { _,_ -> error("duplicate append") } == sent)
            for(seq in 1..2) client.request(Command.COMMIT,buildJsonObject {
                put("previousSequence",seq-1)
                putJsonObject("position") {
                    put("schema",3); put("generationId",key.generationId); put("libraryId",key.libraryId)
                    put("bookHash",key.bookHash); put("format","EPUB"); put("deviceId",device)
                    put("sequence",seq); put("updatedAtMillis",1800000000000L+seq)
                    putJsonObject("locator") { put("offset",seq+25) }
                }
            },id())
        }
    }

    private fun restore(records: List<EntryRecord>) {
        val expected = records.associateBy { it.scope.bookHash }
        val key = records.first().scope
        val before = snapshot()
        for (mode in listOf(Mode.SFTP,Mode.SHELL,Mode.SFTP,Mode.SHELL)) {
            val catalog = root.resolve("catalog")
            check(catalog.parentFile == root && !java.nio.file.Files.isSymbolicLink(catalog.toPath()))
            if(catalog.exists()) check(catalog.deleteRecursively())
            connect(mode).use { client ->
                repeat(2) {
                    val result = client.discover(rebuild=true)
                    check(result.source == Discovery.SCAN)
                    val scan = result.inventory
                    check(scan.books == expected && scan.problems.isEmpty()) { scan.problems.toString() }
                    val view = scan.views.getValue(key.bookHash)
                    check(view.hidden && view.metadata.text("title") == "Edited")
                    val projection = client.pull(key).history().project()
                    check(projection.items.size == 2 && projection.notes.values.single().conflict)
                    check(projection.notes.values.single().versions.map { v -> v.noteText }.toSet() == setOf("version 0","version 1"))
                    val positions = client.positions(key)
                    check(positions.size == 2 && positions.all { p -> p.long("sequence")==2L })
                    check(client.publishCatalog(scan) == Publication.PUBLISHED)
                    check(client.discover().source == Discovery.SHARED)
                }
            }
            check(before == snapshot())
            println("$mode full restore and repeat OK")
        }
    }

    private fun damage(records: List<EntryRecord>) {
        fun objectFile(n: Int, name: String) = records[n].scope.run {
            root.resolve("objects/$bookHash/$generationId/$name")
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
        for (mode in listOf(Mode.SHELL, Mode.SFTP)) connect(mode).use { client ->
            val inventory = client.inventory()
            check(inventory.books.values.single() == records.first())
            val issues = inventory.problems.values
            check(issues.any { it.contains("missingRecord") } && issues.any { it.contains("malformedRecord") } &&
                "Missing content" in issues && "Leftover files" in issues) { issues.toString() }
            val mismatch = Assert.assertThrows(IntegrityFailure::class.java) { client.verify(records.first()) }
            check(mismatch.reason == "Digest mismatch")
            check(client.publishCatalog(inventory.copy(projected=true)) == Publication.LOCAL_ONLY)
            check(client.cleanRevision() == inventory.revision && snapshot() == damaged)
        }
        flip()
        deleted.writeBytes(records[1].encoded())
        truncated.writeBytes(records[2].encoded())
        check(saved.renameTo(missing) && orphan.resolve("content").delete() && orphan.delete())
    }

    private fun race(sameHash: Boolean) {
        connect(Mode.SHELL).use { first ->
            connect(Mode.SHELL).use { second ->
                val before = first.inventory()
                val barrier = java.util.concurrent.CyclicBarrier(2)
                val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
                try {
                    val attempts = listOf(first,second).mapIndexed { i, client ->
                        val bytes = "concurrent-$sameHash-${if(sameHash) 0 else i}".toByteArray()
                        val key = BookGeneration(before.library,bytes.sha(),generation())
                        val book = EntryRecord.create(key,bytes.size.toLong(),"race.epub","EPUB",buildJsonObject {},1)
                        pool.submit(java.util.concurrent.Callable {
                            runCatching {
                                client.publish(book,id(),null,bytes::inputStream) {
                                    barrier.await(15,java.util.concurrent.TimeUnit.SECONDS)
                                }
                            }.exceptionOrNull()
                        })
                    }
                    val outcomes = attempts.map { it.get(45,java.util.concurrent.TimeUnit.SECONDS) }
                    check(outcomes.count { it == null } == 1) { outcomes.toString() }
                    val loser = outcomes.filterNotNull().single()
                    check(loser is SetupFailure) { loser.toString() }
                    val after = first.inventory()
                    check(after.revision == before.revision+2 && after.books.size == before.books.size+1)
                    val added = (after.books-before.books.keys).values.single()
                    second.verify(added)
                    println("Concurrent publication sameHash=$sameHash loser=${loser.reason}")
                } finally {
                    pool.shutdownNow()
                }
            }
        }
    }

    private fun exercise() {
        check(root.mkdir())
        setup().use { check(it.propose(Mode.SHELL).action == Approval.INSTALL) }
        check(!base.resolve(".local").exists() && root.list()!!.isEmpty())
        noExec = true
        setup().use {
            val request = it.propose(Mode.SHELL)
            val error = Assert.assertThrows(SetupFailure::class.java) { it.accept(request) }
            check(error.reason.contains("execution"))
        }
        check(root.list()!!.isEmpty())
        noExec = false
        val records = mutableListOf<EntryRecord>()
        for(mode in listOf(Mode.SHELL,Mode.SFTP)) connect(mode).use { client ->
            for (size in listOf(150,200)) records += roundTrip(client,size)
            if(mode == Mode.SHELL) reading(client,records.first())
        }
        restore(records)
        val r = records.last()
        connect(Mode.SHELL).use { client ->
            val plan = client.prepareRemoval(r,id(),null,1800000000000)
            Assert.assertThrows(IllegalArgumentException::class.java) { client.removeConfirmed(plan,"wrong") }
            client.verify(r)
            check(client.removeConfirmed(plan,plan.digest) == "complete")
            check(r.scope.bookHash in client.inventory().retired)
            val successor = EntryRecord.create(r.scope.copy(generationId=generation()),r.length,r.name,r.format,r.metadata,2,
                predecessor=plan.scope.getValue("tombstone").jsonObject.canonical().sha())
            val src = base.resolve("readd")
            val random = java.util.Random(200L+Mode.SFTP.ordinal)
            val bytes = ByteArray(1024*1024)
            src.outputStream().use { out -> repeat(200) { random.nextBytes(bytes);out.write(bytes) } }
            check(src.hash()==r.scope.bookHash)
            client.publish(successor,id(),null,src::inputStream) {}
            check(client.pull(successor.scope).segments.isEmpty())
            records[records.lastIndex] = successor
        }
        restore(records)
        damage(records)
        race(true)
        race(false)
        val old = requireNotNull(prior).installed.single()
        val tree = snapshot()
        setup().use { it.removal(old) }
        check(base.resolve(old.path).isFile)
        setup().use { prior = it.uninstall(it.removal(old)) }
        check(!base.resolve(old.path).exists() && snapshot()==tree)
        connect(Mode.SFTP).use { check(it.inventory().books.size == 6) }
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
