package io.github.fpqc.doxa

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.fpqc.doxa.shared.BookItem
import io.github.fpqc.doxa.shared.FileType
import io.github.fpqc.doxa.shared.ui.SharedBookInfoDialog
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SharedBookInfoDialogTest {
    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun displaysAndroidBookInformationAndDismissesFromCloseAction() {
        var dismissed = false
        val book = BookItem(
            id = "book-id",
            path = "/Books/example.pdf",
            type = FileType.PDF,
            displayName = "example.pdf",
            timestamp = 1L,
            title = "Example book",
            author = "Example author",
        )

        composeTestRule.setContent {
            MaterialTheme {
                SharedBookInfoDialog(
                    book = book,
                    formattedAddedDate = "1 January 2026",
                    displayLocation = "/Books/example.pdf",
                    displayTitle = "Example book",
                    onDismiss = { dismissed = true },
                    onSave = {},
                    onRestore = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Book information").assertExists()
        composeTestRule.onNodeWithContentDescription("Close").performClick()

        composeTestRule.runOnIdle { assertThat(dismissed).isTrue() }
    }

    @Test
    fun cancelDiscardsDraftAndClearsTheHostCoverBeforeReopening() {
        val book = BookItem(
            id = "edit", path = "/Books/example.epub", type = FileType.EPUB,
            displayName = "example.epub", timestamp = 1L, title = "Original title",
        )
        var cancelled = 0
        composeTestRule.setContent {
            MaterialTheme {
                SharedBookInfoDialog(
                    book = book,
                    initiallyEditing = true,
                    displayTitle = "Editing example",
                    canEditEmbeddedMetadata = true,
                    onDismiss = { error("Cancel should return to book information") },
                    onSave = { error("Cancelled draft must not be saved") },
                    onCancelEdit = { cancelled++ },
                    onRestore = {},
                )
            }
        }
        composeTestRule.onNodeWithText("Original title").performTextReplacement("Discard me")
        composeTestRule.onNodeWithText("Cancel").performClick()
        composeTestRule.onNodeWithText("Edit").performClick()
        composeTestRule.onNodeWithText("Discard me").assertDoesNotExist()
        composeTestRule.onNodeWithText("Original title").assertExists()
        composeTestRule.runOnIdle { assertThat(cancelled).isEqualTo(1) }
    }
}
