package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import io.github.fpqc.doxa.shared.reader.ReaderTypographyLayer
import io.github.fpqc.doxa.tts.splitTextIntoChunksWithSourceOffsets
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CssQuoteKeywordsReproTest {
    @Test
    fun cssQuoteInstructionsDoNotBecomePageOrSpeechText() {
        val entries = mutableMapOf<String, String>()
        val epub = requireNotNull(javaClass.getResourceAsStream("/epub/css-quote-keywords.epub"))
        ZipInputStream(epub).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes().decodeToString()
            }
        }
        val expected = listOf(
            "Bare: “Alpha”.",
            "Keyword: “Bravo”.",
            "Nested: “Outer ‘Inner’ end”.",
            "Literal: open-quoteDeltaclose-quote."
        )
        assertPageAndSpeechText(entries.getValue("chapter.xhtml"), entries.getValue("quote.css"), expected)
    }

    @Test
    fun blockAndInlineQuotesShareDepthInReadingOrder() {
        assertPageAndSpeechText(
            html = """<div class="outer"><p><q>Inner</q></p></div><p><q>Next</q></p>""",
            css = """
                .outer::before { display: block; content: open-quote; }
                .outer::after { display: block; content: close-quote; }
                q::before { content: open-quote; }
                q::after { content: close-quote; }
            """.trimIndent(),
            expected = listOf("“", "‘Inner’", "”", "“Next”"),
            expectedSpeech = listOf("‘Inner’", "“Next”")
        )
    }

    @Test
    fun suppressedQuotesChangeDepthAndLiteralTokensDoNot() {
        assertPageAndSpeechText(
            html = """<p><span>First</span><q>Second</q></p>""",
            css = """
                span::before { content: close-quote no-open-quote 'open-quote' open-quote; }
                span::after { content: close-quote no-close-quote; }
                q::before { content: OPEN-QUOTE; }
                q::after { content: CLOSE-QUOTE; }
            """.trimIndent(),
            expected = listOf("open-quote‘First’“Second”")
        )
    }

    @Test
    fun generatedMarksMoveSemanticCfiAndSpeechOffsetsWithinTheSameParagraph() {
        val size = Constraints(maxWidth = 400, maxHeight = 800)
        val style = TextStyle(fontSize = 16.sp)
        val density = Density(1f)
        val html = """<p>Read <q>Alpha</q>. Next word.</p>"""

        fun render(before: String, after: String): Pair<SemanticTextBlock, List<TtsChunk>> {
            fun rules(css: String) = CssParser.parse(css, null, 16f, 1f, size, false).rules
            val css = "q::before { content: $before; } q::after { content: $after; }"
            val blocks = androidHtmlToSemanticBlocks(
                html, rules(UserAgentStylesheet.default).merge(rules(css)),
                style, "chapter.xhtml", "", density, emptyMap(), size
            )
            val styled = ContentStyler(
                style, emptyMap(), density, false, Color.White, Color.Black,
                "chapter.xhtml", "", ReaderTypographyLayer()
            ).style(blocks)
            return blocks.filterIsInstance<SemanticTextBlock>().single() to streamSpeech(
                html, listOf(Page(styled)), css = mapOf("q.css" to css)
            )
        }

        // Force both layouts so the audit remains meaningful when bare q defaults change.
        val (plain, plainSpeech) = render("none", "none")
        val (marked, markedSpeech) = render("open-quote", "close-quote")
        assertEquals(plain.blockIndex, marked.blockIndex)
        assertEquals(requireNotNull(plain.cfi), marked.cfi)
        for ((word, shift) in listOf("Alpha" to 1, "Next" to 2)) {
            fun offset(block: SemanticTextBlock): Int {
                val index = block.text.indexOf(word)
                require(index >= 0)
                val point = semanticCfiForBlock(block, block.startCharOffsetInSource + index)
                return parseSemanticCfi(requireNotNull(point)).charOffset
            }
            fun speechOffset(chunks: List<TtsChunk>): Int {
                val chunk = chunks.single { word in it.text }
                return chunk.startOffsetInSource + chunk.text.indexOf(word)
            }
            assertEquals(offset(plain) + shift, offset(marked))
            assertEquals(offset(plain), speechOffset(plainSpeech))
            assertEquals(offset(marked), speechOffset(markedSpeech))
        }
    }

    @Test fun bareQuotesNestAndAuthorContentStillWins() {
        assertPageAndSpeechText(
            """<p><q>Outer <q>Inner</q></q> <q class="plain">Plain</q></p>""",
            "q.plain::before, q.plain::after { content: none; }",
            listOf("“Outer ‘Inner’” Plain")
        )
    }

    @Test fun inheritedPairsRepeatAndNoneStillChangesDepth() {
        assertPageAndSpeechText(
            """<p><q>One <q>Two <q>Three</q></q></q> <q class="off">Hidden <q class="on">Inside</q></q></p>""",
            """html { quotes: "[" "]" "(" ")" }
               .off { quotes: none }
               .on { quotes: "A" "B" "C" "D" }""",
            listOf("[One (Two (Three))] Hidden CInsideD")
        )
    }

    @Test fun autoAndExplicitInheritanceOverrideEarlierPairs() {
        assertPageAndSpeechText(
            """<p><q class="plain">A</q> <q class="override">B</q> <q>C</q></p>""",
            """p { quotes: "[" "]" }
               q { quotes: "(" ")" }
               q.plain { quotes: auto }
               q.override { quotes: inherit }""",
            listOf("“A” [B] (C)")
        )
    }

    @Test fun languageInheritsAcrossBlocksAndChangesWithinQuotes() {
        assertPageAndSpeechText(
            """<div lang="fr-CA"><p><q>Un <q lang="ja">Deux</q></q></p>
               <p xml:lang="de"><q>Haus <q>Baum</q></q></p>
               <p lang="ja-JP"><q>外<q>内</q></q></p>
               <p lang="zz"><q>Fallback</q></p></div>""",
            "",
            listOf("«\u00a0Un 『Deux』\u00a0»", "„Haus ‚Baum‘“", "「外『内』」", "“Fallback”")
        )
    }

    @Test fun explicitPairsBeatBookLanguageAndAutoRestoresIt() {
        assertPageAndSpeechText(
            """<p><q>Test</q> <q class="auto">Book</q></p>""",
            """p { quotes: "[" "]" } q.auto { quotes: auto }""",
            listOf("[Test] 「Book」"), language = "ja"
        )
    }

    private fun assertPageAndSpeechText(
        html: String,
        css: String,
        expected: List<String>,
        expectedSpeech: List<String> = expected,
        language: String = ""
    ) {
        val size = Constraints(maxWidth = 400, maxHeight = 800)
        val style = TextStyle(fontSize = 16.sp)
        val density = Density(1f)
        fun rules(css: String) = CssParser.parse(css, null, 16f, 1f, size, false).rules
        val blocks = androidHtmlToSemanticBlocks(
            html,
            rules(UserAgentStylesheet.default).merge(rules(css)),
            style, "chapter.xhtml", "", density, emptyMap(), size, bookLanguage = language
        )
        val styler = ContentStyler(
            style, emptyMap(), density, false, Color.White, Color.Black,
            "chapter.xhtml", "", ReaderTypographyLayer()
        )
        val paragraphs = styler.style(blocks).filterIsInstance<ParagraphBlock>()
        val text = paragraphs.map { it.content.text }
        // BookPaginator queues only text blocks with a source locator.
        val speech = paragraphs.filter { it.cfi != null }.flatMap { paragraph ->
            splitTextIntoChunksWithSourceOffsets(paragraph.content.text).map { it.text }
        }
        assertEquals("Paginated paragraphs", expected, text)
        assertEquals("Read Aloud chunks", expectedSpeech, speech)
    }
}
