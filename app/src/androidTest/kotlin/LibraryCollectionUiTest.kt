package io.github.fpqc.doxa

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.TagEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LibraryCollectionUiTest {
    @get:Rule val compose = createComposeRule()
    private val focus = TagEntity("focus", "Focus", null, 1L)
    private val books = listOf(
        RecentFileItem("alpha", null, FileType.EPUB, "Alpha Orchard", 1L, author = "Zara", tags = listOf(focus)),
        RecentFileItem("beta", null, FileType.PDF, "Beta Manual", 3L),
        RecentFileItem("gamma", null, FileType.EPUB, "Gamma Field Notes", 2L, tags = listOf(focus)),
    )
    private var selected: String? = null

    private fun show() {
        compose.setContent {
            var query by remember { mutableStateOf("") }
            var options by remember { mutableStateOf(CollectionOptions()) }
            val state = ReaderScreenState(rawLibraryFiles = books, libraryState = LibraryState(sortOrder = options.sort))
            val searched = visibleLibraryBooks(state, query)
            MaterialTheme {
                Column {
                    UnifiedLibraryTopBar(
                        section = UnifiedLibrarySection.LIBRARY, selectedShelf = null, onBackFromShelf = {},
                        uiState = state, onAccountClick = {}, searchQuery = query, onSearchQueryChange = { query = it },
                    )
                    LibraryCollection(
                        modifier = Modifier.weight(1f),
                        books = searched.filter(options::matches),
                        scroll = rememberCollectionScroll(),
                        filter = UnifiedLibraryFilter.ALL, query = query, sortOrder = options.sort,
                        advancedFilterCount = 0, layout = options.layout, selectedBookIds = emptySet(),
                        pinnedBookIds = emptySet(), downloadingBookIds = emptySet(), usePdfFileNameAsDisplayName = false,
                        onFilterChange = {}, onControlsClick = {}, onAdvancedFiltersClick = {}, onLayoutChange = {},
                        onBookClick = {}, onBookLongClick = { selected = it.bookId },
                        widthSizeClass = WindowWidthSizeClass.Compact,
                        filterStrip = {
                            LibraryFilterStrip(options, books, searched, emptyList(), mapOf(focus.id to focus.name)) {
                                options = it
                            }
                        },
                    )
                }
            }
        }
    }

    private fun apply(group: String, choice: String, count: Int) {
        val chip = hasTestTag("Filter$group")
        compose.onNodeWithTag("LibraryFilters").performScrollToNode(chip)
        compose.onNode(chip).performClick()
        compose.onNodeWithTag("FilterOptions").performScrollToNode(hasText(choice))
        compose.onNode(hasText(choice) and hasAnyAncestor(hasTestTag("FilterOptions"))).performClick()
        compose.onNodeWithText("Apply ($count)").performClick()
    }

    @Test fun searchByTitleAndAuthorThenClear() {
        show()
        val field = compose.onNode(hasSetTextAction())
        field.performTextInput("Gamma")
        compose.onNodeWithText("Gamma Field Notes").assertIsDisplayed()
        compose.onNodeWithText("Beta Manual").assertDoesNotExist()
        field.performTextReplacement("Zara")
        compose.onNodeWithText("Alpha Orchard").assertIsDisplayed()
        compose.onNodeWithText("Gamma Field Notes").assertDoesNotExist()
        compose.onNodeWithContentDescription("Clear query").performClick()
        compose.onNodeWithText("Beta Manual").assertIsDisplayed()
        compose.onNodeWithText("Gamma Field Notes").assertIsDisplayed()
    }

    @Test fun tagFilterShowsBothTaggedBooks() {
        show()
        apply("TAG", "Focus (2)", 2)
        compose.onNodeWithText("Alpha Orchard").assertIsDisplayed()
        compose.onNodeWithText("Gamma Field Notes").assertIsDisplayed()
        compose.onNodeWithText("Beta Manual").assertDoesNotExist()
    }

    @Test fun clearFormatRestoresExcludedBooks() {
        show()
        apply("FORMAT", "EPUB", 2)
        compose.onNodeWithText("Beta Manual").assertDoesNotExist()
        compose.onNodeWithTag("LibraryFilters").performScrollToNode(hasText("Clear all"))
        compose.onNodeWithText("Clear all").performClick()
        compose.onNodeWithText("Beta Manual").assertIsDisplayed()
    }

    @Test fun sortChangesRowOrderAndLongPressStillTargetsTheBook() {
        show()
        fun top(title: String) = compose.onNodeWithText(title).fetchSemanticsNode().boundsInRoot.top
        assertTrue(top("Beta Manual") < top("Alpha Orchard"))
        apply("SORT", "Title A-Z", 3)
        assertTrue(top("Alpha Orchard") < top("Beta Manual"))
        compose.onNodeWithText("Alpha Orchard").performTouchInput { longClick() }
        compose.runOnIdle { assertEquals("alpha", selected) }
    }
}
