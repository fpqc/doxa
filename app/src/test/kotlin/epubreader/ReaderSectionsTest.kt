package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.epub.*
import org.junit.Assert.*
import org.junit.Test

class ReaderSectionsTest {
    @Test fun fileBoundariesAvoidProjectionAndInlineMarkersStillUseTheExactPoint() = kotlinx.coroutines.runBlocking {
        val files = listOf("a", "b", "c").mapIndexed { i, path -> SourceDocument(i, path, path) }
        val toc = SourceToc.resolve(files, listOf(EpubTocEntry("first", "a", null, 0),
            EpubTocEntry("second", "c", "middle", 0)), emptyList()) { sequenceOf("middle" to 9) }
        repeat(100) {
            assertEquals("first", toc.sectionAt(it % 2) { error("decoded a whole document") }?.title)
        }
        assertEquals("first", toc.sectionAt(2) { SourcePoint(2, 8) }?.title)
        assertEquals("second", toc.sectionAt(2) { SourcePoint(2, 9) }?.title)
        assertNull(toc.sectionAt(2) { null })
    }

    @Test fun twoHeadingsOnOnePageRemainSeparateJumpTargets() {
        val file = SourceDocument(0, "one.xhtml", "Book")
        val entries = listOf("first", "second").map { EpubTocEntry(it, file.path, it, 0) }
        val toc = SourceToc.resolve(listOf(file), entries, emptyList()) { sequenceOf("first" to 5, "second" to 35) }
        val first = requireNotNull(toc.target(file.path, "first"))
        val second = requireNotNull(toc.target(file.path, "second"))
        assertEquals(35, second.start.offset)
        assertEquals(first, toc.active(SourcePoint(0, 34)))
        assertEquals(second, toc.active(SourcePoint(0, 35)))
        assertEquals("first (1/1)", ReaderSection(first, sectionPages(3, 3, false, 7)).label(listOf(3)))
        assertEquals("second (1-2/4)", ReaderSection(second, sectionPages(3, null, false, 7)).label(listOf(3, 4)))
    }

    @Test fun onlyAMidPageBoundarySharesTheLastPage() {
        assertEquals(2..5, sectionPages(2, 6, true, 12))
        assertEquals(2..6, sectionPages(2, 6, false, 12))
        assertEquals(2..11, sectionPages(2, null, false, 12))
    }
}
