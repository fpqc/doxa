package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.paginatedreader.BookmarkPageStarts
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.ReadingSpreads
import io.github.fpqc.doxa.shared.EpubAnnotationSerializer
import io.github.fpqc.doxa.shared.ui.SharedEpubBookmarkStrings
import io.github.fpqc.doxa.shared.ui.SharedEpubBookmarksList
import io.github.fpqc.doxa.shared.ui.toBookmarkRow
import java.io.File
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class BookmarkReflowTest {
    @get:Rule val ui = createComposeRule()

    // Exercise the drawer and layout index without importing a book into the device library.
    @Test fun bookmarkFollowsSourceThroughReflowRenameAndDeletion() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("bookmark-", ".json", context.cacheDir)
        val job = SupervisorJob()
        val writes = AnnotationWrites(CoroutineScope(job + Dispatchers.Main.immediate))
        val marks = AnnotationSession(AnnotationRecords(), writes) { _, after ->
            withContext(Dispatchers.IO) { file.writeText(EpubAnnotationSerializer.bookmarksToJson(after.bookmarks)) }
        }
        fun saved(): Set<Bookmark> = runBlocking {
            withContext(Dispatchers.Main) { writes.drain() }
            EpubAnnotationSerializer.parseBookmarksJson(file.readText())
        }
        val size = mutableStateOf(14)
        val passage = AnnotatedString("A long paragraph in the book. ".repeat(20) + "Here.")
        val point = Locator(0, 0, passage.length - 5)
        var target = -1
        lateinit var index: EpubBookmarkIndex
        try {
            ui.setContent {
                val measurer = rememberTextMeasurer()
                val layout = remember(size.value) {
                    measurer.measure(passage, TextStyle(fontSize = size.value.sp), constraints = Constraints(maxWidth = 720))
                }
                // Model a short page with eight lines. Android measures the two text sizes.
                val page = layout.getLineForOffset(point.charOffset) / 8
                index = remember(layout) {
                    EpubBookmarkIndex(marks, BookmarkPageStarts().apply { publish(intArrayOf(0)) }, ReadingSpreads())
                }
                LaunchedEffect(index) {
                    if (target < 0) {
                        marks.attach(null)
                        index.addVertical(point, EpubBookmarkPage(0, "Opening", page, 0, null, emptyList())) { null }
                    }
                    index.resolve({ error("Bookmark has a locator") }) { location ->
                        assertEquals(point, location)
                        layout.getLineForOffset(location.charOffset) / 8
                    }
                    target = page
                }
                SharedEpubBookmarksList(
                    bookmarks = index.bookmarks.toList(),
                    rowOf = { it.toBookmarkRow("Mark") { _, _ -> "" } },
                    strings = SharedEpubBookmarkStrings(
                        "Empty", "Mark", { _, _ -> "" }, "Options", "Rename", "Delete",
                        "Edit name", "Name", "Save", "Cancel", "Remove mark", "Remove this bookmark?",
                    ),
                    onNavigateToBookmark = {},
                    onRenameBookmark = index::rename,
                    onDeleteBookmark = index::delete,
                )
            }
            ui.onNodeWithContentDescription("Options").assertIsDisplayed()
            val original = saved().single()
            val previousPage = ui.runOnIdle { target }
            ui.runOnIdle { size.value = 26 }
            ui.runOnIdle {
                assertTrue(target > previousPage)
                assertNull(index.onSpread(previousPage, target + 1, false))
                assertEquals(original.cfi, index.onSpread(target, target + 1, false)?.cfi)
            }
            ui.onNodeWithContentDescription("Options").performClick()
            ui.onNodeWithText("Rename").performClick()
            ui.onNode(hasSetTextAction()).performTextReplacement("New name")
            ui.onNodeWithText("Save").performClick()
            ui.onNodeWithText("New name").assertIsDisplayed()
            val renamed = saved().single()
            assertEquals("New name", renamed.label)
            assertEquals(original.locator, renamed.locator)
            ui.runOnIdle { assertEquals("New name", index.onSpread(target, target + 1, false)?.label) }
            ui.onNodeWithContentDescription("Options").performClick()
            ui.onNodeWithText("Delete").performClick()
            ui.onNodeWithText("Remove mark").assertIsDisplayed()
            ui.onNodeWithText("Delete").performClick()
            ui.onNodeWithText("Empty").assertIsDisplayed()
            assertTrue(saved().isEmpty())
            assertEquals(EpubAnnotationSerializer.bookmarksToJson(emptySet()), file.readText())
            ui.runOnIdle { assertTrue(index.pages.isEmpty()) }
        } finally {
            runBlocking { job.cancelAndJoin() }
            check(file.delete() || !file.exists())
        }
    }
}
