package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.unit.Constraints
import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderBookFontsTest {
    private val userAgent = """@font-face { font-family: Default; src: url(stock.ttf) }"""
    private val sheets = linkedMapOf(
        "OPS/css/base.css" to """
            /* @font-face {font-family: Ignore; src: url(skip.ttf)} */
            p.note:not(.first) { color: black; font-weight: bold }
            @font-face { font-family: Body; src: local(Body), url(../fonts/book.woff) format("woff"),
                url(../fonts/book.woff2) format("woff2"); font-weight: 700 }
            @font-face { font-family: Missing; }
        """,
        "OPS/alt/book.css" to """
            @supports (display: grid) {
                @font-face { font-family: Body; src: url(italic.otf); font-style: italic }
            }
            @media (min-width: 600px) {
                @font-face { font-family: Wide; src: url(../fonts/wide.ttf) }
            }
        """
    )
    private val narrow = Constraints(maxWidth = 360, maxHeight = 800)
    private val wide = Constraints(maxWidth = 960, maxHeight = 640)

    @Test
    fun fontDiscoveryMatchesTheFullParserAcrossPageSlotsAndSourcePaths() {
        for (bounds in listOf(narrow, wide)) {
            fun oldFaces(path: String?, text: String) =
                CssParser.parse(text, path, 18f, 2f, bounds, isDarkTheme = false, adaptThemeColors = false).fontFaces
            val expected = oldFaces(null, userAgent) + sheets.flatMap { (path, css) -> oldFaces(path, css) }
            assertEquals(expected, readerFontFaces(userAgent, sheets, bounds))
        }
        assertEquals(
            listOf("stock.ttf", "OPS/fonts/book.woff2", "OPS/alt/italic.otf"),
            readerFontFaces(userAgent, sheets, narrow).map { it.src }
        )
        assertEquals("OPS/fonts/wide.ttf", readerFontFaces(userAgent, sheets, wide).last().src)
    }

    @Test
    fun omittedPublisherCssLeavesOnlyUserAgentFonts() {
        assertEquals(listOf("stock.ttf"), readerFontFaces(userAgent, emptyMap(), wide).map { it.src })
    }
}
