package io.github.fpqc.doxa

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import io.github.fpqc.doxa.data.RecentFileItem
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class LibraryFiltersUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun draftCountsUseSearchAndBackDiscardsChanges() {
        val books = listOf("Ana", "Bo").map { RecentFileItem(it, null, FileType.EPUB, it, 1, author = it) }
        var applied by mutableStateOf(CollectionOptions())
        compose.setContent {
            MaterialTheme { LibraryFilterStrip(applied, books, books.take(1), emptyList(), emptyMap()) { applied = it } }
        }
        compose.onNodeWithTag("FilterALL").performClick()
        compose.onNode(hasText("Storage") and hasAnyAncestor(hasTestTag("FilterOptions"))).assertIsDisplayed()
        compose.onNodeWithText("Apply (1)").assertIsDisplayed()
        compose.onNodeWithTag("FilterOptions").performScrollToNode(hasText("Bo (1)"))
        compose.onNodeWithText("Bo (1)").performClick()
        compose.onNodeWithText("Apply (0)").assertIsDisplayed()
        androidx.test.espresso.Espresso.pressBack()
        compose.waitForIdle()
        assertTrue(applied.authors.isEmpty())
        compose.onNodeWithTag("LibraryFilters").performScrollToNode(hasTestTag("FilterAUTHOR"))
        compose.onNodeWithTag("FilterAUTHOR").performClick()
        compose.onNodeWithText("Ana (1)").performClick()
        compose.onNodeWithText("Apply (1)").performClick()
        compose.runOnIdle { assertEquals(setOf("Ana"), applied.authors) }
        compose.onNodeWithTag("LibraryFilters").performScrollToNode(hasText("Clear all"))
        compose.onNodeWithText("Clear all").performClick()
        compose.runOnIdle { assertEquals(CollectionOptions(), applied) }
    }
}
