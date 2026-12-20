package io.github.fpqc.doxa

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.data.RecentFileItem
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryProgressLabelTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun continueReadingAndAllLibraryLayoutsAgreeOnFractionalProgress() {
        val item = RecentFileItem(
            bookId = "fractional",
            uriString = null,
            type = FileType.EPUB,
            displayName = "Example",
            timestamp = 1L,
            progressPercentage = 34.7f,
        )
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val complete = context.getString(R.string.progress_complete, 35)
        val layout = mutableStateOf<LibraryLayout?>(null)
        compose.setContent {
            MaterialTheme {
                when (layout.value) {
                    null -> UnifiedContinueReadingCard(item, onClick = {})
                    LibraryLayout.GRID -> RecentFileCard(
                        item, isSelected = false, onClick = {}, onLongClick = {}, isDownloading = false,
                    )
                    else -> LibraryListItem(
                        item, isSelected = false, onItemClick = {}, onItemLongClick = {},
                        isDownloading = false, compact = layout.value == LibraryLayout.SMALL_ROWS,
                    )
                }
            }
        }
        compose.onNodeWithText(complete).assertIsDisplayed()
        for (mode in LibraryLayout.entries) {
            compose.runOnIdle { layout.value = mode }
            val expected = if (mode == LibraryLayout.SMALL_ROWS) complete else "35%"
            compose.onNodeWithText(expected).assertIsDisplayed()
        }
    }
}
