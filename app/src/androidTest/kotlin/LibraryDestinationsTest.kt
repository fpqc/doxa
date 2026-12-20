package io.github.fpqc.doxa

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.shared.ReaderLocator
import io.github.fpqc.doxa.shared.search.SharedGlobalSearchBookResult
import io.github.fpqc.doxa.shared.search.SharedGlobalSearchHit
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryDestinationsTest {
    @get:Rule val compose = createComposeRule()

    private val books = (1..40).map { id ->
        RecentFileItem(
            bookId = "b$id", uriString = null, type = FileType.EPUB,
            displayName = "Book $id", title = "Book $id",
            timestamp = (100 - id).toLong(), progressPercentage = 25f,
        )
    }

    @Test fun homeHasOneTapResumeAndCollectionLinkEvenWithoutHistory() {
        val history = mutableStateOf(books)
        var opened = ""
        compose.setContent {
            MaterialTheme {
                ReadingHome(
                    uiState = ReaderScreenState(recentFiles = history.value),
                    state = rememberLazyListState(),
                    onLibrary = { opened = "library" },
                    onBookClick = { opened = it.bookId },
                    onBookLongClick = {},
                )
            }
        }
        compose.onNodeWithText("Book 1", useUnmergedTree = false).performClick()
        compose.runOnIdle {
            assertEquals("b1", opened)
            history.value = emptyList()
        }
        compose.onNodeWithText("Book 1").assertDoesNotExist()
        compose.onNodeWithTag("HomeOpenLibrary").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("library", opened) }
    }

    private val layout = mutableStateOf(LibraryLayout.SMALL_ROWS)
    private lateinit var scroll: CollectionScroll

    private fun showLibrary(
        items: List<RecentFileItem> = books,
        hit: SharedGlobalSearchHit? = null,
        open: (SharedGlobalSearchHit) -> Unit = {},
        clear: () -> Unit = {},
    ) {
        compose.setContent {
            MaterialTheme {
                scroll = rememberCollectionScroll()
                LibraryCollection(
                    modifier = Modifier, books = items, scroll = scroll,
                    filter = UnifiedLibraryFilter.ALL, query = if (hit == null) "" else "orchard",
                    sortOrder = SortOrder.RECENT, advancedFilterCount = 1, layout = layout.value,
                    selectedBookIds = emptySet(), pinnedBookIds = emptySet(), downloadingBookIds = emptySet(),
                    usePdfFileNameAsDisplayName = false, onFilterChange = {}, onControlsClick = {},
                    onAdvancedFiltersClick = {}, onLayoutChange = { layout.value = it },
                    onBookClick = {}, onBookLongClick = {}, widthSizeClass = WindowWidthSizeClass.Compact,
                    searchInsideFiles = hit != null,
                    contentSearchResults = listOfNotNull(hit?.let { SharedGlobalSearchBookResult(it.bookId, 1.0, 1, listOf(it)) }),
                    onContentHitClick = { _, target, _ -> open(target) },
                    clearFiltersLabel = "Clear test filters", onClearFilters = clear,
                )
            }
        }
    }

    @Test fun layoutChangesKeepTheLeadingBookVisible() {
        showLibrary()
        compose.onNodeWithTag("UnifiedLibraryHomeSectionTitle").assertDoesNotExist()
        compose.runOnIdle { scroll.rows.requestScrollToItem(12) }
        compose.onNodeWithTag("LibraryBookItem_b13").assertIsDisplayed()
        compose.runOnIdle {
            scroll.switchLayout(layout.value, LibraryLayout.GRID)
            layout.value = LibraryLayout.GRID
        }
        compose.onNodeWithTag("HomeRecentFileCard_b13").assertIsDisplayed()
        compose.runOnIdle {
            scroll.switchLayout(layout.value, LibraryLayout.LARGE_ROWS)
            layout.value = LibraryLayout.LARGE_ROWS
        }
        compose.onNodeWithTag("LibraryBookItem_b13").assertIsDisplayed()
    }

    @Test fun insideBookSearchKeepsThePassageTarget() {
        val hit = SharedGlobalSearchHit("b1", 3, ReaderLocator(chapterIndex = 2), "The orchard", score = 1.0)
        var opened: SharedGlobalSearchHit? = null
        showLibrary(books.take(1), hit, open = { opened = it })
        compose.onNodeWithText("The orchard", substring = true, useUnmergedTree = false).performClick()
        compose.runOnIdle { assertEquals(hit, opened) }
    }

    @Test fun emptyAdvancedFilterHasAResetAction() {
        var cleared = false
        showLibrary(emptyList(), clear = { cleared = true })
        compose.onNodeWithText("Clear test filters").performClick()
        compose.runOnIdle { assertEquals(true, cleared) }
    }
}
