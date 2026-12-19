package io.github.fpqc.doxa.epub

import org.junit.Assert.*
import org.junit.Test

class SourceTocTest {
    private fun SourceFixture.resolve(vararg anchors: Pair<String, Int>): SourceToc {
        fun entries(rows: List<String>) = rows.map { path ->
            EpubTocEntry(path, path.substringBefore('#'), path.substringAfter('#', "").ifEmpty { null }, 0)
        }
        return SourceToc.resolve(bodies.indices.map { SourceDocument(it, "s$it.xhtml", "File $it") },
            entries(nav), entries(ncx)) { anchors.asSequence() }
    }

    @Test fun startupResolvesOnlyCurrentAndInheritedMarkers() = kotlinx.coroutines.runBlocking {
        val files = List(100) { SourceDocument(it, "f$it", "file $it") }
        val nav = files.filter { it.index % 2 == 0 }.reversed().map { EpubTocEntry(it.title, it.path, "middle", 0) }
        val reads = mutableSetOf<Int>()
        val toc = SourceToc.window(SourceSpine(files, nav), 50) { reads.add(it); mapOf("middle" to 12) }
        assertEquals(setOf(48, 50), reads)
        assertEquals("file 48", toc.active(SourcePoint(50, 11))?.title)
        assertEquals("file 50", toc.active(SourcePoint(50, 12))?.title)
    }

    @Test fun orderDoesNotRequireLengthsOrOverflowAtEndOfLargeDocument() {
        assertTrue(SourcePoint(0, Int.MAX_VALUE) < SourcePoint(1, 0))
        assertTrue(SourcePoint(Int.MAX_VALUE, Int.MAX_VALUE).ordinal > 0)
        assertThrows(IllegalArgumentException::class.java) { SourcePoint(-1, 0) }
        assertThrows(IllegalArgumentException::class.java) { SourcePoint(0, -1) }
    }

    @Test fun fiveUnitSentenceAtTheEndOfAnIntSizedFileCannotAliasTheNextFile() {
        val sentences = Int.MAX_VALUE / 5
        val last = SourcePoint(0, (sentences - 1) * 5)
        assertEquals(429496729, sentences)
        assertEquals(5L, SourcePoint(0, sentences * 5).ordinal - last.ordinal)
        assertTrue(last.ordinal < SourcePoint(1, 0).ordinal)
        val maximum = SourcePoint(Int.MAX_VALUE, Int.MAX_VALUE).ordinal
        assertEquals(Int.MAX_VALUE, (maximum ushr 32).toInt())
        assertEquals(Int.MAX_VALUE, maximum.toInt())
    }

    @Test fun oneDocumentWithSeveralSectionsAndInlineAnchor() {
        val toc = SourceFixtures.three.resolve("h1" to 0, "h2" to 1200, "h3" to 2400)
        assertEquals(3, toc.rows.size)
        assertEquals(toc.rows[1], toc.active(SourcePoint(0, 1200)))
        assertEquals(toc.rows[0], toc.previous(SourcePoint(0, 1200)))
        assertEquals(toc.rows[2], toc.next(SourcePoint(0, 1201)))
        assertNull(toc.previous(SourcePoint(0, 0)))
        assertNull(toc.next(SourcePoint(0, 2400)))
        val inside = SourceFixtures.inline.resolve("inside" to "Before ".length)
        assertEquals(SourcePoint(0, 7), inside.rows.single().start)
        assertNull(inside.active(SourcePoint(0, 6)))
    }

    @Test fun missingFragmentFallsBackWithinItsOwnDocumentAndDuplicateUsesFirst() {
        val missing = SourceFixtures.missing.resolve().rows.single()
        assertEquals("absent", missing.missingFragment)
        assertEquals(SourcePoint(0, 0), missing.start)
        val duplicate = SourceFixtures.inline.resolve("inside" to 7, "inside" to 23)
        assertEquals(7, duplicate.rows.single().start.offset)
    }

    @Test fun drawerRetainsOutOfOrderRowsButReadingFollowsTheSpine() {
        val toc = SourceFixtures.reversed.resolve()
        assertEquals(listOf(1, 0), toc.rows.map { it.start.sourceIndex })
        assertEquals(toc.rows.last(), toc.active(SourcePoint(0, 3)))
        assertEquals(toc.rows.first(), toc.next(SourcePoint(0, 3)))
        assertEquals(toc.rows.last(), toc.previous(SourcePoint(1, 0)))
    }

    @Test fun navWinsOverNcxAndNoTocFallsBackToSpine() {
        assertEquals("s0.xhtml", SourceFixtures.disagree.resolve().rows.single().title)
        val ncx = SourceFixtures.disagree.copy(nav = emptyList()).resolve()
        assertEquals(SourcePoint(1, 0), ncx.rows.single().start)
        assertEquals(listOf("File 0", "File 1"), SourceFixtures.none.resolve().rows.map { it.title })
    }

    @Test fun oneSectionCanCrossFilesAndFrontMatterCanPrecedeTheFirstMarker() {
        val split = SourceFixtures.split.resolve()
        assertEquals(split.rows.single(), split.active(SourcePoint(1, 4)))
        val front = SourceFixtures.front.resolve()
        assertNull(front.active(SourcePoint(1, 2)))
        assertEquals(SourcePoint(2, 0), front.next(SourcePoint(1, 2))?.start)
    }

    @Test fun nestingAndRepeatedPathsPreserveOccurrenceIdentity() {
        val docs = listOf(SourceDocument(0, "a", "A"), SourceDocument(1, "b", "B"), SourceDocument(2, "a", "Again"))
        val rows = listOf(EpubTocEntry("Part", "a", null, 0), EpubTocEntry("Child", "a", "x", 1),
            EpubTocEntry("Next", "b", "x", 0), EpubTocEntry("Not in spine", "other", null, 0))
        val loads = mutableListOf<Int>()
        val toc = SourceToc.resolve(docs, rows, emptyList()) {
            loads += it.index
            sequenceOf("x" to it.index)
        }
        assertEquals(listOf(0, 1), loads)
        assertEquals(3, toc.rows.size)
        assertEquals("Child", toc.active(docs.first().start)?.title)
        assertEquals(SourcePoint(1, 1), toc.next(docs.first().start)?.start)
        assertNotEquals(docs[0].start, docs[2].start)
    }
}
