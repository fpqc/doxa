package com.aryan.reader.epubreader

import com.aryan.reader.epub.*
import org.junit.Assert.*
import org.junit.Test

class ReaderSectionsTest {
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
