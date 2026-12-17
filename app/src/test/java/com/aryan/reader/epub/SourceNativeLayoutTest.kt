package com.aryan.reader.epub

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.aryan.reader.paginatedreader.*
import com.aryan.reader.paginatedreader.data.BookProcessingInput
import com.aryan.reader.paginatedreader.data.SourceArtifacts
import com.aryan.reader.paginatedreader.data.projectSourcePages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.rules.TemporaryFolder
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SourceNativeLayoutTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun originalFileWithMultipleAnchorsKeepsAllPageAndSentenceBoundaries() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            runTest {
                val density = Density(1f)
                val style = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, color = Color.Black)
                val bounds = Constraints(maxWidth = 400, maxHeight = 480)
                val resolver = createFontFamilyResolver(RuntimeEnvironment.getApplication() as Context)
                fun provider() = SuspendingAndroidBlockMeasurementProvider(
                    TextMeasurer(resolver, density, LayoutDirection.Ltr), bounds, style, density, 1f
                )
                val file = SourceDocument(0, "a.xhtml", "Opening")
                val spine = SourceSpine(listOf(file), listOf(0, 300, 600).map {
                    EpubTocEntry("Section $it", file.path, "p$it", 0)
                })
                val directory = temp.newFolder()
                val html = buildString {
                    append("<html><body>")
                    repeat(720) {
                        append("<p id='p$it'>A boat marked <q>Number $it</q> entered the harbor. ")
                        append("The light on the pier was still visible from the river.</p>")
                    }
                    append("</body></html>")
                }
                File(directory, file.path).writeText(html)
                val input = BookProcessingInput(emptyList(), UserAgentStylesheet.default, emptyMap(),
                    16f, 1f, 400, 480, bookLanguage = "en", sourceSpine = spine)
                val store = SourceArtifacts(temp.newFolder(), "fixture", input)
                val key = requireNotNull(store.prepare(spine, directory, 1) { true })
                val indexed = requireNotNull(store.load(0, requireNotNull(store.addresses(key)).single()))
                val ua = CssParser.parse(UserAgentStylesheet.default, null, 16f, 1f, bounds, false)
                val blocks = androidHtmlToSemanticBlocks(html, ua.rules, style, file.path, directory.path,
                    density, emptyMap(), bounds, bookLanguage = "en", media = SourceMedia())
                val styler = SharedContentStyler(style, emptyMap(), density, false, Color.White, Color.Black,
                    applyThemeToSvg = { it }, embedImagesInSvg = { it })
                val baseline = paginate(styler.style(blocks), bounds.maxHeight, provider(), density)
                assertTrue(baseline.size > 1)
                val reference = requireNotNull(projectSourcePages(indexed, baseline))
                for ((workers, budget) in listOf(1 to 1024, 2 to 4096, 4 to 16384)) {
                    val logical = indexSource(0, "en", indexed.logical.text, budget, workers)
                    assertEquals(indexed.logical.sentences, logical.sentences)
                    val parsed = androidHtmlToSemanticBlocks(html, ua.rules, style, file.path, directory.path,
                        density, emptyMap(), bounds, bookLanguage = "en", media = SourceMedia(),
                        work = HtmlWork(budget, workers))
                    assertEquals(blocks, parsed)
                    val styled = styler.styleSource(parsed, budget, workers)
                    val pages = paginateSourceBlocks(styled, budget, bounds.maxHeight, provider(), density)
                    assertEquals(baseline, pages)
                    assertEquals(reference, projectSourcePages(indexed, pages))
                }
                val book = requireNotNull(store.complete(spine, directory, { true }) { _, _ -> baseline })
                val targets = book.toc.rows.map { requireNotNull(book.pageAt(it.start)) }
                assertEquals(3, targets.distinct().size)
                assertEquals(targets.sorted(), targets)
            }
        } finally {
            Dispatchers.resetMain()
        }
    }
}
