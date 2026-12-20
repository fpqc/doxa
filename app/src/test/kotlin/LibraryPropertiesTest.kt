package io.github.fpqc.doxa

import io.github.fpqc.doxa.data.RecentFileItem
import org.junit.Assert.*
import org.junit.Test
import io.github.fpqc.doxa.shared.ReaderWordReplacementRule

class LibraryPropertiesTest {
    @Test fun conflictsKeepDestinationByDefaultAndExactDuplicatesAreIgnored() {
        val rule = ReaderWordReplacementRule("1", "Fox", "cat", enabled = false)
        val conflict = rule.copy(id = "2", from = "fox", to = "wolf")
        val extra = rule.copy(from = "bird", wholeWord = false, isRegex = true)
        val result = mergeRules(listOf(rule), listOf(rule.copy(id = "3"), conflict, extra), false)
        assertEquals(1, result.conflicts)
        assertEquals(rule, result.rules.first())
        assertEquals(2, result.rules.map { it.id }.distinct().size)
        assertEquals(extra, result.rules.last().copy(id = extra.id))
        assertEquals("wolf", mergeRules(listOf(rule), listOf(conflict), true).rules.single().to)
    }

    @Test fun targetsExcludeSourceDuplicatesAndUnsupportedFormats() {
        val book = RecentFileItem("a", null, FileType.EPUB, "First", 1)
        val other = book.copy(bookId = "b", author = "Writer")
        val pdf = other.copy(bookId = "c", type = FileType.PDF)
        val books = listOf(book, other, other, pdf)
        val words = TransferGroups(emptySet(), true, false)
        assertEquals(listOf(other), books.targetsFor("a", words))
        assertEquals(listOf(other, pdf), books.targetsFor("a", words.copy(speech = true)))
        assertTrue(other.matchesPropertySearch("  WRIT "))
    }
}
