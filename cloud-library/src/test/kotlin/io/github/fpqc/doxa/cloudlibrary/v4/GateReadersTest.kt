package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.uuid.Uuid

/** Run the roadmap's Alex/Sam example against a real gate and four independent clients. */
class GateReadersTest {
    @get:Rule val temp = TemporaryFolder()
    private fun id() = UUID.randomUUID().toString()
    private fun eventId() = Uuid.generateV7().toString()
    private val clock = EventClock(1_700_000_000_000L, 0)

    @Test fun isolatedReadingAndOfflineRevocation() {
        val server = GateFixture(temp, Binding("test", 22, "reader", "SHA256:pin", "/books", id()))
        server.install()
        GateAdmin(server.hostFor(null), server.endpoint).use { admin ->
            val alex = OwnerIdentity(server.endpoint, id())
            val sam = OwnerIdentity(server.endpoint, id())
            val status = admin.initialize(alex)
            fun device(person: OwnerIdentity) = GateGrant(person, status.rootId, newDevicePublicKey(),
                role = if (person == alex) "owner" else "friend")
            val phone = device(alex)
            val tablet = device(alex)
            val other = device(sam)
            val lost = device(sam)
            admin.grant(phone)
            val active = admin.activate(status, phone, exclusive = true)
            admin.enableLinks(active, exclusive = true)
            admin.recover(tablet, "Alex tablet", confirmed = true)
            admin.assign(other, "Sam phone", createProfile = true, confirmed = true)
            admin.assign(lost, "Sam tablet", createProfile = false, confirmed = true)
            fun open(device: GateGrant) = GateProvider.open(server.hostFor(device), device)
            open(phone).use { a ->
                open(tablet).use { b ->
                    open(other).use { c ->
                        open(lost).use { d -> exercise(admin, a, b, c, d) }
                    }
                }
            }
            assertEquals("DENIED", assertThrows(SetupFailure::class.java) { open(lost) }.reason)
        }
    }

    private fun exercise(
        admin: GateAdmin, phone: GateProvider, tablet: GateProvider, sam: GateProvider, lost: GateProvider
    ) {
        val source = sixChapters()
        val book = BookGeneration(phone.state.binding.libraryId, source.sha(), eventId())
        val record = EntryRecord.create(book, source.size.toLong(), "shared.epub", "EPUB", buildJsonObject {}, 1)
        phone.publish(record, id(), null, { source.inputStream() }) {}
        val revision = phone.sharedRevision()
        fun download(client: GateProvider): ByteArray {
            val local = temp.newFile()
            local.outputStream().use { client.verify(client.inventory().books.getValue(book.bookHash), it) }
            ZipFile(local).use { epub ->
                assertNotNull(epub.getEntry("ch2.xhtml"))
                assertNotNull(epub.getEntry("ch6.xhtml"))
            }
            return local.readBytes().also { assertArrayEquals(source, it) }
        }
        download(tablet)
        download(sam)
        val retained = download(lost)
        val progress = ProfileFile(ProfileKind.PROGRESS, book)
        val visibility = ProfileFile(ProfileKind.VISIBILITY, book)
        val notes = ProfileFile(ProfileKind.NOTES, book)
        val shelves = ProfileFile(ProfileKind.BOOKSHELVES)
        val personal = listOf(progress, visibility, notes, shelves)
        val alexPhone = ProfileSync(phone.access) {}
        val alexTablet = ProfileSync(tablet.access) {}
        val samPhone = ProfileSync(sam.access) {}
        val samTablet = ProfileSync(lost.access) {}
        fun ProfileSync.refresh(store: ProfileStore) {
            val results = sync(store, personal)
            assertEquals(personal, results.map { it.file })
            assertTrue(results.toString(), results.all { it.warning == null })
            assertTrue(pending().isEmpty())
        }
        fun position(device: String, chapter: Int, sequence: Long = 1) = buildJsonObject {
            progressRow(book, device, sequence).forEach { (k, v) -> put(k, v) }
            putJsonObject("locator") { put("href", "ch$chapter.xhtml") }
        }
        fun ProfileSync.chapter() = ReadingData.current(book, local(progress))
            ?.getValue("locator")?.jsonObject?.text("href")

        val alexId = id()
        val samId = id()
        alexPhone.enqueue(progress, position(alexId, 6))
        alexPhone.refresh(phone)
        samPhone.enqueue(progress, position(samId, 2))
        samPhone.refresh(sam)
        alexTablet.refresh(tablet)
        samTablet.refresh(lost)
        assertEquals("ch6.xhtml", alexTablet.chapter())
        assertEquals("ch2.xhtml", samTablet.chapter())

        val item = eventId()
        val version = eventId()
        val note = requireNotNull(EventWriter(book, alexId, true).draft(clock, 2, "note", item, null,
            buildJsonObject {
                put("versionId", version)
                put("text", "Alex's private note")
                putJsonArray("supersedes") {}
            }, version))
        alexPhone.enqueue(notes, note.body())
        val research = eventId()
        fun fileUnder(sequence: Long, change: Shelves.Change) {
            alexPhone.enqueue(shelves, requireNotNull(Shelves.draft(book.libraryId, alexId,
                sequence, clock, research, change, setOf(book))))
        }
        fileUnder(3, Shelves.Create("Research", 1))
        fileUnder(4, Shelves.Add(book))
        alexPhone.refresh(phone)
        alexTablet.refresh(tablet)
        assertEquals("Alex's private note", alexTablet.reading(book).notes.getValue(item).combined())
        assertEquals(Shelves.Shelf(research, "Research", 1, setOf(book)),
            alexTablet.shelves(setOf(book)).single())
        samPhone.enqueue(visibility, fact(book, "visibility", buildJsonObject { put("hidden", true) }))
        samPhone.refresh(sam)
        samTablet.refresh(lost)
        for (reader in listOf(samPhone, samTablet)) {
            assertTrue(reader.reading(book).notes.isEmpty())
            assertTrue(reader.shelves(setOf(book)).isEmpty())
            assertEquals(true, reader.reading(book).hidden)
            assertEquals("ch2.xhtml", reader.chapter())
        }
        alexPhone.refresh(phone)
        assertNull(alexPhone.reading(book).hidden)
        assertFalse(alexPhone.catalog(phone).views.getValue(book.bookHash).hidden)
        download(phone)

        conflictingNotes(book, notes, phone, tablet, alexPhone, alexTablet, item, alexId)
        samTablet.enqueue(progress, position(id(), 5, 2))
        samTablet.enqueue(shelves, shelfRow(book.libraryId, "Offline edit"))
        val saved = personal.map { Json.decodeFromString<ProfileCheckpoint>(samTablet.export(it).decodeToString()) }
        val before = personal.associateWith { sam.read(it) }
        admin.revoke(admin.roster().single { it.grantId == lost.access.grantId })
        val retry = ProfileSync(lost.access, saved) {}
        val failed = retry.sync(lost)
        assertEquals(setOf(progress, shelves), failed.map { it.file }.toSet())
        assertTrue(failed.toString(), failed.all { it.warning?.contains("Access denied") == true })
        assertEquals(setOf(progress, shelves), retry.pending().toSet())
        assertThrows(IllegalArgumentException::class.java) { retry.sync(sam) }
        assertThrows(IllegalArgumentException::class.java) { ProfileSync(sam.access, saved) {} }
        assertEquals(before, personal.associateWith { sam.read(it) })
        assertArrayEquals(source, retained)
        samPhone.enqueue(progress, position(samId, 3, 2))
        samPhone.refresh(sam)
        assertEquals("ch3.xhtml", samPhone.chapter())
        assertEquals(samPhone.local(progress), sam.read(progress)!!.payload)
        assertEquals("ch6.xhtml", alexPhone.chapter())
        assertEquals(revision, phone.sharedRevision())
    }

    private fun LibraryEvent.body() = decode(row()).getValue("event").jsonObject

    private fun conflictingNotes(
        book: BookGeneration, notes: ProfileFile, phone: GateProvider, tablet: GateProvider,
        left: ProfileSync, right: ProfileSync, item: String, alexId: String
    ) {
        val heads = left.reading(book).notes.getValue(item)
        val phoneWriter = EventWriter(book, alexId, true)
        val tabletWriter = EventWriter(book, id(), true)
        left.enqueue(notes, requireNotNull(phoneWriter.resolve(clock, 5, heads, "Phone")).body())
        right.enqueue(notes, requireNotNull(tabletWriter.resolve(clock, 1, heads, "Tablet")).body())

        // Interleave two real read/replace operations deterministically. The first phone
        // write has a stale revision and must reread before publishing the union.
        var attempts = 0
        val interleaved = object : ProfileStore by phone {
            override fun replace(file: ProfileFile, expected: ProfileValue?, payload: JsonElement): ProfileValue {
                if (++attempts == 1) assertNull(right.sync(tablet).single().warning)
                return phone.replace(file, expected, payload)
            }
        }
        assertNull(left.sync(interleaved).single().warning)
        assertEquals(2, attempts)
        assertNull(right.sync(tablet, listOf(notes)).single().warning)
        assertEquals(left.local(notes), right.local(notes))
        val conflict = right.reading(book).notes.getValue(item)
        assertTrue(conflict.conflict)
        assertEquals(setOf("Phone", "Tablet"), conflict.versions.map { it.noteText }.toSet())
        right.enqueue(notes, requireNotNull(tabletWriter.resolve(clock, 2, conflict, "Resolved")).body())
        assertNull(right.sync(tablet).single().warning)
        assertNull(left.sync(phone, listOf(notes)).single().warning)
        assertEquals("Resolved", left.reading(book).notes.getValue(item).combined())
        assertEquals(4, left.local(notes).size)
    }

    private fun sixChapters(): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            fun entry(name: String, text: String) {
                val raw = text.encodeToByteArray()
                zip.putNextEntry(ZipEntry(name).apply {
                    time = 1_700_000_000_000L
                    method = ZipEntry.STORED
                    size = raw.size.toLong()
                    crc = CRC32().apply { update(raw) }.value
                })
                zip.write(raw)
                zip.closeEntry()
            }
            entry("mimetype", "application/epub+zip")
            entry("META-INF/container.xml", """
                <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                  <rootfiles><rootfile full-path="book.opf" media-type="application/oebps-package+xml"/></rootfiles>
                </container>""".trimIndent())
            val chapters = 1..6
            val items = chapters.joinToString("") {
                """<item id="c$it" href="ch$it.xhtml" media-type="application/xhtml+xml"/>"""
            }
            val spine = chapters.joinToString("") { """<itemref idref="c$it"/>""" }
            entry("book.opf", """
                <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                    <dc:identifier id="id">urn:example:shared</dc:identifier><dc:title>Shared</dc:title>
                    <dc:language>en</dc:language><meta property="dcterms:modified">2023-11-14T22:13:20Z</meta>
                  </metadata>
                  <manifest><item id="nav" href="nav.xhtml" properties="nav" media-type="application/xhtml+xml"/>$items</manifest>
                  <spine>$spine</spine>
                </package>""".trimIndent())
            fun page(file: String, body: String) = entry(file, """
                <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
                  <head><title>Shared</title></head><body>$body</body>
                </html>""".trimIndent())
            val links = chapters.joinToString("") { """<li><a href="ch$it.xhtml">Chapter $it</a></li>""" }
            page("nav.xhtml", """<nav epub:type="toc"><ol>$links</ol></nav>""")
            chapters.forEach { page("ch$it.xhtml", "<h1>Chapter $it</h1><p>Page $it.</p>") }
        }
        return bytes.toByteArray()
    }
}
