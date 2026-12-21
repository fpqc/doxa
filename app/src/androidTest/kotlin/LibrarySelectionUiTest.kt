package io.github.fpqc.doxa

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import io.github.fpqc.doxa.data.RecentFileItem
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class LibrarySelectionUiTest {
    @get:Rule val compose = createComposeRule()
    private val one = RecentFileItem("a", null, FileType.EPUB, "First", 1)
    private val two = one.copy(bookId = "b", progressPercentage = 100f)
    private var selected by mutableStateOf(listOf(one, two))
    private var finished = emptyList<RecentFileItem>()
    private var delete = false

    private fun show() {
        compose.setContent {
            MaterialTheme {
                LibrarySelectionSheet(
                    selected, emptyList(), emptyMap(), { items, _ -> finished = items },
                    {}, {}, {}, {}, {}, null, null, null, null, false, { delete = true }, onCreateShelf = {},
                )
            }
        }
    }

    @Test fun mixedTargetsAndHorizontalScrollingNeverExposeDelete() {
        show()
        compose.onNodeWithText("New shelf").assertIsDisplayed()
        compose.onNodeWithText("Mark as finished (1)").performClick()
        compose.runOnIdle { assertEquals(listOf(one), finished) }
        compose.onNodeWithTag("LibraryShortcuts").performScrollToNode(hasText("Mark not finished (1)"))
        compose.onNodeWithText("Mark not finished (1)").performClick()
        compose.runOnIdle { assertEquals(listOf(two), finished) }
        compose.onNodeWithTag("LibraryShortcuts").performTouchInput { swipeLeft() }
        compose.onNodeWithText("Permanently delete").assertDoesNotExist()
        compose.onNodeWithContentDescription("Expand actions").performSemanticsAction(SemanticsActions.Expand)
        compose.onNodeWithText("Permanently delete")
            .apply { if (!isDisplayed()) performScrollTo() }.assertIsDisplayed()
        compose.runOnIdle { selected = listOf(one) }
        compose.onNodeWithText("Permanently delete").assertDoesNotExist()
        compose.runOnIdle { assertFalse(delete) }
    }

    @Test fun cancellingTheWarningPreservesTheSelection() {
        var dismissed = false
        compose.setContent {
            MaterialTheme { LibraryDeletionWarning(selected, true, { dismissed = true }, { delete = true }) }
        }
        compose.onNodeWithText("all bookmarks and annotations", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle {
            assertTrue(dismissed)
            assertFalse(delete)
            assertEquals(listOf(one, two), selected)
        }
    }

    @Test fun swipeAndHandleResetDestructiveActions() {
        selected = listOf(one)
        show()
        val sheet = compose.onNodeWithTag("LibrarySelectionSheet")
        val initial = sheet.getUnclippedBoundsInRoot().let { it.bottom - it.top }
        compose.onNodeWithTag("SelectionHandle").assertHasNoClickAction().performTouchInput { click() }
        sheet.assertHeightIsEqualTo(initial)
        compose.onNodeWithTag("LibraryShortcuts").performTouchInput { swipeUp() }
        val deleteRow = compose.onNodeWithText("Permanently delete")
            .apply { if (!isDisplayed()) performScrollTo() }.assertIsDisplayed()
        compose.onNodeWithText("First").assertDoesNotExist()
        val bounds = sheet.getUnclippedBoundsInRoot()
        assertTrue(bounds.bottom - bounds.top >= initial)
        assertTrue(bounds.bottom - deleteRow.getUnclippedBoundsInRoot().bottom < 112.dp)
        compose.onNodeWithContentDescription("Collapse actions").performTouchInput { click() }
        deleteRow.assertIsDisplayed()
        compose.onNodeWithContentDescription("Collapse actions").performSemanticsAction(SemanticsActions.Collapse)
        sheet.assertHeightIsEqualTo(initial)
        compose.onNodeWithText("Permanently delete").assertDoesNotExist()
    }
}
