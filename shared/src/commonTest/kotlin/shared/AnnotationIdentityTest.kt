package io.github.fpqc.doxa.shared

import io.github.fpqc.doxa.shared.pdf.*
import kotlin.test.*
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class AnnotationIdentityTest {
    private val identity = AnnotationIds.create(100L).copy(noteHeads = listOf(AnnotationIds.next(), AnnotationIds.next()))

    @Test fun independentItemsAndLegacyReads() {
        val marks = mutableListOf<UserHighlight>()
        repeat(2) {
            EpubAnnotationSerializer.processAndAddHighlight("range", "anchor", HighlightColor.YELLOW, 2, marks)
        }
        assertEquals(2, marks.map { it.identity?.itemId }.distinct().size)
        assertTrue(marks.all { it.id[14] == '7' })
        val first = marks.first().copy(identity = identity)
        val json = EpubAnnotationSerializer.highlightsToJson(listOf(first))
        assertEquals(first, EpubAnnotationSerializer.parseHighlightsJson(json).single())
        assertEquals(first, EpubAnnotationSerializer.parseHighlightJsonLenient(json))
        val old = """[{"cfi":"range","text":"abc","chapterIndex":1}]"""
        assertEquals(EpubAnnotationSerializer.parseHighlightsJson(old), EpubAnnotationSerializer.parseHighlightsJson(old))
        val pin = EpubBookmark("loc", "Title", snippet = "words", pageInChapter = 2, totalPagesInChapter = 3,
            chapterIndex = 1, identity = identity, createdAtMillis = 100)
        assertEquals(pin, EpubAnnotationSerializer.parseBookmarksJson(
            EpubAnnotationSerializer.bookmarksToJson(listOf(pin))).single())
    }

    @Test fun legacyUpgradePersistsOnceBeforePublication() {
        var writes = 0
        fun upgrade(row: SharedPdfBookmark) = row.identifiedForPublication(
            row.identity, row.createdAt, { copy(identity = it) }, { writes++ })
        val first = upgrade(SharedPdfBookmark(9, "old"))
        val loaded = SharedPdfBookmarkSerializer.decode(SharedPdfBookmarkSerializer.encode(listOf(first))).single()
        assertEquals(first, upgrade(loaded))
        assertEquals(1, writes)
    }

    @Test fun targetedPdfBookmarks() {
        val one = SharedPdfBookmark(2, "one", 100, identity)
        val two = one.copy(identity = AnnotationIds.create(101))
        val decoded = SharedPdfBookmarkSerializer.decode(SharedPdfBookmarkSerializer.encode(listOf(one, two)))
        val state = SharedPdfReaderState.initial(pageCount = 4).reduce(SharedPdfReaderAction.BookmarksLoaded(decoded))
        assertEquals(state.bookmarks, state.reduce(SharedPdfReaderAction.BookmarkDeleted(2)).bookmarks)
        val insert = SharedPdfReaderAction.BookmarkToggled(2, createdAt = 101, insertionId = "blank")
        val extra = state.reduce(insert)
        val blank = extra.bookmarks.single { it.insertionId == "blank" }
        assertEquals("blank", blank.readerFields().fields.getValue("locator").jsonObject.getValue("insertionId").jsonPrimitive.content)
        assertEquals(listOf(one,two), extra.reduce(insert).bookmarks)
        val renamed = state.reduce(SharedPdfReaderAction.BookmarkRenamed(2, "changed", identity.itemId))
        assertEquals(listOf("changed","one"), renamed.bookmarks.map { it.label })
        assertEquals(listOf(two), renamed.reduce(SharedPdfReaderAction.BookmarkDeleted(2, identity.itemId)).bookmarks)
    }

    @Test fun precisionThreadsAndLegacyInk() {
        val points = listOf(PdfPagePoint(0.12345678f,0.7959314f,9321))
        val ink = SharedPdfLegacyInkAnnotation("i", 1, colorArgb = 12, strokeWidth = 1.33333f,
            points = points, identity = identity)
        val raw = SharedPdfLegacyInkCodec.encode(listOf(ink))
        assertEquals(ink, SharedPdfLegacyInkCodec.decode(raw) { error("lost id") }.annotations.single())
        val comments = listOf(SharedPdfAnnotationComment("a", contents = "  first  ", createdAt = 123,
            modifiedAt = 125, identity = identity), SharedPdfAnnotationComment("b", "a", "A", "reply", 126, 130,
            AnnotationIds.create(126)))
        val box = PdfPageBounds(.0001234567f, .25f, .8f, .99f)
        val annotation = SharedPdfAnnotation("h", 2, PdfAnnotationKind.HIGHLIGHT, bounds = box, boundsList = listOf(box),
            colorArgb = -123456, rangeStartIndex = 3, rangeEndIndex = 32, comments = comments, text = "exact",
            identity = identity)
        assertEquals(annotation, SharedPdfAnnotationSerializer.decode(SharedPdfAnnotationSerializer.encode(listOf(annotation))).single())
        val state = annotation.copy(points = points)
        val draft = state.readerFields()
        assertEquals(state, state.withReaderFields(draft.fields, identity))
        assertEquals(setOf("colorArgb"), state.copy(colorArgb = 77).readerFields().changesSince(draft).keys)
        assertEquals(setOf("locator"), state.copy(points = emptyList()).readerFields().changesSince(draft).keys)
        val legacy = SharedPdfLegacyHighlight("h",2,listOf(box),"YELLOW",-123456,"exact",3,32,
            HighlightStyle.UNDERLINE,"note",comments,identity)
        assertEquals(legacy, SharedPdfLegacyHighlightCodec.decode(SharedPdfLegacyHighlightCodec.encode(listOf(legacy))) {
            error("lost id")
        }.single())
        for (n in listOf(-0f, Float.MAX_VALUE, .0001234567f))
            assertEquals(n.toBits(), n.annotationBits().annotationFloat().toBits())
        assertFails { Float.NaN.annotationBits() }
    }
}
