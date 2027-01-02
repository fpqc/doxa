package io.github.fpqc.doxa.cloudlibrary.v3

import io.github.fpqc.doxa.cloudlibrary.v4.*
import io.github.fpqc.doxa.cloudlibrary.SftpLibrary
import io.github.fpqc.doxa.cloudlibrary.UntrustedServer
import io.github.fpqc.doxa.cloudlibrary.SshAddress
import io.github.fpqc.doxa.cloudlibrary.SshRoutes
import io.github.fpqc.doxa.cloudlibrary.VerifiedRoute
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.*
import java.util.UUID

class RemoteSetupTest {
    @get:Rule val temp = TemporaryFolder()
    private fun id() = UUID.randomUUID().toString()
    private val binding = Binding("test", 22, "reader", "SHA256:pin", "/books", id())
    private val identity = OwnerIdentity(binding, id())
    private fun bundle(salt: String = "", corrupt: Boolean = false, wrong: Boolean = false, schema: Int = 4): HelperBundle {
        val manifest = buildJsonObject {
            put("schema", schema)
            put("version", "0.1.0")
            for (name in listOf("minProtocol", "maxProtocol", "protocol")) put(name, "1.0")
            put("sourceDigest", "a".repeat(64))
            put("sourceRevision", "b".repeat(40))
            putJsonObject("targets") {
                for (entry in Architecture.entries) putJsonObject(entry.target) {
                    put("target", if (wrong) "incorrect" else entry.target)
                    put("architecture", entry.target.substringBefore('-'))
                    val bytes = (entry.target + salt).toByteArray()
                    put("length", bytes.size)
                    put("sha256", bytes.sha())
                }
            }
        }
        return HelperBundle { file ->
            if (file == "manifest.json") manifest.canonical().inputStream()
            else (file + salt).toByteArray().also { if (corrupt) it[0] = 0 }.inputStream()
        }
    }

    @Test fun standaloneKeysRequireConsentAndPreservePersonalSftp() {
        val host = Fixture()
        val assets = bundle()
        assertThrows(SetupFailure::class.java) { host.keyTool(assets, false) }
        assertThrows(SetupFailure::class.java) { host.keyTool(bundle(corrupt = true), true) }
        assertTrue(host.list(host.home).isEmpty())
        val tool = host.keyTool(assets, true)
        assertTrue(tool.startsWith("./$KEY_TOOLS/"))
        assertEquals(tool, host.keyTool(assets, false))
        host.requireHelperAbsent()
        val path = host.home + tool.drop(1)
        host.chmod(path, 511)
        assertThrows(SetupFailure::class.java) { host.keyTool(assets, true) }
        host.chmod(path, 448)
        val bytes = host.get(path).use { it.readBytes() }
        bytes[0] = 0
        host.put(path, bytes.inputStream())
        assertThrows(SetupFailure::class.java) { host.keyTool(assets, true) }
        assertArrayEquals(bytes, host.get(path).use { it.readBytes() })
    }

    @Test fun reuseMatchingGateAndLeaveOlderGateInPlace() {
        val host = Fixture()
        val assets = bundle()
        Installer(host, assets, binding.root).checkTree(true)
        val path = host.home + "/" + GATE
        val current = assets.bytes(assets.artifact(Architecture.X64))
        host.put(path, current.inputStream())
        assertEquals("./$GATE", host.keyTool(assets, false))
        assertNull(host.stat(host.home + "/" + KEY_TOOLS))
        val newer = bundle("new")
        assertThrows(SetupFailure::class.java) { host.keyTool(newer, false) }
        assertTrue(host.keyTool(newer, true).startsWith("./$KEY_TOOLS/"))
        assertArrayEquals(current, host.get(path).use { it.readBytes() })
        assertThrows(SetupFailure::class.java) { host.requireHelperAbsent() }
    }

    @Test fun canonicalFramesMatchHelperVectors() {
        val vectors = checkNotNull(javaClass.getResource("/canonical-vectors.json")) {
            "Missing Cloud Librarian canonical vectors on the test classpath"
        }
        val rows = Json.parseToJsonElement(vectors.readText()).jsonArray
        for (row in rows) {
            val bytes = row.jsonObject.text("canonical").toByteArray()
            assertEquals(row.jsonObject.text("sha256"), decode(bytes).canonical().sha())
        }
        assertThrows(IllegalArgumentException::class.java) { decode("""{"x":1,"x":2}""".toByteArray()) }
        assertThrows(IllegalArgumentException::class.java) { decode("""{"x":1} """.toByteArray()) }
    }
    @Test fun exactArchitecturesAndAllAssets() {
        for ((raw, arch) in mapOf("x86_64" to Architecture.X64, "armv7l" to Architecture.ARM32,
            "armv8l" to Architecture.ARM32, "aarch64" to Architecture.ARM64)) {
            assertEquals(arch, Architecture.detect((raw + "\n").toByteArray()))
            val corrupt = bundle(corrupt = true)
            assertThrows(SetupFailure::class.java) { corrupt.bytes(corrupt.artifact(arch)) }
        }
        assertThrows(IllegalArgumentException::class.java) { bundle(wrong = true).artifact(Architecture.X64) }
        for (schema in listOf(3, 5)) {
            assertThrows(IllegalArgumentException::class.java) { bundle(schema = schema).artifact(Architecture.X64) }
        }
        for (bad in listOf("", "x86_64\nx86_64", "armv7l ", "a".repeat(66), "x86_64\u0000")) {
            assertThrows(SetupFailure::class.java) { Architecture.detect(bad.toByteArray()) }
        }
        assertTrue(assertThrows(SetupFailure::class.java) {
            Architecture.detect("riscv64".toByteArray())
        }.reason.contains("riscv64"))
    }

    @Test fun featuresAreAdditiveAndExplicit() {
        val legacy = buildJsonObject {}
        legacy.requireFeature("owner-handoff-v1")
        assertThrows(SetupFailure::class.java) { legacy.requireFeature("owner-repair-v1") }
        val newer = buildJsonObject {
            putJsonArray("features") { add("library-v4"); add("unknown-future-feature") }
        }
        newer.requireFeature("library-v4")
        assertThrows(SetupFailure::class.java) { newer.requireFeature("owner-handoff-v1") }
    }

    @Test fun sftpOnlyLoopback() {
        val root = temp.newFolder()
        val books = root.resolve("books").also { it.mkdir() }
        val password = id()
        val server = SshServer.setUpDefaultServer()
        server.host = "127.0.0.1"
        server.port = 0
        server.keyPairProvider = SimpleGeneratorHostKeyProvider(temp.root.resolve("host").toPath())
        server.fileSystemFactory = VirtualFileSystemFactory(root.toPath())
        server.subsystemFactories = listOf(SftpSubsystemFactory.Builder().build())
        val logins = java.util.concurrent.atomic.AtomicInteger()
        server.setPasswordAuthenticator { user, secret, _ ->
            logins.incrementAndGet()
            user == "reader" && secret == password
        }
        server.start()
        try {
            val queue = TransferQueue()
            fun login(pin: String?, prior: ConnectionState? = null) =
                SftpLibrary("127.0.0.1", server.port, "reader", "/books", pin, password)
                    .prepareRemote(HelperBundle { error("No asset access") }, queue, libraryId = prior?.binding?.libraryId ?: id())
            val pin = assertThrows(UntrustedServer::class.java) { login(null) }.fingerprint
            assertThrows(UntrustedServer::class.java) { login("wrong pin") }
            val address = SshAddress("127.0.0.1", server.port)
            assertEquals(pin, assertThrows(UntrustedServer::class.java) {
                SshRoutes.verify(address, "reader", "old pin")
            }.fingerprint)
            SshRoutes.verify(address, "reader", pin)
            assertEquals(0, logins.get())
            val routeKey = SshRoutes.key("previous.invalid", 22, "reader", "SHA256:old")
            SshRoutes.restore(routeKey, VerifiedRoute(address, pin))
            try {
                SftpLibrary("previous.invalid", 22, "reader", HOME_LIBRARY, "SHA256:old", password)
                    .prepareRemote(HelperBundle { error("No asset access") }, queue).use {
                        val plan = it.planOwner(false)
                        assertEquals("/Library", plan.binding.root)
                        assertFalse(root.resolve("Library").exists())
                        it.openPersonal(plan, true).close()
                        assertTrue(root.resolve("Library/library.json").isFile)
                    }
            } finally { SshRoutes.clear() }
            assertThrows(Exception::class.java) {
                SftpLibrary("127.0.0.1",server.port,"reader","/books",pin,id())
                    .prepareRemote(HelperBundle { error("No asset access") },queue).close()
            }
            assertTrue(logins.get()>0 && books.list()!!.isEmpty())
            val state = login(pin).use { setup ->
                val request = setup.planOwner(false)
                assertTrue(request.warning)
                assertThrows(SetupFailure::class.java) { setup.openPersonal(request, false) }
                assertTrue(books.list()!!.isEmpty())
                setup.openPersonal(request, true).use { provider ->
                    val bytes = ByteArray(98127) { it.toByte() }
                    val args = buildJsonObject {
                        put("kind", "content"); put("sha256", bytes.sha()); put("length", bytes.size)
                    }
                    val op = id()
                    provider.request(Command.STAGE, args, op, bytes.inputStream())
                    val hash = provider.request(Command.HASH, buildJsonObject {
                        put("stageId", op); put("kind", "content")
                    })
                    assertEquals(bytes.sha(), hash.text("sha256"))
                    val g = id().replaceRange(14, 15, "7")
                    val record = buildJsonObject {
                        put("schema", 3); put("generationId", g); put("libraryId", provider.state.binding.libraryId)
                        put("sha256", bytes.sha()); put("length", bytes.size)
                        put("format", "EPUB"); put("originalFilename", "Test.epub")
                        put("importedAtMillis", 1); put("predecessorTombstoneDigest", JsonNull)
                        putJsonObject("provenance") { put("kind", "local"); put("id", "fixture") }
                        putJsonObject("metadata") {}
                    }.canonical()
                    provider.request(Command.STAGE, buildJsonObject {
                        put("kind", "record"); put("length", record.size); put("sha256", record.sha())
                    }, op, record.inputStream())
                    val publish = buildJsonObject {
                        putJsonObject("scope") {
                            put("action", "publish"); put("expectedRevision", 0); put("generationId", g)
                            put("sha256", bytes.sha()); put("length", bytes.size)
                            put("recordDigest", record.sha()); put("predecessorTombstoneDigest", JsonNull)
                        }
                    }
                    val receipt = provider.request(Command.COMMIT, publish, op)
                    assertEquals(receipt, provider.request(Command.STATUS, publish, op))
                    assertEquals(2L, provider.request(Command.STAT).long("revision"))
                    assertEquals("object", provider.request(Command.SCAN).getValue("entries").jsonArray.single().jsonObject.text("kind"))
                    val out = ByteArrayOutputStream()
                    provider.request(Command.READ, buildJsonObject {
                        put("sha256", bytes.sha()); put("generationId", g); put("kind", "content")
                    }, output = out)
                    assertArrayEquals(bytes, out.toByteArray())
                    // Damage a disposable object without changing its size or revision.
                    val content = books.resolve("objects/${bytes.sha()}.$g/content")
                    assertArrayEquals(bytes, content.readBytes())
                    content.writeBytes(ByteArray(bytes.size))
                    assertThrows(IntegrityFailure::class.java) {
                        provider.request(Command.READ, buildJsonObject {
                            put("sha256", bytes.sha()); put("generationId", g); put("kind", "content")
                        }, output = ByteArrayOutputStream())
                    }
                    assertArrayEquals(ByteArray(bytes.size), content.readBytes())
                    content.writeBytes(bytes)
                    val original = provider.inventory().books.getValue(bytes.sha())
                    provider.verify(original)
                    val fresh = "fresh book".toByteArray()
                    val cover = byteArrayOf(1,2,3)
                    val rec = EntryRecord.create(original.scope.copy(bookHash=fresh.sha()),
                        fresh.size.toLong(),"file.epub","EPUB",buildJsonObject {},100,cover)
                    val index = provider.publish(rec,id(),cover,{fresh.inputStream()}) {}
                    assertEquals(rec,index.books[fresh.sha()])
                    assertArrayEquals(cover,provider.cover(rec))
                    provider.publish(rec,id(),null,{ error("duplicate") }) {}
                    provider.verify(rec)
                    provider.state
                }
            }
            assertFalse(Json.encodeToString(state).contains(password))
            login(pin, state).use { saved ->
                saved.openPersonal(saved.planOwner(false, state), true).use { provider ->
                    val revision = provider.cleanRevision()
                    server.activeSessions.forEach { it.close(true).await(5000) }
                    assertThrows(CloudConnectionLost::class.java) { provider.cleanRevision() }
                    login(pin, state).use { fresh ->
                        fresh.openPersonal(fresh.planOwner(false, state), true).use { assertEquals(revision, it.cleanRevision()) }
                    }
                }
            }
            login(pin, state).use { assertFalse(it.planOwner(false, state).warning) }
            login(pin, state).use {
                assertTrue(it.planOwner(false, state.copy(sftpWarningAccepted = false)).warning)
                assertThrows(SetupFailure::class.java) { it.planOwner(false, state.copy(profileId = id())) }
            }
            fun snapshot() = books.walk().associate { it.relativeTo(books).path to
                if (it.isDirectory) "dir" else it.readBytes().sha() }
            for (schema in listOf(1, 2, 3, 4)) {
                val file = books.resolve("library.json")
                file.writeBytes(JsonObject(decode(file.readBytes()) + ("schema" to JsonPrimitive(schema))).canonical())
                if (schema == 4) books.resolve("doxa-v2").mkdir()
                val before = snapshot()
                for (mode in listOf(Mode.SFTP, Mode.SHELL)) {
                    login(pin).use { assertThrows(SetupFailure::class.java) { it.planOwner(mode == Mode.SHELL) } }
                    assertEquals(before, snapshot())
                }
            }
        } finally { server.stop(true) }
    }

    @Test fun fullSftpScanChecksOneBindingAtBothEndsRegardlessOfPageCount() {
        val disk = Fixture()
        val expected = List(257) { i ->
            val content = "book-$i".encodeToByteArray()
            val key = BookGeneration(binding.libraryId, content.sha(), kotlin.uuid.Uuid.generateV7().toString())
            val dir = "/books/objects/${key.bookHash}.${key.generationId}"
            val record = EntryRecord.create(key, content.size.toLong(), "$i.epub", "EPUB", buildJsonObject {}, 1)
            disk.mkdir(dir)
            disk.put("$dir/content", content.inputStream())
            disk.put("$dir/record.json", record.encoded().inputStream())
            record
        }.associateBy { it.scope.bookHash }.toSortedMap()
        var headers = 0
        var listings = 0
        val host = object : Host by disk {
            override fun get(path: String): InputStream {
                if (path == "/books/library.json") headers++
                return disk.get(path)
            }
            override fun list(path: String): List<String> {
                if (path == "/books/objects") listings++
                return disk.list(path)
            }
        }
        val client = sftp(host)
        val result = client.inventory()
        assertEquals(expected, result.books)
        assertEquals(expected.keys.toList(), result.books.keys.toList())
        assertEquals(1, listings)
        assertEquals(4, headers)

        // Explicit page clients still require an unchanged revision for the exact next cursor.
        val first = client.request(Command.SCAN, buildJsonObject { put("records", true) })
        assertEquals(128, first.getValue("entries").jsonArray.size)
        val next = buildJsonObject {
            put("records", true)
            put("cursor", first.text("cursor"))
            put("revision", first.long("revision"))
        }
        disk.put("/books/revision", ByteArray(2).inputStream())
        assertThrows(IllegalArgumentException::class.java) { client.request(Command.SCAN, next) }
    }

    @Test fun changedStoreOrTokenDiscardsAllSftpRowsBeforeDelivery() {
        val disk = Fixture()
        disk.mkdir("/books/staging/unexpected")
        var change: () -> Unit = {}
        val host = object : Host by disk {
            override fun list(path: String) = disk.list(path).also {
                if (path == "/books/staging") change()
            }
        }
        val client = sftp(host)
        var rows = 0
        fun revision(n: Int) = disk.put("/books/revision", ByteArray(n).inputStream())
        for (next in listOf(0, 3, 4)) {
            revision(2)
            change = { revision(next) }
            assertThrows(IllegalStateException::class.java) { client.streamScan(2) { rows++ } }
        }
        revision(2)
        val original = disk.get("/books/library.json").use { it.readBytes() }
        val replacement = JsonObject(decode(original) + ("libraryId" to JsonPrimitive(id()))).canonical()
        change = { disk.put("/books/library.json", replacement.inputStream()) }
        assertThrows(SetupFailure::class.java) { client.streamScan(2) { rows++ } }
        assertEquals(0, rows)
        disk.put("/books/library.json", original.inputStream())
        change = {}
        client.streamScan(2) { rows++ }
        assertEquals(1, rows)
    }

    @Test fun boundedRecordSlotsSurviveFailuresAndModeSwitch() {
        val disk = Fixture()
        var replace = false
        var fail = false
        val client = sftp(object : Host by disk {
            override val atomicReplace get() = replace
            override fun rename(from: String, to: String) {
                if (to.endsWith("/current") || to.endsWith("/alternate")) {
                    if (fail) throw IOException()
                    if (!replace) check(stat(to) == null)
                }
                disk.rename(from, to)
            }
        })
        fun slot(name: String) = disk.get("/books/catalog/$name").use { it.readBytes() }
        val first = client.inventory()
        assertEquals(Publication.PUBLISHED, client.publishRecords(first))
        val old = slot("current")
        disk.put("/books/revision", ByteArray(2).inputStream())
        val second = client.inventory()
        assertEquals(Publication.PUBLISHED, client.publishRecords(second))
        assertArrayEquals(old, slot("current"))
        val good = slot("alternate")
        fail = true
        assertEquals(Publication.UNCONFIRMED, client.publishRecords(second))
        assertArrayEquals(good, slot("alternate"))
        assertEquals(second.revision, sftp(disk).ownerRecords(false).revision)
        fail = false
        replace = true
        assertEquals(Publication.PUBLISHED, client.publishRecords(second))
        val rebuilt = slot("current")
        assertFalse(rebuilt.contentEquals(old))
        fail = true
        assertEquals(Publication.UNCONFIRMED, client.publishRecords(second))
        assertArrayEquals(rebuilt, slot("current"))
        for (name in catalogSlots) disk.put("/books/catalog/$name", rebuilt.copyOf(90).inputStream())
        assertEquals(second.books, sftp(disk).ownerRecords(false).books)
        assertEquals(Publication.LOCAL_ONLY, client.publishRecords(first))
    }

    @Test fun lostRecordSlotReplyLeavesAReadableSnapshot() {
        val disk = Fixture()
        val client = sftp(object : Host by disk {
            override fun rename(from: String, to: String) {
                disk.rename(from, to)
                if (to.endsWith("/current")) throw IOException("lost reply")
            }
        })
        val original = client.publish(record(), id(), null, testBytes::inputStream) {}
        assertEquals(Publication.UNCONFIRMED, client.publishRecords(original))
        val reopened = sftp(object : Host by disk {
            override fun list(path: String): List<String> {
                check(path != "/books/objects")
                return disk.list(path)
            }
        })
        assertEquals(original.books, reopened.ownerRecords(false).books)
    }

    @Test fun recordCacheExcludesPersonalViewsAndValidatesBindingAndBytes() {
        val base = sftp(Fixture()).inventory()
        val book = record()
        val hash = book.scope.bookHash
        val data = base.copy(books = mapOf(hash to book),
            views = mapOf(hash to CatalogView(buildJsonObject { put("title", "Updated") }, true)))
        val bytes = CatalogCodec.encodeRecords(data)
        val read = CatalogCodec.readRecords(bytes, binding.libraryId, 0)
        assertEquals(data.books, read.books)
        assertTrue(read.views.isEmpty())
        assertTrue(runCatching { CatalogCodec.readRecords(bytes, id(), 0) }.isFailure)
        assertTrue(runCatching { CatalogCodec.readRecords(bytes, binding.libraryId, 2) }.isFailure)
        bytes[12] = 0
        assertTrue(runCatching { CatalogCodec.readRecords(bytes, binding.libraryId) }.isFailure)
    }

    private fun sftp(host: Host) = SftpProvider(host, ConnectionState(binding,Mode.SFTP,sftpWarningAccepted=true), identity)
    private val testBytes = "fixture".toByteArray()
    private fun record(parent: String? = null) = EntryRecord.create(
        BookGeneration(binding.libraryId,testBytes.sha(),kotlin.uuid.Uuid.generateV7().toString()),
        testBytes.size.toLong(),"fixture.epub","EPUB",buildJsonObject {},1,predecessor=parent)

    private fun gated(): GateProvider = with(GateFixture(temp, binding)) {
        install()
        val admin = GateAdmin(hostFor(null), endpoint)
        val identity = OwnerIdentity(endpoint, id())
        val status = admin.initialize(identity)
        val device = GateGrant(identity, status.rootId, newDevicePublicKey())
        admin.grant(device)
        admin.activate(status, device, exclusive = true)
        GateProvider.open(hostFor(device), device)
    }

    @Test fun legacyFilesAndCommandsCannotAffectProfileData() {
        val disk = Fixture()
        val client = sftp(disk)
        val book = record()
        client.publish(book, id(), null, testBytes::inputStream) {}
        assertEquals(client.request(Command.SCAN), client.request(Command.LIST))
        val dir = "/books/sidecars/" + book.scope.bookHash
        disk.mkdir(dir)
        val device = "$dir/${book.scope.generationId}"
        disk.mkdir(device)
        disk.put("$device/position.json", "old".byteInputStream())
        val before = removalFixtureSnapshot()
        assertThrows(SetupFailure::class.java) { client.inventory() }
        for (kind in listOf("position", "segment", "manifest", "catalog")) {
            assertThrows(SetupFailure::class.java) {
                client.request(Command.HASH, book.scope.address(kind))
            }
            assertThrows(SetupFailure::class.java) {
                client.stage(id(), kind, testBytes)
            }
        }
        assertThrows(SetupFailure::class.java) {
            client.request(Command.COMMIT, buildJsonObject { putJsonObject("position") {} }, id())
        }
        assertEquals(before, removalFixtureSnapshot())
    }

    @Test fun retiredGenerationStillReportsLateSharedMetadata() {
        val disk = Fixture()
        val client = sftp(disk)
        val key = record().scope
        val path = "/books/lifecycle/" + key.bookHash
        disk.mkdir(path)
        val tombstone = buildJsonObject {
            put("sha256", key.bookHash)
            put("generationId", key.generationId)
            put("libraryId", key.libraryId)
            put("predecessorTombstoneDigest", JsonNull)
        }.canonical()
        disk.put("$path/${tombstone.sha()}.json", tombstone.inputStream())
        val metadata = "/books/sidecars/${key.bookHash}.${key.generationId}.json"
        disk.put(metadata, "late metadata".byteInputStream())
        val before = removalFixtureSnapshot()
        val data = client.inventory()
        assertTrue(data.books.isEmpty())
        assertEquals(setOf(key.bookHash), data.retired)
        assertTrue(data.problems.keys.single().startsWith("leftover-"))
        assertEquals(before, removalFixtureSnapshot())
    }

    @Test fun personalSftpRefusesPermanentRemovalBeforePreparingAnApproval() {
        val client = OwnerLibrary.connect(Fixture(), binding, false, null)
        val book = record()
        client.publish(book, id(), null, testBytes::inputStream) {}
        val before = removalFixtureSnapshot()
        assertThrows(SetupFailure::class.java) { client.prepareRemoval(book, id(), null, 1L) }
        assertThrows(SetupFailure::class.java) { client.request(Command.DELETE, operation = id()) }
        assertEquals(before, removalFixtureSnapshot())
    }

    @Test fun addAgainRequiresTheLatestDeletionAndANewGeneration() {
        val phone = gated()
        var entry = record()
        phone.publish(entry,id(),null,testBytes::inputStream) {}
        val hash = entry.scope.bookHash
        repeat(3) {
            assertNull(phone.deletionHead(hash))
            val plan = phone.prepareRemoval(entry,id(),null,4)
            assertEquals("complete",phone.removeConfirmed(plan,plan.digest))
            val head = plan.scope.getValue("tombstone").canonical().sha()
            assertEquals(head,phone.deletionHead(hash))
            val next = record(head)
            assertNotEquals(entry.scope,next.scope)
            phone.publish(next,id(),null,testBytes::inputStream) {}
            assertEquals(next,phone.inventory().books[hash])
            assertNull(phone.read(ProfileFile(ProfileKind.PROGRESS, next.scope)))
            assertTrue(runCatching { phone.publish(record(head),id(),null,testBytes::inputStream) {} }.isFailure)
            entry = next
        }
    }

    @Test fun oldDeletionHeadRequiresUnambiguousEvidence() {
        assertEquals("b",deletionHeadOf(mapOf("b" to null)))
        assertNull(deletionHeadOf(mapOf("b" to null,"a" to null)))
        assertNull(deletionHeadOf(mapOf("b" to true,"a" to true)))
        assertNull(deletionHeadOf(mapOf("b" to true,"a" to null)))
        assertNull(deletionHeadOf(mapOf("b" to false)))
    }

    private fun publishForRemoval(client: RemoteProvider, name: String): EntryRecord {
        val bytes = name.encodeToByteArray()
        val key = BookGeneration(binding.libraryId, bytes.sha(), kotlin.uuid.Uuid.generateV7().toString())
        val book = EntryRecord.create(key, bytes.size.toLong(), "$name.epub", "EPUB", buildJsonObject {}, 1)
        client.publish(book, id(), null, bytes::inputStream) {}
        return book
    }

    private fun removalFixtureSnapshot() = temp.root.walkTopDown().associate {
        it.relativeTo(temp.root).path to if (it.isFile) it.readBytes().sha() else null
    }

    @Test fun batchApprovalsBindEachLocalEffectAndRevisionInSelectionOrder() {
        val client = gated()
        val chosen = listOf("one", "two", "three").map { publishForRemoval(client, it) to "local-$it" }
            .sortedByDescending { it.first.scope.bookHash }
        val base = client.cleanRevision()
        val before = removalFixtureSnapshot()
        val device = id()
        val plans = client.prepareRemovals(chosen, device, 1800000000001L)
        assertEquals(before, removalFixtureSnapshot())
        assertEquals(chosen.size, plans.size)
        assertEquals(plans.size, plans.map { it.op }.distinct().size)
        plans.forEachIndexed { index, plan ->
            val (book, localId) = chosen[index]
            assertEquals(base + 2L * index, plan.scope.long("expectedRevision"))
            assertEquals(book.scope.bookHash, plan.scope.text("sha256"))
            assertEquals(book.scope.generationId, plan.scope.text("generationId"))
            assertEquals(book.digest, plan.scope.text("recordDigest"))
            assertEquals(buildJsonArray { add(localId.encodeToByteArray().sha()) }, plan.scope["localEffects"])
            assertEquals(device, plan.scope.getValue("tombstone").jsonObject.text("deviceId"))
        }
        assertThrows(IllegalStateException::class.java) { client.removeConfirmed(plans[1], plans[1].digest) }
        assertThrows(IllegalArgumentException::class.java) { client.removeConfirmed(plans[0], plans[1].digest) }
        assertEquals(before, removalFixtureSnapshot())
        for (plan in plans) assertEquals("complete", client.removeConfirmed(plan, plan.digest))
        val after = client.inventory()
        assertEquals(base + 2L * plans.size, after.revision)
        assertTrue(after.books.isEmpty())
        chosen.forEach { assertTrue(it.first.scope.bookHash in after.retired) }
    }

    @Test fun interveningPublicationStopsTheRemainingApprovals() {
        val client = gated()
        val first = publishForRemoval(client, "first")
        val second = publishForRemoval(client, "second")
        val plans = client.prepareRemovals(listOf(first to "a", second to "b"), id(), 1800000000001L)
        assertEquals("complete", client.removeConfirmed(plans[0], plans[0].digest))
        val third = publishForRemoval(client, "third")
        val before = removalFixtureSnapshot()
        assertThrows(IllegalStateException::class.java) { client.removeConfirmed(plans[1], plans[1].digest) }
        assertEquals(before, removalFixtureSnapshot())
        assertEquals(listOf(second, third).associateBy { it.scope.bookHash }, client.inventory().books)
    }

    @Test fun repeatedHashAndStaleGenerationRejectTheWholeBatchWithoutWrites() {
        val client = gated()
        val current = record()
        client.publish(current, id(), null, testBytes::inputStream) {}
        val other = publishForRemoval(client, "other")
        val stale = record()
        val before = removalFixtureSnapshot()
        for (selection in listOf(listOf(current, current), listOf(other, stale))) {
            val chosen = selection.mapIndexed { index, book -> book to "local-$index" }
            assertTrue(runCatching { client.prepareRemovals(chosen, id(), 1800000000001L) }.isFailure)
            assertEquals(before, removalFixtureSnapshot())
        }
    }

    @Test fun lostPublicationCanOnlyBeFinalizedWithEvidence() {
        for (afterRename in listOf(false,true)) {
            val disk = Fixture()
            val first = sftp(object : Host by disk {
                override fun publish(from: String, to: String) {
                    if (to.startsWith("/books/objects/")) {
                        if (afterRename) disk.rename(from,to)
                        throw IOException("disconnect")
                    }
                    disk.rename(from,to)
                }
            })
            val op = id()
            lateinit var intent: JsonObject
            val book = record()
            assertThrows(IOException::class.java) {
                first.publish(book,op,null,testBytes::inputStream) { intent=it }
            }
            val peer = sftp(disk)
            assertThrows(SetupFailure::class.java) { peer.discover(rebuild=true) }
            val final = JsonObject(intent+("finalizeOnly" to JsonPrimitive(true)))
            if (afterRename) {
                repeat(2) { assertEquals("complete",peer.request(Command.COMMIT,final,op).text("state")) }
                peer.verify(book)
                assertEquals(2L,peer.cleanRevision())
            } else {
                assertThrows(IllegalArgumentException::class.java) { peer.request(Command.COMMIT,final,op) }
                assertEquals(1L,peer.request(Command.STAT).long("revision"))
            }
        }
    }

    @Test fun helperRejectsUnsafeParentsAndInterruptedInstalls() {
        for (foreign in listOf(true,false)) {
            val disk = Fixture()
            val parent = disk.home + "/.local"
            disk.mkdir(parent)
            val host = object: Host by disk {
                override fun stat(path:String) = disk.stat(path)?.let {
                    when {
                        path!=parent -> it
                        foreign -> it.copy(uid=500)
                        else -> it.copy(mode=511)
                    }
                }
            }
            val issue = assertThrows(SetupFailure::class.java) { Installer(host, bundle(), binding.root).checkTree(false) }
            assertTrue(issue.reason.contains(if(foreign) "owner" else "permissions"))
            assertTrue(disk.list(parent).isEmpty())
        }
        val disk = Fixture()
        val broken = object: Host by disk {
            override fun rename(from:String,to:String) {
                if (from.contains("/.stage-")) throw IOException("lost install")
                disk.rename(from,to)
            }
        }
        val tools = bundle()
        val entry = tools.artifact(Architecture.X64)
        assertThrows(IOException::class.java) { Installer(broken, tools, null, keySetup = true).install(entry) }
        assertTrue(disk.commands.isEmpty())
        val retry = Installer(disk, tools, null, keySetup = true)
        retry.install(entry)
        assertTrue(retry.verify(ArtifactRecord(entry.digest, entry.size)))
        disk.requireHelperAbsent()
    }

    @Test fun abortedScansCannotReplaceAcceptedCatalogOrPublish() {
        for (fault in listOf("offline","changed","odd","cancel")) {
            val disk=Fixture()
            val provider=sftp(disk)
            val book=record()
            val accepted=provider.publish(book,id(),null,testBytes::inputStream) {}
            assertEquals(Publication.PUBLISHED,provider.publishRecords(accepted))
            val path="/books/catalog/current"
            val before=disk.get(path).use { it.readBytes() }
            val interrupted=object:RemoteProvider by provider {
                override fun request(command:Command,args:JsonObject,operation:String?,input:InputStream?,output:OutputStream?):JsonObject {
                    check(!command.writes)
                    val reply=provider.request(command,args,operation,input,output)
                    if(command==Command.SCAN) when(fault) {
                        "offline" -> throw IOException("lost listing")
                        "cancel" -> throw java.util.concurrent.CancellationException()
                        else -> disk.put("/books/revision",ByteArray(if(fault=="odd") 3 else 4).inputStream())
                    }
                    return reply
                }
            }
            assertTrue(runCatching { interrupted.inventory(accepted, inspectDamage = true) }.isFailure)
            assertEquals(book,accepted.books.getValue(book.scope.bookHash))
            assertArrayEquals(before,disk.get(path).use { it.readBytes() })
        }
    }

    @Test fun damagedEvidenceNeverAuthorizesPublishingOrPurgingTheProjection() {
        val disk=Fixture()
        val provider=sftp(disk)
        val book=record()
        val op=id()
        val cached=provider.publish(book,op,null,testBytes::inputStream) {}
        val h=book.scope.bookHash
        val dir="/books/objects/$h."+book.scope.generationId
        disk.remove("$dir/record.json",false)
        val readOnly=object:RemoteProvider by provider { override val readOnly=true }
        val restored=readOnly.inventory(cached, inspectDamage = true)
        val recovered=restored.books.getValue(h)
        assertTrue(recovered.damage!!.proved)
        assertEquals(book.name,recovered.name)
        assertEquals(Publication.LOCAL_ONLY,provider.publishRecords(restored))
        assertTrue(runCatching { provider.prepareRemoval(recovered,id(),null,2) }.isFailure)
        disk.remove("/books/operations/$op/receipt.json",false)
        assertTrue(runCatching { provider.confirmRecord(recovered) }.isFailure)
        val broken=provider.inventory(cached, inspectDamage = true)
        assertTrue(broken.incomplete)
        assertFalse(broken.recoverable.getValue(h).proved)
        assertEquals(2L,provider.cleanRevision())
        assertArrayEquals(testBytes,disk.get("$dir/content").use { it.readBytes() })
        assertTrue(h !in provider.inventory().retired)
    }

    private inner class Fixture : Host {
        private val root = temp.newFolder()
        private val permissions = mutableMapOf<String, Int>()
        private fun file(path: String) = root.resolve(path.drop(1))
        override val home get() = "/home/reader"
        var blocked = false
        val commands = mutableListOf<String>()
        init {
            file(home).mkdirs()
            file("/books").mkdir()
            OwnerLibrary.connect(this, binding, true, null, newProfile = identity.profileId)
        }
        override fun stat(path: String) = file(path).takeIf { it.exists() }?.let {
            Entry(1, permissions[path] ?: 448, it.length(), it.isDirectory, it.isFile)
        }
        override fun get(path: String) = file(path).inputStream()
        override fun list(path: String) = file(path).list()!!.toList()
        override fun chmod(path: String, mode: Int) { permissions[path] = mode }
        override fun mkdir(path: String) { check(file(path).mkdir()) }
        override fun rename(from: String, to: String) { check(file(from).renameTo(file(to))) }
        override fun put(path: String, body: InputStream, append: Boolean) {
            FileOutputStream(file(path), append).use { body.copyTo(it) }
        }
        override fun remove(path: String, directory: Boolean) { check(file(path).delete()) }
        override fun close() {}
        override fun <T> execute(command: String, request: InputStream, consume: (InputStream) -> T): T {
            commands.add(command)
            if (blocked) throw IOException()
            if (command == "uname -m") return consume("x86_64\n".byteInputStream())
            error("Unexpected helper command")
        }
    }

    @Test fun interruptedV3UploadRestoresExactReceiptKey() {
        // Frozen JSON from the v3 field contract, independent of the current writer.
        val fixture = """{"libraryId":"00000000-0000-4000-8000-000000000001","bookHash":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","generationId":"018c0000-0000-7000-8000-000000000002","localId":"book","work":"UPLOAD","operationId":"00000000-0000-4000-8000-000000000003","uncertain":true}"""
        val row = Json.decodeFromString<Pending>(fixture)
        assertEquals("00000000-0000-4000-8000-000000000003", row.operationId)
        assertEquals(Json.parseToJsonElement(fixture), Json.parseToJsonElement(Json.encodeToString(row)))
        val missing = JsonObject(Json.parseToJsonElement(fixture).jsonObject - "operationId")
        assertThrows(kotlinx.serialization.SerializationException::class.java) {
            Json.decodeFromString<Pending>(missing.toString())
        }
    }

    @Test fun ownerPlanPreservesIdentityAndFencesStaleSftpAfterInstallation() {
        val host = Fixture()
        host.mkdir("/new")
        val target = binding.copy(root = "/new", fingerprint = "SHA256:" + "A".repeat(43))
        fun session() = RemoteSetup(host, bundle(), target, TransferQueue())
        host.blocked = true
        val first = session()
        val limited = first.planOwner(true)
        assertEquals(Approval.SFTP_ONLY, limited.action)
        assertNotNull(limited.fallbackReason)
        host.blocked = false
        assertTrue(first.planOwner(true).mayDeclineInstall)
        val stale = first.openPersonal(first.planOwner(false), true)
        val pending = session()
        val resume = pending.planOwner(false, stale.state)
        assertFalse(resume.warning)
        val admin = session()
        val plan = admin.planOwner(true, stale.state)
        assertEquals(Approval.INSTALL, plan.action)
        assertEquals(stale.state.binding, plan.binding)
        assertEquals(stale.state.profileId, plan.profileId)
        admin.administer(plan, true).close()
        assertEquals(Approval.EXECUTE, session().planOwner(true).action)
        assertThrows(SetupFailure::class.java) { pending.openPersonal(resume, true) }
        assertThrows(SetupFailure::class.java) { session().planOwner(false) }
        assertThrows(SetupFailure::class.java) {
            stale.request(Command.STAGE, buildJsonObject {
                put("kind", "content"); put("sha256", "".toByteArray().sha()); put("length", 0)
            }, id(), byteArrayOf().inputStream())
        }
        stale.close()
        assertTrue(host.list("/new/staging").isEmpty())
        host.blocked = true
        assertThrows(SetupFailure::class.java) { session().planOwner(true) }
    }

    @Test fun uncertainWritesSurviveRestartAndBlockSwitch() {
        var disk = ""
        val queue = TransferQueue { disk = Json.encodeToString(it) }
        val item = Pending(binding.libraryId, "a".repeat(64), kotlin.uuid.Uuid.generateV7().toString(), "local", Work.DOWNLOAD)
        queue.enqueue(item)
        assertEquals(item, queue.enqueue(item.copy(operationId = id())))
        assertEquals(item, queue.start(binding.libraryId))
        assertNull(queue.start(binding.libraryId))
        assertThrows(SetupFailure::class.java) { queue.handoff {} }
        queue.finish(item.operationId, true)
        queue.enqueue(item.copy(work = Work.POSITION))
        queue.start(binding.libraryId)
        val restart = TransferQueue(Json.decodeFromString<List<Pending>>(disk))
        assertThrows(SetupFailure::class.java) { restart.handoff {} }
        restart.reconcile(item.operationId, true)
        restart.handoff { assertTrue(restart.snapshot().isEmpty()) }
    }
}
