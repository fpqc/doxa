package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import io.github.fpqc.doxa.shared.reader.SharedPlaybackFragment
import org.junit.Assert.*
import org.junit.Test

class ParagraphSpeechPaintTest {
    private val block = ParagraphBlock(
        content = AnnotatedString("example"), cfi = "a", blockIndex = 1, startCharOffsetInSource = 10
    )
    private val band = SharedPlaybackFragment("a", 6, 16)

    @Test fun onlyTheMatchingParagraphReadsTheLatestWordAtDrawTime() {
        var reads = 0
        var start = 8
        fun read(b: SharedPlaybackFragment): SharedPlaybackFragment {
            reads++
            return b.withWord("a", start, start + 3)
        }
        assertNull(paragraphSpeechPaint(block.copy(cfi = "b"), band, Color.Blue, ::read))
        val paint = checkNotNull(paragraphSpeechPaint(block, band, Color.Blue, ::read))
        assertEquals(0, reads)
        assertEquals(0..5, paint.range)
        assertEquals(0..0, paint.word())
        start = 13
        assertEquals(3..5, paint.word())
        start = 6
        assertNull(paint.word())
        assertEquals(3, reads)
    }

    @Test fun publisherBackgroundKeepsTheSpanRenderer() {
        assertTrue(block.canPaintSpeechBehindText())
        val styled = buildAnnotatedString {
            append(block.content)
            addStyle(SpanStyle(background = Color.Red), 0, 2)
        }
        assertFalse(block.copy(content = styled).canPaintSpeechBehindText())
    }
}
