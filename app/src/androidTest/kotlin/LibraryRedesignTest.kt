package io.github.fpqc.doxa

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import io.github.fpqc.doxa.data.RecentFileItem
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import androidx.compose.foundation.layout.*
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalTestApi::class)
class LibraryRedesignTest {
    @get:Rule val compose = createComposeRule()
    private val books = (1..30).map {
        RecentFileItem("b$it", null, FileType.EPUB, "A very long title for book $it", it.toLong(),
            author = if (it % 2 == 0) "An author" else null, isAvailable = it != 2, progressPercentage = it.toFloat())
    }

    @Test fun compactAndTabletPortraitAndLandscapeKeepTransfersIndependent() {
        var size by mutableStateOf(DpSize(360.dp, 740.dp))
        var layout by mutableStateOf(LibraryLayout.SMALL_ROWS)
        var opened = 0
        var selected = 0
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(size)) {
                DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(1.35f)) {
                    MaterialTheme {
                        Column(Modifier.fillMaxSize()) {
                            LibraryCollection(
                                modifier = Modifier.weight(1f), books = books, scroll = rememberCollectionScroll(),
                                filter = UnifiedLibraryFilter.ALL, query = "", sortOrder = SortOrder.RECENT,
                                advancedFilterCount = 0, layout = layout, selectedBookIds = emptySet(),
                                pinnedBookIds = emptySet(), downloadingBookIds = emptySet(),
                                usePdfFileNameAsDisplayName = false, onFilterChange = {}, onControlsClick = {},
                                onAdvancedFiltersClick = {}, onLayoutChange = { layout = it },
                                onBookClick = { opened++ }, onBookLongClick = { selected++ },
                                widthSizeClass = if (size.width >= 840.dp) WindowWidthSizeClass.Expanded
                                    else WindowWidthSizeClass.Compact,
                                filterStrip = {
                                    LibraryFilterStrip(CollectionOptions(layout = layout), books, books, emptyList(), emptyMap()) {}
                                },
                            )
                            LibraryNavigationContent(UnifiedLibrarySection.LIBRARY, null, {}, {}) {}
                        }
                    }
                }
            }
        }
        for (viewport in listOf(DpSize(360.dp, 740.dp), DpSize(860.dp, 1280.dp), DpSize(1280.dp, 860.dp))) {
            for (view in LibraryLayout.entries) {
                compose.runOnIdle { size = viewport; layout = view }
                compose.onNodeWithText("More").assertIsDisplayed()
                compose.onNodeWithTag("FilterALL").assertIsDisplayed()
                compose.onNodeWithTag("Transfer_b1").assertDoesNotExist()
                compose.onNodeWithTag("Transfer_b2").assertIsDisplayed().assertHasClickAction()
                    .performTouchInput { click() }
                compose.onNodeWithText("Cloud Library is under construction").assertIsDisplayed()
                compose.onNodeWithText("OK").performClick()
                compose.runOnIdle { assertEquals(0, opened + selected) }
            }
        }
    }

    @Test fun settingsRestoreAndPreviewDoesNotEnableUploads() {
        val restore = StateRestorationTester(compose)
        restore.setContent {
            MaterialTheme {
                var saved by rememberSaveable { mutableStateOf<String?>("HOME,TAGS,SHELVES,AUDIOBOOKS") }
                LibraryNavigationContent(UnifiedLibrarySection.LIBRARY, saved, {}, {}) { list ->
                    saved = list.joinToString(",") { it.name }
                }
            }
        }
        compose.onNodeWithText("More").assertIsSelected().performClick()
        compose.onNodeWithText("Library settings").performClick()
        compose.onNodeWithText("Cloud Library").performClick()
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Automatically upload new books").performScrollTo().performClick()
        compose.onNodeWithText("OK").performClick()
        compose.onNodeWithText("Review conflict").performScrollTo().performClick()
        compose.onNodeWithText("OK").performClick()
        compose.onNodeWithText("Retry blocked deletion").performScrollTo().performClick()
        compose.onNodeWithText("OK").performClick()
    }
}
