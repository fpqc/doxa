package io.github.fpqc.doxa.paginatedreader

import android.content.Context
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PaginatorTableSplitTest {
    @Test
    fun shortSpeakerCellDoesNotBlockDialogueOrRepeatOnContinuationPages() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            runTest {
                val density = Density(1f)
                val provider = SuspendingAndroidBlockMeasurementProvider(
                    textMeasurer = TextMeasurer(
                        defaultFontFamilyResolver = createFontFamilyResolver(RuntimeEnvironment.getApplication() as Context),
                        defaultDensity = density,
                        defaultLayoutDirection = LayoutDirection.Ltr
                    ),
                    constraints = Constraints(maxWidth = 320),
                    textStyle = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
                    density = density,
                    imageSizeMultiplier = 1f
                )
                val speaker = TableCell(
                    content = listOf(ParagraphBlock(content = AnnotatedString("Jo"), blockIndex = 1)),
                    style = CssStyle(blockStyle = BlockStyle(width = 80.dp))
                )
                val dialogue = TableCell(content = (2..41).map {
                    ParagraphBlock(content = AnnotatedString("Line $it"), blockIndex = it)
                })
                val table = TableBlock(rows = listOf(listOf(speaker, dialogue)), blockIndex = 0)
                val pages = paginate(
                    blocks = listOf(table), pageHeight = 160, measurementProvider = provider, density = density
                )
                val parts = pages.flatMap { page -> page.content.filterIsInstance<TableBlock>() }
                assertTrue(parts.size >= 3)
                val rows = parts.map { it.rows.single() }
                assertTrue(rows.all { it.size == 2 && it.first().style == speaker.style })
                assertEquals(listOf(1), rows.flatMap { row -> row[0].content.map { it.blockIndex } })
                assertTrue(rows.drop(1).all { it[0].content.isEmpty() })
                assertEquals((2..41).toList(), rows.flatMap { row -> row[1].content.map { it.blockIndex } })
            }
        } finally {
            Dispatchers.resetMain()
        }
    }
}
