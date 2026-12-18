package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.text.AnnotatedString
import io.github.fpqc.doxa.epub.SourceDocument
import io.github.fpqc.doxa.epub.SourceSpine
import io.github.fpqc.doxa.epubreader.BookSpeech
import io.github.fpqc.doxa.epubreader.BookUtterances
import io.github.fpqc.doxa.epubreader.SpeechRead
import io.github.fpqc.doxa.paginatedreader.data.BookProcessingInput
import io.github.fpqc.doxa.paginatedreader.data.SourceArtifacts
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

internal fun streamSpeech(
    html: String, pages: List<Page>, from: Int? = null, css: Map<String, String> = emptyMap(),
): List<TtsChunk> = runBlocking {
    val dir = kotlin.io.path.createTempDirectory().toFile()
    try {
        val file = SourceDocument(0, "chapter.xhtml", "Test")
        val spine = SourceSpine(listOf(file), emptyList())
        dir.resolve(file.path).writeText(html)
        val input = BookProcessingInput(emptyList(), UserAgentStylesheet.default, css,
            16f, 1f, 400, 800, bookLanguage = "en", sourceSpine = spine)
        val book = requireNotNull(SourceArtifacts(dir, "book", input).complete(spine, dir, { true }) { _, _ -> pages })
        val stream = requireNotNull(BookUtterances.assemble(book) { true })
        if (from == null) return@runBlocking stream.units
        val sentence = BookSpeech(book).onPage(from) { true } as SpeechRead.Sentence
        val entry = requireNotNull(stream.atPage(sentence))
        entry.chunks.drop(entry.index)
    } finally {
        dir.deleteRecursively()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PaginatedTtsChunksTest {
    private fun page(text: String, start: Int, block: Int = 0) = Page(listOf(ParagraphBlock(
        content = AnnotatedString(text), blockIndex = block, cfi = "/4/${block + 1}",
        startCharOffsetInSource = start, endCharOffsetInSource = start + text.length
    )))

    @Test
    fun layoutBreaksDoNotChangeSpeechOrItsAnchor() {
        val pages = listOf(page("A boundary", 0), page("mid", 12), page("word.", 15), page("Next.", 0, 1))
        val html = """<p style="white-space:pre-wrap">A boundary  midword.</p><p>Next.</p>"""
        val chunks = streamSpeech(html, pages)
        assertEquals(listOf("A boundary  midword.", "Next."), chunks.map { it.text })
        assertEquals(listOf("/4/1", "/4/2"), chunks.map { it.sourceCfi })
        assertEquals(listOf(0, 0), chunks.map { it.startOffsetInSource })
    }

    @Test
    fun manualTurnSlicesFirstChunkAndPreservesNextChunk() {
        val first = "A sentence begins"
        val tail = "and continues."
        // Together these exceed the 250-character grouping target. After trimming to
        // page two they would fit, so re-splitting the visible text would merge them.
        val second = "Another " + "another ".repeat(27) + "sentence."
        val source = "$first $tail $second"
        val pages = listOf(page(first, 0), page("$tail $second", first.length + 1))
        val html = "<p>$source</p>"
        val original = streamSpeech(html, listOf(page(source, 0)))
        assertEquals(listOf("$first $tail", second), original.map { it.text })
        assertEquals(original, streamSpeech(html, pages))
        val resumed = streamSpeech(html, pages, 1)
        assertEquals(listOf(tail, second), resumed.map { it.text })
        assertEquals(listOf(source.indexOf(tail), source.indexOf(second)), resumed.map { it.startOffsetInSource })
        assertEquals(original.last(), resumed.last())
    }

    @Test
    fun manualTurnKeepsSameLineLowercaseContinuationTogether() {
        val first = "A sentence begins"
        val visible = "and continues. " + "another ".repeat(29) + "sentence."
        val source = "$first $visible"
        val html = "<p>$source</p>"
        val start = first.length + 1
        val pages = listOf(page(first, 0), page(visible, start))

        assertEquals(source, streamSpeech(html, pages).single().text)
        val resumed = streamSpeech(html, pages, 1).single()
        assertEquals(visible, resumed.text)
        assertEquals(start, resumed.startOffsetInSource)
    }
}
