package io.github.fpqc.doxa

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class UnifiedShelfMenuTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private var addedTo: String? = null

    private fun open(type: ShelfType, id: String) {
        val shelf = Shelf(id, "Test shelf", type, emptyList())
        compose.setContent {
            MaterialTheme {
                UnifiedShelvesSection(
                    styleBooks = emptyList(),
                    modifier = Modifier,
                    shelves = listOf(shelf),
                    selectedShelfId = id,
                    selectedBookIds = emptySet(),
                    downloadingBookIds = emptySet(),
                    usePdfFileNameAsDisplayName = false,
                    widthSizeClass = WindowWidthSizeClass.Compact,
                    sortOrder = SortOrder.RECENT,
                    useListView = true,
                    onListViewChange = {},
                    onShelfSelected = {},
                    onBreadcrumbNavigate = {},
                    onSortOrderChange = {},
                    onRenameShelf = {},
                    onDeleteShelf = {},
                    onAddBooks = { addedTo = it },
                    onBookClick = {},
                    onBookLongClick = {},
                )
            }
        }
        compose.onNodeWithTag("UnifiedShelfActions").performClick()
        compose.onNodeWithText(context.getString(R.string.style_apply_shelf)).assertIsDisplayed()
    }

    @Test fun manualShelfOpensItsOwnPicker() {
        open(ShelfType.MANUAL, "manual")
        compose.onNodeWithText(context.getString(R.string.menu_rename_shelf)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.menu_delete_shelf)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.fab_add_books)).performClick()
        compose.runOnIdle { assertEquals("manual", addedTo) }
    }

    private fun checkGenerated(type: ShelfType, id: String) {
        open(type, id)
        compose.onNodeWithText(context.getString(R.string.fab_add_books)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.menu_rename_shelf)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.menu_delete_shelf)).assertDoesNotExist()
    }

    @Test fun folderHasOnlyStyleAction() = checkGenerated(ShelfType.FOLDER, "folder")
    @Test fun seriesHasOnlyStyleAction() = checkGenerated(ShelfType.SERIES, "series")
    @Test fun smartShelfHasOnlyStyleAction() = checkGenerated(ShelfType.SMART, "smart")
    @Test fun unshelvedIsSyntheticDespiteManualType() = checkGenerated(ShelfType.MANUAL, "unshelved")
}
