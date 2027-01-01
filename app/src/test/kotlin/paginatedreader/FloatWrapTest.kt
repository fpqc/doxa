package io.github.fpqc.doxa.paginatedreader

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class FloatWrapTest {
    private val density = Density(1f)
    private val style = TextStyle(fontSize = 16.sp, lineHeight = 24.sp)
    private val constraints = Constraints(maxWidth = 240, maxHeight = 500)
    private val measurer = TextMeasurer(
        createFontFamilyResolver(RuntimeEnvironment.getApplication() as Context),
        density, LayoutDirection.Ltr,
    )
    private fun provider(hidden: Boolean = false) =
        SuspendingAndroidBlockMeasurementProvider(measurer, constraints, style, density, 1f, hidden)

    private fun wrapped(width: Int, text: String = "After the picture") = WrappingContentBlock(
        ImageBlock("float", null, width.toFloat(), 60f, BlockStyle(width = width.dp), blockIndex = 0),
        listOf(ParagraphBlock(AnnotatedString(text), blockIndex = 1, startCharOffsetInSource = 73)),
        blockIndex = 0,
    )

    @Test fun fullWidthImagePlacesTextBelowIt() = runTest(ChapterTextLayout(measurer)) {
        val block = wrapped(240)
        assertTrue(provider().measure(block) > 60)
        assertEquals(60 + provider(true).measure(block), provider().measure(block))
    }

    @Test fun hiddenImageStillAppliesOuterBox() = runTest(ChapterTextLayout(measurer)) {
        val block = wrapped(120).copy(style = BlockStyle(minHeight = 300.dp))
        assertEquals(300, provider(true).measure(block))
    }

    @Test fun splitContinuationKeepsItsActualSourcePosition() = runTest(ChapterTextLayout(measurer)) {
        val source = (1..90).joinToString("\n") { "word$it" }
        val block = wrapped(90, source)
        val (first, rest) = requireNotNull(provider().split(block, 160))
        val tail = rest.first() as ParagraphBlock
        assertEquals(73 + first.paragraphsToWrap.single().content.length, first.paragraphsToWrap.single().endCharOffsetInSource)
        assertEquals(source.substring(tail.startCharOffsetInSource - 73), tail.content.text)
    }

    @Test fun imageFillingPageDoesNotTrapTextBeyondThePage() = runTest(ChapterTextLayout(measurer)) {
        val block = wrapped(240)
        val pages = paginate(listOf(block), 60, provider(), density)
        assertEquals(2, pages.size)
        assertTrue((pages.first().content.single() as WrappingContentBlock).paragraphsToWrap.isEmpty())
        assertEquals("After the picture", (pages.last().content.single() as ParagraphBlock).content.text)
    }

    @Test fun twoWidthsNeedOnlyTwoSuffixLayouts() {
        val block = wrapped(100, (0..99).joinToString("\n") { "line $it" })
        val source = FloatWrapText(block.paragraphsToWrap)
        val flow = FloatWrapFlow(source, 240, 100, 60)
        val widths = mutableListOf<Int>()
        val painted = mutableListOf<String>()
        flow.layout(
            source.text, style, density, Float.POSITIVE_INFINITY,
            shape = { text, font, limits ->
                widths.add(limits.maxWidth)
                measurer.measure(text, style = font, constraints = limits)
            },
            place = { start, end, _, _, _, _ -> painted.add(source.text.text.substring(start, end)) },
        )
        assertEquals(listOf(140, 240), widths)
        assertEquals(source.text.text.lines(), painted)
    }

    @Test fun paintAndMeasureAgreeAndTapsResolveTheRightParagraph() = runTest(ChapterTextLayout(measurer)) {
        val first = ParagraphBlock(AnnotatedString("Same"), blockIndex = 5)
        val block = wrapped(240).copy(paragraphsToWrap = listOf(first, first.copy(blockIndex = 7)))
        val source = FloatWrapText(block.paragraphsToWrap)
        val flow = FloatWrapFlow(source, 240, 240, 60)
        val lines = flow.paintLines(measurer, source.text, AnnotatedString(""), style, density, floatLeft = true)
        assertEquals(provider().measure(block), flow.measuredHeight)
        assertEquals(listOf(5, 7), lines.map { it.blockIndex })
        assertEquals(listOf(0, 6), lines.map { it.textStartOffset })
        assertEquals(listOf(0, 0), lines.map { it.startInParagraph })
        assertEquals(60f, lines.first().top)
        assertTrue("Last line extends beyond the reserved block: " + lines.map { it.offset.y to it.layout.size.height } + " expected " + flow.measuredHeight,
            lines.last().bottom <= flow.measuredHeight + 1)
        assertEquals(null, lines.lineAt(Offset.Zero))
        assertEquals(7, lines.lineAt(Offset(0f, lines.last().top + 1f))?.blockIndex)
    }

    @Test fun splitMovesAnEntireRubyToTheContinuation() {
        val paragraph = ParagraphBlock(
            AnnotatedString("Start Tokyo"), blockIndex = 1,
            rubies = listOf(RubyAnnotation(6, 11, "reading")),
        )
        val block = wrapped(90).copy(paragraphsToWrap = listOf(paragraph))
        val flow = FloatWrapFlow(FloatWrapText(block.paragraphsToWrap), 240, 90, 60)
        flow.fittedEnd = 8
        val (before, after) = requireNotNull(flow.split(block))
        assertTrue(before.paragraphsToWrap.single().rubies.isEmpty())
        val tail = after.single() as ParagraphBlock
        assertEquals("Tokyo", tail.content.text)
        assertEquals(RubyAnnotation(0, 5, "reading"), tail.rubies.single())
    }
}
