package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import org.junit.Test

/** Disposable, in-memory K5 controls. Count canonical file bodies, excluding transport and journals of operations. */
class K5ReadingTest {
    private fun device() = Uuid.random().toString()
    private fun id() = Uuid.generateV7().toString()
    private val binding = Binding("fixture", 22, "reader", "SHA256:pin", "/books", device())
    private val owner = OwnerIdentity(binding, device())
    private val library = binding.libraryId
    private val book = BookGeneration(library, "a".repeat(64), id())
    private val progress = ProfileFile(ProfileKind.PROGRESS, book)
    private val now = 1_800_000_000_000L

    private fun slot(device: String, sequence: Long, page: Int, at: Int = page) = buildJsonObject {
        put("schema", 3)
        put("bookHash", book.bookHash)
        put("generationId", book.generationId)
        put("deviceId", device)
        put("libraryId", library)
        put("format", "EPUB")
        put("sequence", sequence)
        put("updatedAtMillis", now + at)
        putJsonObject("locator") { put("page", page) }
    }

    @Test fun repeatedExits() {
        val count = if (System.getenv("DOXA_K5_37") == "1") 5000 else 32
        for (devices in listOf(1, 2, 8)) {
            val ids = List(devices) { device() }
            val exits = List(count) { i -> slot(ids[i % devices], i / devices + 1L, i) }
            val slots = mutableMapOf<String, ByteArray>()
            var bytes3 = 0L
            val start = System.nanoTime()
            for (exit in exits) {
                val encoded = exit.canonical()
                slots[exit.text("deviceId")] = encoded
                bytes3 += encoded.size
                check(decode(encoded) == exit)
            }
            val middle = System.nanoTime()
            var bytes4 = 0L
            var retained = 0
            var rows = emptyPayload
            for ((i, exit) in exits.withIndex()) {
                val merged = ReadingData.movement(book, rows, exit)
                check(merged != rows)
                val encoded = progress.encode(library, owner.profileId, i + 1L, merged)
                bytes4 += encoded.size
                retained = encoded.size
                val saved = progress.decode(library, owner.profileId, encoded)
                check(saved.revision == i + 1L && saved.payload == merged)
                rows = saved.payload.jsonArray
            }
            val end = System.nanoTime()
            check(slots.size == devices && rows.size == devices)
            check(rows == JsonArray(slots.toSortedMap().values.map { decode(it) }))
            check(ReadingData.current(book, rows) == exits.last())
            val still = slot(ids.last(), count / devices + 1L, count - 1, count)
            check(ReadingData.movement(book, rows, still) == rows)
            println("K5 exits count=$count devices=$devices v3Written=$bytes3 v4Written=$bytes4 " +
                "v3Retained=${slots.values.sumOf { it.size }} v4Retained=$retained " +
                "v3Ms=${(middle - start) / 1e6} v4Ms=${(end - middle) / 1e6}")
        }
    }

    private inner class Store : ProfileStore {
        override val access = ProfileAccess(owner, "manager", null, null)
        val files = mutableMapOf<ProfileFile, ByteArray>()
        var written = 0L
        var writes = 0
        override fun sharedRevision() = 2L
        override fun scanShared(): Inventory = error("Personal sync must not scan the library")
        override fun read(file: ProfileFile) = files[file]?.let { file.decode(library, owner.profileId, it) }
        override fun replace(file: ProfileFile, expected: ProfileValue?, payload: JsonElement): ProfileValue {
            check(read(file) == expected)
            val bytes = file.encode(library, owner.profileId, (expected?.revision ?: 0L) + 1, payload)
            val value = file.decode(library, owner.profileId, bytes)
            file.validate(library, value, expected)
            files[file] = bytes
            written += bytes.size
            writes++
            return value
        }
    }

    @Test fun mixedSession() {
        val store = Store()
        val notes = ProfileFile(ProfileKind.NOTES, book)
        val visibility = ProfileFile(ProfileKind.VISIBILITY, book)
        val shelves = ProfileFile(ProfileKind.BOOKSHELVES)
        val phone = ProfileSync(store.access) {}
        val tablet = ProfileSync(store.access) {}
        val a = device()
        val b = device()
        val clock = EventClock(now, 0)
        fun event(device: String, sequence: Long, kind: String, page: Int) =
            requireNotNull(EventWriter(book, device, true).draft(clock, sequence, kind, id(), null,
                buildJsonObject {
                    if (kind == "visibility") put("hidden", true) else {
                        put("action", "create")
                        putJsonObject("fields") {
                            putJsonObject("locator") { put("page", page) }
                            if (kind == "highlight") put("color", 2)
                        }
                    }
                }))
        val highlight = event(a, 1, "highlight", 12)
        val bookmark = event(b, 1, "bookmark", 27)
        val hide = event(b, 2, "visibility", 0)
        val positions = listOf(slot(a, 1, 14), slot(b, 1, 28))
        val segments = listOf(StreamState(book, a).next(listOf(highlight)),
            StreamState(book, b).next(listOf(bookmark, hide))).map { it.canonical() }
        val view = Journal(book, segments.map { decode(it) }).history().project()
        check(view.items.size == 2 && view.hidden == true && view.pending.isEmpty() && view.quarantined.isEmpty())
        val v3 = segments.sumOf { it.size } + positions.sumOf { it.canonical().size }

        fun LibraryEvent.body() = decode(row()).getValue("event").jsonObject
        fun ProfileSync.flush(files: Collection<ProfileFile> = pending()) {
            check(sync(store, files).all { it.warning == null } && pending().isEmpty())
        }
        phone.enqueue(notes, highlight.body())
        phone.enqueue(progress, positions.first())
        phone.flush()
        val personal = listOf(notes, progress, visibility)
        tablet.flush(personal)
        tablet.enqueue(notes, bookmark.body())
        tablet.enqueue(visibility, hide.body())
        tablet.enqueue(progress, positions.last())
        tablet.flush()
        val writes = store.writes
        tablet.enqueue(progress, slot(b, 2, 28, 29))
        check(tablet.pending().isEmpty())
        tablet.flush()
        check(store.writes == writes)
        val retained = store.files.values.sumOf { it.size }
        val written = store.written
        val shelf = id()
        for ((i, change) in listOf(Shelves.Create("Travel", 1), Shelves.Add(book)).withIndex()) {
            tablet.enqueue(shelves, requireNotNull(Shelves.draft(library, b, i + 3L, clock,
                shelf, change, setOf(book))))
        }
        tablet.flush()
        for (client in listOf(phone, tablet)) {
            client.flush(personal + shelves)
            check(client.reading(book) == view)
            val rows = client.local(progress)
            check(rows.size == 2 && rows.toSet() == positions.toSet())
            check(ReadingData.current(book, rows) == positions.last())
            check(client.shelves(setOf(book)).single() == Shelves.Shelf(shelf, "Travel", 1, setOf(book)))
        }
        check(store.writes == writes + 1 && store.files.size == 4)
        println("K5 mixed devices=2 v3WrittenRetained=$v3 v4Written=$written v4Retained=$retained " +
            "v4Writes=$writes unchangedWrites=0 extraShelfBytes=${store.written - written}")
    }
}
