package io.github.fpqc.doxa

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import io.github.fpqc.doxa.data.RecentFileItem
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

class CloudLibraryPreviewTest {
    @get:Rule val compose = createComposeRule()
    private val book = RecentFileItem("preview-one", null, FileType.EPUB, "First", 1L)
    private val remote = book.copy(bookId = "remote", isAvailable = false)

    @Test fun largeRtlSetupWrapsBothFieldsAndKeepsBothLoginMethodsReachable() {
        var useKey by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f, 2f),
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                MaterialTheme {
                    Column(Modifier.width(264.dp)) {
                        CloudHostFields("library.example", {}, "65535", {})
                        CloudLoginMethods(useKey, enabled = true) { useKey = it }
                    }
                }
            }
        }
        val host = compose.onNodeWithText("library.example").assertIsDisplayed().getUnclippedBoundsInRoot()
        val port = compose.onNodeWithText("65535").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(port.top >= host.bottom)
        val password = compose.onNodeWithText(cloudText(R.string.cl_setup_password))
        val keyFile = compose.onNodeWithText(cloudText(R.string.cl_setup_key_file))
        assertTrue(keyFile.getUnclippedBoundsInRoot().top >= password.getUnclippedBoundsInRoot().bottom)
        keyFile.assertIsDisplayed().performClick()
        compose.runOnIdle { assertTrue(useKey) }
        password.assertIsDisplayed().performClick()
        compose.runOnIdle { assertFalse(useKey) }
    }

    @Test fun reconnectKeepsCloudActionsInPlace() {
        var busy by mutableStateOf(false)
        val label = "Scan invitation"
        compose.setContent {
            MaterialTheme {
                Column {
                    CloudPageBody(busy, refreshEnabled = true, refreshing = false, onRefresh = {}) {
                        CloudRow(label, enabled = !busy, onClick = {})
                    }
                }
            }
        }
        val row = compose.onNodeWithText(label)
        val bar = compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate), useUnmergedTree = true)
        val initial = row.assertIsEnabled().getUnclippedBoundsInRoot()
        bar.assertDoesNotExist()
        compose.runOnIdle { busy = true }
        bar.assertIsDisplayed()
        assertEquals(initial, row.assertIsNotEnabled().getUnclippedBoundsInRoot())
        compose.runOnIdle { busy = false }
        bar.assertDoesNotExist()
        assertEquals(initial, row.assertIsEnabled().getUnclippedBoundsInRoot())
    }

    @Test fun refreshKeepsOnlyPreviouslyVisibleIcons() {
        val live = mutableStateOf(false)
        val checking = mutableStateOf(true)
        val catalog = mutableStateOf(SftpCatalog(libraryId = "one"))
        val book = mutableStateOf("first")
        val icons = listOf(LibraryTransfer.UPLOAD, LibraryTransfer.DOWNLOADED)
        compose.setContent {
            MaterialTheme {
                Row {
                    for (icon in icons) {
                        if (rememberRetainedTransferIcon(book.value, catalog.value, icon, live.value, checking.value)) {
                            StaticTransferIcon(icon, Modifier.testTag(icon.name), Modifier, null)
                        }
                    }
                }
            }
        }
        fun expectHeld(held: Boolean) {
            for (icon in icons) {
                val node = compose.onNodeWithTag(icon.name)
                if (held) node.assertIsDisplayed().assertHasNoClickAction()
                else node.assertDoesNotExist()
            }
            compose.onNodeWithContentDescription("Downloaded").assertDoesNotExist()
        }
        fun recheck() {
            compose.runOnIdle { live.value = true }
            compose.runOnIdle { live.value = false }
            expectHeld(true)
        }
        expectHeld(false) // A saved catalog on cold start grants no checkmark.
        recheck()
        compose.runOnIdle { checking.value = false }
        expectHeld(false)
        compose.runOnIdle { checking.value = true }
        expectHeld(false)
        recheck()
        compose.runOnIdle { book.value = "second" }
        expectHeld(false)
        recheck()
        compose.runOnIdle { catalog.value = SftpCatalog(libraryId = "two") }
        expectHeld(false)
        recheck()
        compose.runOnIdle { catalog.value = catalog.value.copy(destination = SftpDestination(host = "other")) }
        expectHeld(false)
    }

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
            compose.onNodeWithTag("Transfer_preview-one").assertIsDisplayed().performTouchInput { click() }
            compose.onNodeWithText("Cloud Library is under construction").assertIsDisplayed()
            compose.onNodeWithText("OK").performClick()
            compose.runOnIdle { assertEquals(0, opened + selected) }
        }
    }

    @Test fun onlyVerifiedCopiesGetAPassiveCheck() {
        var requests = 0
        compose.setContent {
            MaterialTheme {
                Column {
                    // An ordinary local book has no actionable upload or check while offline.
                    LibraryTransferControl(book.copy(bookId = "offline"), false, onRequest = { requests++ })
                    LibraryTransferControl(book, false, onRequest = { requests++ })
                    LibraryTransferControl(remote, false, onRequest = { requests++ })
                    LibraryTransferControl(book, false, Modifier.testTag("passive"), LibraryTransfer.DOWNLOADED)
                }
            }
        }
        compose.onNodeWithTag("Transfer_offline").assertDoesNotExist()
        compose.onNodeWithContentDescription("Upload to cloud, First").performClick()
        compose.onNodeWithContentDescription("Download, First").performClick()
        compose.onNodeWithTag("passive").assertHasNoClickAction()
        compose.onNodeWithContentDescription("Downloaded").assertExists()
        compose.runOnIdle { assertEquals(2, requests) }
        assertEquals(listOf("Upload to cloud (1)", "Download (1)", "Remove downloads (2)"),
            transferShortcuts(listOf(book.libraryTransfer(), remote.libraryTransfer(),
                LibraryTransfer.DOWNLOADED, LibraryTransfer.DOWNLOADED)) {}.map { it.title })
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
        compose.onNodeWithText("Permanently delete").assertIsNotEnabled()
        compose.onNode(isToggleable()).assertIsOff().performClick()
        compose.onNodeWithText("Permanently delete").performClick()
        compose.runOnIdle { assertEquals(1, calls) }
    }

    @Test fun storageStaysOnAll() {
        compose.setContent { MaterialTheme { StoragePreview() } }
        compose.onNodeWithText("Downloaded").performClick()
        compose.onNodeWithText("OK").performClick()
        compose.onNodeWithText("All").assertIsSelected()
        compose.onNodeWithText("Downloaded").assertIsNotSelected()
    }
}
