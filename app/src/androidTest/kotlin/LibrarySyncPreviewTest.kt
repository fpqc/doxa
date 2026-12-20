package io.github.fpqc.doxa

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import io.github.fpqc.doxa.data.RecentFileItem
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

class LibrarySyncPreviewTest {
    @get:Rule val compose = createComposeRule()
    private val book = RecentFileItem("one", null, FileType.EPUB, "First", 1L)
    private val remote = book.copy(bookId = "remote", isAvailable = false)

    @Test fun actionsAreSeparateFromOpeningAndSelecting() {
        var opened = 0
        var selected = 0
        var compact by mutableStateOf(true)
        compose.setContent {
            MaterialTheme {
                LibraryListItem(
                    item = book, isSelected = false, isPinned = false, onItemClick = { opened++ },
                    onItemLongClick = { selected++ }, isDownloading = false,
                    usePdfFileNameAsDisplayName = false, compact = compact,
                )
            }
        }
        for (small in listOf(true, false)) {
            compose.runOnIdle { compact = small }
            compose.onNodeWithTag("Transfer_one").assertIsDisplayed().performTouchInput { click() }
            compose.onNodeWithText("Sync is under construction").assertIsDisplayed()
            compose.onNodeWithText("OK").performClick()
            compose.runOnIdle { assertEquals(0, opened + selected) }
        }
    }

    @Test fun onlyVerifiedCopiesGetAPassiveCheck() {
        var requests = 0
        compose.setContent {
            MaterialTheme {
                Column {
                    LibraryTransferControl(book, false, onRequest = { requests++ })
                    LibraryTransferControl(remote, false, onRequest = { requests++ })
                    LibraryTransferControl(book, false, Modifier.testTag("passive"), LibraryTransfer.SYNCED)
                }
            }
        }
        compose.onNodeWithContentDescription("Sync to remote, First").performClick()
        compose.onNodeWithContentDescription("Download to this device, First").performClick()
        compose.onNodeWithTag("passive").assertHasNoClickAction()
        compose.onNodeWithContentDescription("File synced and available offline").assertExists()
        compose.runOnIdle { assertEquals(2, requests) }
        assertEquals(listOf("Sync to remote (1)", "Download (1)", "Remove downloads (2)"),
            transferShortcuts(listOf(book.libraryTransfer(), remote.libraryTransfer(),
                LibraryTransfer.SYNCED, LibraryTransfer.SYNCED)) {}.map { it.title })
    }

    @Test fun remoteAndMixedDeletionNeverInvokeTheLocalCallback() {
        var calls = 0
        var selection by mutableStateOf(listOf(book, remote))
        compose.setContent {
            MaterialTheme { LibraryDeletionWarning(selection, false, {}, { calls++ }) }
        }
        for (books in listOf(listOf(book, remote), listOf(remote))) {
            compose.runOnIdle { selection = books }
            compose.onNodeWithText("Permanently delete").performClick()
            compose.onNodeWithText("OK").performClick()
            compose.onNodeWithText("Retry").performClick()
            compose.onNodeWithText("OK").performClick()
            compose.runOnIdle { assertEquals(0, calls) }
        }
        compose.runOnIdle { selection = listOf(book) }
        compose.onNodeWithText("Permanently delete").performClick()
        compose.runOnIdle { assertEquals(1, calls) }
    }

    @Test fun storageStaysOnAll() {
        compose.setContent { MaterialTheme { StoragePreview() } }
        compose.onNodeWithText("Online-downloaded").performClick()
        compose.onNodeWithText("OK").performClick()
        compose.onNodeWithText("All").assertIsSelected()
        compose.onNodeWithText("Online-downloaded").assertIsNotSelected()
    }
}
