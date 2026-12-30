package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PaginationStylesheetsTest {
    private val bounds = Constraints(maxWidth = 400, maxHeight = 800)
    private val ua = "p { margin: 1em }"
    private val book = linkedMapOf(
        "a.css" to "p { margin: 0 }",
        "b.css" to "@media (max-width:400px) { @media (prefers-color-scheme:dark) { p { color: red } } }"
    )

    @Test
    fun parseStyleDoesNotSupplyPublicationLeading() {
        val styles = PaginationStylesheets(ua, book, 17.6f, 1f, bounds, source = true, darkTheme = false)
        assertEquals(17.6f.sp, styles.parseStyle.fontSize)
        assertEquals(TextUnit.Unspecified, styles.parseStyle.lineHeight)
    }

    @Test
    fun compilesOnlyOnDemandAndPreservesPublicationOrder() {
        var reads = 0
        val sheets = object : Map<String, String> by book {
            override val entries: Set<Map.Entry<String, String>>
                get() { reads++; return book.entries }
        }
        val cache = PaginationStylesheets(ua, sheets, 16f, 1f, bounds, source = false, darkTheme = true)
        assertEquals(0, reads)
        val first = cache.rules
        assertFalse(cache.dark)
        assertNull(cache.chapterMedia())
        assertSame(first, cache.rules)
        assertEquals(1, reads)
        fun parse(path: String?, css: String) =
            CssParser.parse(css, path, 16f, 1f, bounds, false, adaptThemeColors = false).rules
        val expected = book.entries.fold(OptimizedCssRules().merge(parse(null, ua))) { rules, (path, css) ->
            rules.merge(parse(path, css))
        }
        assertEquals(expected, first)
    }

    @Test
    fun eachChapterStartsWithIndependentPublicationMedia() {
        val cache = PaginationStylesheets(ua, book, 16f, 1f, bounds, source = true, darkTheme = true)
        val first = requireNotNull(cache.chapterMedia())
        val second = requireNotNull(cache.chapterMedia())
        assertNotSame(first, second)
        assertEquals(listOf(null, 0), first.ordered.map { it.parent })
        assertEquals(listOf(true, true), first.outcomes)
        CssParser.parse("@media print { p { display:none } }", "one.html", 16f, 1f, bounds,
            cache.dark, adaptThemeColors = false, media = first)
        assertEquals(listOf(true, true, false), first.outcomes)
        assertEquals(listOf(true, true), second.outcomes)
        assertEquals(second.ordered, cache.chapterMedia()?.ordered)
        val light = PaginationStylesheets(ua, book, 16f, 1f, bounds, source = true, darkTheme = false)
        assertEquals(listOf(true, false), light.chapterMedia()?.outcomes)
    }
}
