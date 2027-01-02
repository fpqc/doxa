package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.*
import org.bouncycastle.asn1.sec.SECNamedCurves
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.*
import java.util.Base64
import java.util.UUID
import kotlin.uuid.Uuid

class GateTest {
    @get:Rule val temp = TemporaryFolder()
    private fun id() = UUID.randomUUID().toString()
    private val binding = Binding("test", 22, "reader", "SHA256:pin", "/books", id())
    private val owner = OwnerIdentity(binding, id())
    private val blob = ByteArrayOutputStream().also { out ->
        DataOutputStream(out).use { stream ->
            val point = SECNamedCurves.getByName("secp256r1").g.getEncoded(false)
            for (field in listOf("ecdsa-sha2-nistp256".toByteArray(), "nistp256".toByteArray(), point)) {
                stream.writeInt(field.size)
                stream.write(field)
            }
        }
    }.toByteArray()
    private val data = Base64.getEncoder().encodeToString(blob)
    private val grant = GateGrant(owner, "1-2", data)

    @Test fun renderOnlyValidatedForcedLines() {
        for (role in listOf("guest", "friend", "manager")) {
            val reader = GateGrant(owner, "1-2", data, role = role)
            assertFalse(" --role " in reader.line("/home/reader"))
            if (role == "guest") assertThrows(IllegalArgumentException::class.java) {
                OwnerLinks(reader.access) { _, _ -> error("Unexpected network call") }
            }
        }
        assertThrows(IllegalArgumentException::class.java) { GateGrant(owner, "1-2", data, role = "unknown") }
        val line = grant.line("/home/reader")
        assertEquals("restrict,command=\"/home/reader/.local/lib/doxa-remote/gate --root /books " +
            "--profile ${owner.profileId} --grant ${grant.grantId} --fingerprint ${grant.fingerprint}\" " +
            "ecdsa-sha2-nistp256 $data doxa-device-${grant.grantId}", line)
        assertTrue(grant.fingerprint.matches(Regex("SHA256:[a-zA-Z0-9+/]{43}")))
        for (bad in listOf("/home/here --role guest", "/tmp/../home", "/x`id`", "/home/\nroot", "/x\"")) {
            assertThrows(IllegalArgumentException::class.java) { grant.line(bad) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            GateGrant(owner.copy(binding = binding.copy(root = "/books;true")), "1-2", data)
        }
        for (bad in listOf(blob + 0.toByte(), blob.copyOf().also { it.fill(0, 40) },
            blob.copyOf().also { it[0] = 1 }, blob.copyOf().also { it[27] = 65 })) {
            assertThrows(IllegalArgumentException::class.java) {
                GateGrant(owner, "1-2", Base64.getEncoder().encodeToString(bad))
            }
        }
    }

    @Test fun grantIdentityAndRoleAreCheckedBeforeUse() {
        var mismatch = ""
        var calls = 0
        val host = object : ExecOnly() {
            override fun <T> execute(command: String, request: InputStream, consume: (InputStream) -> T): T {
                assertEquals("false", command)
                val query = request.frame()
                assertEquals("capabilities", query.text("command"))
                assertEquals(binding.libraryId, query.text("libraryId"))
                assertFalse("root" in query)
                calls++
                val bytes = buildJsonObject {
                    put("protocol", "1.0")
                    put("requestId", query.getValue("requestId"))
                    put("ok", true)
                    putJsonObject("result") {
                        put("protocol", "1.0")
                        put("schema", 4)
                        put("libraryId", binding.libraryId)
                        put("profileId", owner.profileId)
                        put("rootId", grant.rootId)
                        put("grantId", grant.grantId)
                        put("role", "manager")
                        put("isOwner", true)
                        put("accessRevision", 1)
                        put("accessModel", "users-v1")
                        put("access", "gated")
                        put("fingerprint", grant.fingerprint)
                        put("active", true)
                        put("revision", 0)
                        if (mismatch.isNotEmpty()) put(mismatch, "unexpected")
                    }
                }.canonical()
                val out = ByteArrayOutputStream()
                DataOutputStream(out).use { it.writeInt(bytes.size); it.write(bytes) }
                return consume(out.toByteArray().inputStream())
            }
        }
        for (key in listOf("libraryId", "profileId", "rootId", "grantId", "role", "access", "fingerprint", "active", "isOwner", "accessRevision")) {
            mismatch = key
            assertThrows(IllegalArgumentException::class.java) { GateProvider.open(host, grant) }
        }
        mismatch = "accessModel"
        assertThrows(SetupFailure::class.java) { GateProvider.open(host, grant) }
        mismatch = ""
        GateProvider.open(host, grant).use { client ->
            val connected = calls
            assertEquals(setOf("stat", "list", "scan", "hash", "read", "status", "stage", "commit", "delete"),
                Command.entries.map { it.wire }.toSet())
            assertThrows(SetupFailure::class.java) {
                client.request(Command.READ, buildJsonObject {
                    put("kind", "segment"); put("sha256", "a".repeat(64)); put("generationId", Uuid.generateV7().toString())
                }, output = ByteArrayOutputStream())
            }
            assertThrows(SetupFailure::class.java) {
                client.request(Command.STAGE, buildJsonObject { put("kind", "catalog") }, id(), byteArrayOf().inputStream())
            }
            assertThrows(SetupFailure::class.java) { client.request(Command.DELETE, operation = id()) }
            assertEquals(connected, calls)
        }
    }

    /** More than the 128-entry frame limit, with a single command for the whole inventory. */
    @Test fun gatedInventoryStreamsAndFencesEveryFrame() = with(GateFixture(temp, binding)) {
        install()
        val admin = GateAdmin(hostFor(null), endpoint)
        val identity = OwnerIdentity(endpoint, id())
        val status = admin.initialize(identity)
        val device = GateGrant(identity, status.rootId, data)
        admin.grant(device)
        admin.activate(status, device, exclusive = true)
        val expected = (1..160).associate { i ->
            val body = "Book $i".encodeToByteArray()
            val key = BookGeneration(endpoint.libraryId, body.sha(), Uuid.generateV7().toString())
            val record = EntryRecord.create(key, body.size.toLong(), "$i.epub", "EPUB", buildJsonObject {}, 1)
            val dir = folder.resolve("objects/${key.bookHash}.${key.generationId}")
            check(dir.mkdir())
            dir.resolve("content").writeBytes(body)
            dir.resolve("record.json").writeBytes(record.encoded())
            key.bookHash to record
        }
        val real = hostFor(device)
        var commands = 0
        var truncate = false
        val host = object : Host by real {
            override fun <T> execute(command: String, request: InputStream, consume: (InputStream) -> T): T {
                commands++
                return real.execute(command, request) { input ->
                    if (!truncate) consume(input) else consume(input.readBytes().let { it.inputStream(0, it.size - 1) })
                }
            }
        }
        GateProvider.open(host, device).use { client ->
            commands = 0
            assertEquals(expected, client.scanShared().books)
            assertEquals(3, commands) // stat, stream, stat
            var rows = 0
            assertThrows(IllegalArgumentException::class.java) { client.streamScan(2) { rows++ } }
            truncate = true
            assertThrows(IOException::class.java) { client.streamScan(0) { rows++ } }
            assertEquals(0, rows)
        }
    }

    /** Count real gate request bodies and check the retained head and chunks after each commit. */
    @Test fun countNotesBodiesPerSync() = with(GateFixture(temp, binding)) {
        install()
        val admin = GateAdmin(hostFor(null), endpoint)
        val person = OwnerIdentity(endpoint, id())
        val status = admin.initialize(person)
        val device = GateGrant(person, status.rootId, data)
        admin.grant(device)
        admin.activate(status, device, exclusive = true)
        val real = hostFor(device)
        val transfers = mutableListOf<Pair<JsonObject, ByteArray>>()
        val host = object : Host by real {
            override fun <T> execute(command: String, request: InputStream, consume: (InputStream) -> T): T {
                val bytes = request.readBytes()
                val input = bytes.inputStream()
                val header = input.frame()
                if (header.text("command") == "replace") {
                    val args = header.getValue("args").jsonObject
                    assertEquals("notes", args.text("kind"))
                    assertEquals(args.long("length"), input.available().toLong())
                    transfers.add(args to input.readBytes())
                }
                return real.execute(command, bytes.inputStream(), consume)
            }
        }
        GateProvider.open(host, device).use { client ->
            val edits = if (System.getenv("DOXA_K5_37") == "1") 64 else 5
            for (batch in listOf(1, edits)) {
                val body = "book-$batch".encodeToByteArray()
                val book = BookGeneration(endpoint.libraryId, body.sha(), Uuid.generateV7().toString())
                val record = EntryRecord.create(book, body.size.toLong(), "a.epub", "EPUB", buildJsonObject {}, 1)
                client.publish(record, id(), null, { body.inputStream() }) {}
                val sync = ProfileSync(client.access) {}
                val writer = EventWriter(book, id(), true)
                val file = ProfileFile(ProfileKind.NOTES, book)
                val expected = mutableListOf<JsonElement>()
                val head = File(person.directory, file.relativePath())
                val chunks = linkedMapOf<String, ByteArray>()
                var layout = NotesLayout()
                var wholeUpload = 0L
                var headUpload = 0L
                transfers.clear()
                repeat(edits) { i ->
                    val event = requireNotNull(writer.draft(EventClock(1800000000000L + i, 0), i + 1L,
                        "highlight", Uuid.generateV7().toString(), null, buildJsonObject {
                            put("action", "create")
                            putJsonObject("fields") {
                                putJsonObject("locator") { put("offset", i) }
                                put("color", i % 5)
                            }
                        }))
                    val row = decode(event.row()).getValue("event").jsonObject
                    sync.enqueue(file, row)
                    expected.add(row)
                    if ((i + 1) % batch == 0) {
                        assertNull(sync.sync(client).single().warning)
                        val (args, bytes) = transfers.last()
                        val rev = transfers.size.toLong()
                        val delta = JsonArray(expected.takeLast(batch).sortedBy { it.jsonObject.text("eventId") })
                        val all = JsonArray(expected.sortedBy { it.jsonObject.text("eventId") })
                        val full = file.encode(endpoint.libraryId, person.profileId, rev, all)
                        wholeUpload += full.size
                        assertArrayEquals(file.encode(endpoint.libraryId, person.profileId, rev, delta), bytes)
                        assertEquals(bytes.sha(), args.text("sha256"))
                        assertEquals(rev - 1, args.long("expectedRevision"))
                        assertEquals(rev > 1, "delta" in args)
                        if (rev > 1) {
                            assertEquals(JsonPrimitive(true), args["delta"])
                            assertEquals(full.size.toLong(), args.long("resultLength"))
                            assertEquals(full.sha(), args.text("resultSha256"))
                        }

                        // The gate and SFTP writers must seal exactly the same canonical bytes.
                        layout = layout.append(delta) { hash, modeled ->
                            val actual = File(head.parentFile, "notes-$hash.json").readBytes()
                            assertArrayEquals(modeled, actual)
                            assertNull(chunks.put(hash, actual))
                        }
                        val actual = head.readBytes()
                        headUpload += actual.size
                        assertArrayEquals(layout.head(file, person.profileId, rev, all.canonical().sha()), actual)
                    }
                }
                assertEquals(edits / batch, transfers.size)
                val saved = requireNotNull(client.read(file))
                assertEquals(edits, saved.payload.jsonArray.size)
                val retained = NotesLayout.read(file, person.profileId, head.readBytes()) { chunks.getValue(it) }
                assertEquals(saved, retained.value)
                assertTrue(sync.sync(client).isEmpty())
                val upload = transfers.sumOf { it.second.size.toLong() }
                val chunkBytes = chunks.values.sumOf { it.size.toLong() }
                if (batch == 1) assertTrue(upload < wholeUpload) else assertEquals(wholeUpload, upload)
                println("K5 replace edits=$edits batch=$batch writes=${transfers.size} " +
                    "wholeUpload=$wholeUpload gateUpload=$upload headUpload=$headUpload " +
                    "chunks=${chunks.size} chunkBytes=$chunkBytes retained=${head.length() + chunkBytes}")
            }
        }
    }

    /** Process fixture uses the same local directory for SFTP bootstrap and helper commands. */
    @Test fun activatePersonalFixtureThenPublishAndRevoke() = with(GateFixture(temp, binding)) {
        val book = "Original bytes".toByteArray()
        val key = BookGeneration(endpoint.libraryId, book.sha(), Uuid.generateV7().toString())
        val record = EntryRecord.create(key, book.size.toLong(), "test.epub", "EPUB", buildJsonObject {}, 1)
        val meta = ProfileFile(ProfileKind.METADATA, key)
        val visibility = ProfileFile(ProfileKind.VISIBILITY, key)
        val shelf = ProfileFile(ProfileKind.BOOKSHELVES)
        val progress = ProfileFile(ProfileKind.PROGRESS, key)
        val saved = mutableMapOf<ProfileFile, ProfileCheckpoint>()
        val person = OwnerLibrary.connect(disk, endpoint, true, null).use { local ->
            local.publish(record, id(), null, { book.inputStream() }) {}
            val q = ProfileSync(local.access) { saved[it.file] = it }
            q.enqueue(meta, titleRow(key, "On both transports"))
            q.enqueue(visibility, fact(key, "visibility", buildJsonObject { put("hidden", true) }))
            q.enqueue(shelf, shelfRow(endpoint.libraryId, "My shelf"))
            val results = q.sync(local)
            assertTrue(results.toString(), results.all { it.warning == null })
            assertEquals("On both transports", q.catalog(local).views.getValue(key.bookHash).metadata.text("title"))
            assertTrue(q.reading(key).hidden == true)
            local.identity
        }
        install()
        val admin = GateAdmin(hostFor(null), endpoint)
        val status = admin.inspect()
        assertEquals(person, status.owner)
        val device = GateGrant(person, status.rootId, data)
        admin.grant(device)
        assertThrows(SetupFailure::class.java) { GateProvider.open(hostFor(device), device) }
        assertThrows(IllegalArgumentException::class.java) { admin.activate(status, device, exclusive = false) }
        admin.activate(status, device, exclusive = true)
        GateProvider.open(hostFor(device), device).use { client ->
            assertEquals(record, client.inventory().books[key.bookHash])
            assertThrows(IllegalArgumentException::class.java) {
                ProfileSync(client.access, saved.values.toList()) {}
            }
            val q = ProfileSync(client.access) {}
            val view = q.catalog(client).views.getValue(key.bookHash)
            assertEquals("On both transports", view.metadata.text("title"))
            assertFalse(view.hidden)
            assertNull(q.reading(key).hidden)
            assertTrue(q.sync(client, listOf(shelf, visibility)).all { it.warning == null })
            assertTrue(q.reading(key).hidden == true)
            assertEquals("My shelf", q.shelves(setOf(key)).single().name)
            val first = requireNotNull(client.read(shelf))
            q.enqueue(shelf, shelfRow(endpoint.libraryId, "Another shelf"))
            q.enqueue(progress, progressRow(key))
            val result = q.sync(client)
            assertTrue(result.toString(), result.all { it.warning == null })
            assertEquals(q.local(progress), client.read(progress)!!.payload)
            assertEquals(2, client.read(shelf)!!.payload.jsonArray.size)
            assertEquals("STALE", assertThrows(SetupFailure::class.java) {
                client.replace(shelf, first, q.local(shelf))
            }.reason)
            val notes = ProfileFile(ProfileKind.NOTES, key)
            val ink = ProfileFile(ProfileKind.INK, key)
            q.enqueue(notes, fact(key, "bookmark", buildJsonObject {
                put("action", "create")
                putJsonObject("fields") { putJsonObject("locator") { put("page", 3) } }
            }))
            assertNull(q.sync(client).single().warning)
            assertEquals(1, client.read(notes)!!.payload.jsonArray.size)
            assertNull(client.read(ink))
            assertEquals(2L, client.sharedRevision())
            val destination = ByteArrayOutputStream()
            client.verify(record, destination)
            assertArrayEquals(book, destination.toByteArray())
            val next = "Another original".toByteArray()
            val newer = BookGeneration(endpoint.libraryId, next.sha(), Uuid.generateV7().toString())
            val entry = EntryRecord.create(newer, next.size.toLong(), "next.epub", "EPUB", buildJsonObject {}, 1)
            client.publish(entry, id(), null, { next.inputStream() }) {}
            assertEquals(2, client.inventory().books.size)
            val enrolled = admin.roster().single()
            assertEquals(device.grantId, enrolled.grantId)
            assertEquals(device.fingerprint, enrolled.fingerprint)
            assertFalse(enrolled.revoked)
            val active = admin.inspect()
            assertThrows(IllegalArgumentException::class.java) { admin.enableLinks(active, exclusive = false) }
            admin.enableLinks(active, exclusive = true)
            val invitationId = id()
            val sent = client.links.invite(invitationId, approved = true)
            assertEquals(LinkState.ISSUED, client.links.status(invitationId).state)
            lateinit var frame: ByteArray
            sent.render { frame = it.copyOf() }
            val scanned = OwnerTicket.scan(frame)
            assertEquals(sent.link, scanned.link)
            val tablet = GateGrant(person, status.rootId, newDevicePublicKey())
            val pending = scanned.use {
                claimDevice(hostFor(null, invitationId), it.link, tablet, "Tablet")
            }
            val candidate = client.links.status(invitationId)
            assertEquals(pending.receipt, candidate)
            assertThrows(SetupFailure::class.java) { GateProvider.open(hostFor(tablet), tablet) }
            assertThrows(IllegalArgumentException::class.java) {
                client.links.confirm(candidate, device.fingerprint, confirmed = true)
            }
            assertEquals(LinkState.CONFIRMED, client.links.confirm(candidate, tablet.fingerprint, true).state)
            assertTrue(managed.readLines().map { it.substringBefore(" Doxa: ") }.contains(tablet.line(account.path)))
            GateProvider.open(hostFor(tablet), tablet).use { linked ->
                assertEquals(client.read(progress), linked.read(progress))
                assertEquals(client.read(shelf), linked.read(shelf))
                assertEquals(client.read(notes), linked.read(notes))
            }
            val cancelled = client.links.invite(id(), true)
            cancelled.use { assertEquals(LinkState.CANCELLED, client.links.cancel(it.link.invitationId).state) }
            admin.revoke(admin.roster().single { it.grantId == tablet.grantId })
            admin.revoke(enrolled)
            assertTrue(admin.roster().all { it.revoked })
            assertThrows(SetupFailure::class.java) { client.inventory() }
            assertThrows(SetupFailure::class.java) { client.read(progress) }
            q.enqueue(shelf, shelfRow(endpoint.libraryId, "Offline"))
            assertNotNull(q.sync(client).single().warning)
            assertEquals(listOf(shelf), q.pending())
            assertThrows(SetupFailure::class.java) { GateProvider.open(hostFor(device), device) }

            // Simulate total loss, retaining only administrative access and the on-server library.
            val replacement = GateGrant(person, status.rootId, newDevicePublicKey())
            assertThrows(IllegalArgumentException::class.java) { admin.recover(replacement, "Phone", false) }
            assertEquals(active, admin.recover(replacement, "Phone", true))
            assertTrue(managed.readLines().map { it.substringBefore(" Doxa: ") }.contains(replacement.line(account.path)))
            GateProvider.open(hostFor(replacement), replacement).use { recovered ->
                assertEquals(person, recovered.access.owner)
                assertEquals(q.local(progress), recovered.read(progress)!!.payload)
                assertEquals(2, recovered.read(shelf)!!.payload.jsonArray.size)
                assertEquals(2, recovered.inventory().books.size)
                exerciseRoles(admin, recovered, record, book, managed, account) { hostFor(it) }
            }
        }
        admin.close()
    }

    /** Keep the populated owner fixture, including private data, throughout the role checks. */
    private fun exerciseRoles(
        admin: GateAdmin, owner: GateProvider, record: EntryRecord, book: ByteArray,
        managed: File, account: File, connect: (GateGrant) -> Host
    ) {
        val status = admin.inspect()
        val key = record.scope
        val shelves = ProfileFile(ProfileKind.BOOKSHELVES)
        val metadata = ProfileFile(ProfileKind.METADATA, key)
        fun assign(role: String, existing: OwnerIdentity? = null): GateGrant {
            val profile = existing ?: OwnerIdentity(status.owner.binding, id())
            val grant = GateGrant(profile, status.rootId, newDevicePublicKey(), role = role)
            assertThrows(IllegalArgumentException::class.java) { admin.grant(grant) }
            assertThrows(IllegalArgumentException::class.java) { admin.assign(grant, role, true, false) }
            assertThrows(IllegalArgumentException::class.java) { admin.assign(grant, role, false, true) }
            if (existing == null) admin.assign(grant, role, createProfile = true, confirmed = true)
            else admin.recover(grant, role, confirmed = true)
            assertTrue(grant.line(account.path) in managed.readLines().map { it.substringBefore(" Doxa: ") })
            val row = admin.roster().single { it.grantId == grant.grantId }
            assertEquals(role, row.role)
            assertEquals(profile, row.owner)
            return grant
        }
        fun open(grant: GateGrant) = GateProvider.open(connect(grant), grant)
        fun browse(reader: GateProvider) {
            assertTrue(reader.readOnly)
            val catalog = ProfileSync(reader.access) {}.catalog(reader)
            val previous = catalog.copy(views = mapOf(key.bookHash to CatalogView(record.metadata, hidden = true)))
            assertTrue(reader.inventory(previous).views.isEmpty())
            assertEquals("On both transports", catalog.views.getValue(key.bookHash).metadata.text("title"))
            assertFalse(catalog.views.getValue(key.bookHash).hidden)
            val destination = ByteArrayOutputStream()
            reader.verify(record, destination)
            assertArrayEquals(book, destination.toByteArray())
            assertThrows(SetupFailure::class.java) { reader.replace(metadata, null, emptyPayload) }
            assertThrows(SetupFailure::class.java) { reader.request(Command.STATUS, record.publication(0), id()) }
            assertThrows(IllegalStateException::class.java) { reader.prepareRemoval(record, id(), null, 1L) }
            if (reader.access.role == "guest") assertThrows(IllegalArgumentException::class.java) { reader.links }
            else assertEquals(reader.access.grantId, reader.links.devices().single().grantId)
        }
        val guests = List(2) { assign("guest") }
        for (grant in guests) open(grant).use { guest ->
            browse(guest)
            assertThrows(SetupFailure::class.java) { guest.read(shelves) }
            val q = ProfileSync(guest.access) {}
            q.enqueue(shelves, shelfRow(key.libraryId, "Device only"))
            assertTrue(q.pending().isEmpty())
            assertTrue(q.sync(guest, listOf(shelves)).isEmpty())
        }
        val friend = assign("friend")
        open(friend).use { reader ->
            browse(reader)
            assertNull(reader.read(shelves))
            val q = ProfileSync(reader.access) {}
            q.enqueue(shelves, shelfRow(key.libraryId, "Friend's shelf"))
            assertNull(q.sync(reader).single().warning)
            val tablet = assign("friend", friend.owner)
            open(tablet).use { linked ->
                assertEquals(q.local(shelves), linked.read(shelves)!!.payload)
                assertNotEquals(owner.read(shelves), linked.read(shelves))
            }
            val entry = admin.roster().single { it.grantId == friend.grantId }
            admin.revoke(entry)
            admin.revoke(entry)
            assertThrows(SetupFailure::class.java) { reader.read(shelves) }
        }

        open(assign("manager")).use { manager ->
            assertFalse(manager.readOnly)
            assertEquals(manager.access.grantId, manager.links.devices().single().grantId)
            assertNull(manager.read(shelves))
            val q = ProfileSync(manager.access) {}
            q.enqueue(shelves, shelfRow(key.libraryId, "Manager's shelf"))
            val bytes = "Manager's original".encodeToByteArray()
            val newer = BookGeneration(key.libraryId, bytes.sha(), Uuid.generateV7().toString())
            val added = EntryRecord.create(newer, bytes.size.toLong(), "added.epub", "EPUB", buildJsonObject {}, 1)
            manager.publish(added, id(), null, { bytes.inputStream() }) {}
            manager.verify(added)
            q.enqueue(ProfileFile(ProfileKind.METADATA, newer), titleRow(newer, "Public"))
            assertTrue(q.sync(manager).all { it.warning == null })
            assertEquals(q.local(shelves), manager.read(shelves)!!.payload)
            val ownerCatalog = ProfileSync(owner.access) {}.catalog(owner)
            assertEquals("Public", ownerCatalog.views.getValue(newer.bookHash).metadata.text("title"))
            for (entry in ownerCatalog.books.values) {
                val plan = manager.prepareRemoval(entry, id(), null, System.currentTimeMillis())
                val files = plan.scope.getValue("files").jsonObject.keys
                assertTrue(files.all { it in setOf("objects/content", "objects/record.json", "sidecars/metadata.json") })
                if (entry == record || entry == added) assertTrue("sidecars/metadata.json" in files)
                assertThrows(IllegalArgumentException::class.java) { manager.removeConfirmed(plan, "wrong") }
                assertEquals("complete", manager.removeConfirmed(plan, plan.digest))
                val receipt = manager.request(Command.STATUS, buildJsonObject { put("scope", plan.scope) }, plan.op)
                assertEquals("tombstoned", receipt.text("state"))
            }
            assertTrue(manager.inventory().books.isEmpty())
            assertTrue(owner.inventory().books.isEmpty())
            assertEquals(2, owner.read(shelves)!!.payload.jsonArray.size)
            open(guests.first()).use { assertTrue(it.inventory().books.isEmpty()) }
            assertTrue(admin.inspect().gated)
        }
    }
}
