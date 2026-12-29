package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

class TextDecorationLineTest {
    private fun parse(css: String, important: Boolean = false) = CssParser.parseProperties(
        properties = css,
        baseFontSizeSp = 16f,
        density = 1f,
        constraints = Constraints(maxWidth = 400, maxHeight = 800),
        onlyImportant = important,
        isDarkTheme = false,
        adaptThemeColors = false
    )

    @Test
    fun longhandsPreserveTheWaveColorOffsetAndStrike() {
        val style = parse(
            "text-decoration-style: wavy; text-decoration-color: #ff0000; " +
                "text-decoration-line: line-through UNDERLINE; text-underline-offset: 2px"
        )
        assertEquals(2.dp, style.textUnderlineOffset)
        val policy = readerCustomUnderlinePolicy(style.spanStyle, style)
        assertEquals(TextDecoration.LineThrough, policy.spanStyle.textDecoration)
        assertEquals("wavy|${Color.Red.value}|2.0", policy.annotationData)
    }

    @Test
    fun laterLineWinsInEitherOrderWithoutClearingOtherProperties() {
        val style = parse("text-decoration: line-through dotted; text-decoration-line: underline")
        assertEquals(TextDecoration.Underline, style.spanStyle.textDecoration)
        assertEquals("dotted", style.textDecorationStyle)
        assertEquals(TextDecoration.LineThrough,
            parse("text-decoration-line: underline; text-decoration: line-through").spanStyle.textDecoration)
        assertEquals(TextDecoration.None,
            parse("text-decoration: underline; text-decoration-line: none").spanStyle.textDecoration)
    }

    @Test
    fun bothSpellingsShareTheKeywordCascadeAcrossRules() {
        val parent = parse("text-decoration: line-through")
        val inherited = parse("text-decoration: underline")
            .merge(parse("text-decoration-line: inherit !important", important = true))
        assertEquals(TextDecoration.LineThrough, inherited.resolveCssWideKeywords(parent).spanStyle.textDecoration)
        val overridden = parse("text-decoration: inherit").merge(parse("text-decoration-line: underline"))
        assertEquals(TextDecoration.Underline, overridden.resolveCssWideKeywords(parent).spanStyle.textDecoration)
        val reversed = parse("text-decoration-line: inherit; text-decoration: none")
        assertEquals(TextDecoration.None, reversed.resolveCssWideKeywords(parent).spanStyle.textDecoration)
    }

    @Test
    fun invalidLonghandCannotOverrideAnEarlierDeclaration() {
        val css = parse("text-decoration: line-through; text-decoration-line: wavy underline")
        assertEquals(TextDecoration.LineThrough, css.spanStyle.textDecoration)
        assertEquals(null, css.textDecorationStyle)
    }
}
