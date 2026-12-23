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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier

class CloudLibraryDemoTest {
    @get:Rule val compose = createComposeRule()
    private val book = RecentFileItem("demo", null, FileType.EPUB, "Sample", 0L)

    @Test fun playbackDoesNotCallTheNormalActionAndResetCancelsPendingSuccess() {
        lateinit var demo: CloudLibraryDemo
        var calls = 0
        compose.setContent {
            val scope = rememberCoroutineScope()
            demo = remember { CloudLibraryDemo(scope) }
            CompositionLocalProvider(LocalCloudLibraryDemo provides demo) {
                MaterialTheme {
                    Column(Modifier.fillMaxWidth()) {
                        DemoAnimationSettings(demo)
                        LibraryTransferControl(book, false, onRequest = { calls++ })
                    }
                }
            }
        }
        compose.onNodeWithText("Demo transfer animations").performClick()
        compose.mainClock.autoAdvance = false
        try {
            compose.onNodeWithTag("Transfer_demo").performClick()
            compose.mainClock.advanceTimeBy(800)
            compose.onNodeWithTag("DemoRing_demo").assertIsDisplayed()
            compose.onNodeWithTag("Transfer_demo").performClick()
            compose.mainClock.advanceTimeBy(1700)
            compose.onNodeWithContentDescription("Demo: downloaded, Sample").assertIsDisplayed()
            compose.runOnIdle { demo.play(book.bookId, LibraryTransfer.DOWNLOADED, false) }
            compose.mainClock.advanceTimeBy(50)
            compose.onNodeWithContentDescription("Download, Sample").performClick()
            compose.mainClock.advanceTimeBy(2500)
            compose.onNodeWithContentDescription("Demo: downloaded, Sample").assertIsDisplayed()
            compose.onNodeWithText("Reset demo").performClick()
            compose.mainClock.advanceTimeBy(50)
            compose.onNodeWithContentDescription("Upload to cloud, Sample").performClick()
            compose.mainClock.advanceTimeBy(500)
            compose.onNodeWithText("Demo transfer animations").performClick()
            compose.mainClock.advanceTimeBy(3000)
            compose.onNodeWithContentDescription("Upload to cloud, Sample").assertIsDisplayed()
            compose.runOnIdle {
                assertEquals(0, calls)
                assertFalse(demo.enabled)
                assertEquals(LibraryTransfer.UPLOAD, demo.state(book.bookId, LibraryTransfer.UPLOAD))
            }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test fun selectionActionsAffectOnlyTheirOwnSimulatedGroup() {
        lateinit var demo: CloudLibraryDemo
        val online = book.copy(bookId = "second", isAvailable = false)
        compose.setContent {
            val scope = rememberCoroutineScope()
            demo = remember { CloudLibraryDemo(scope).apply { enable(true) } }
            CompositionLocalProvider(LocalCloudLibraryDemo provides demo) {
                MaterialTheme {
                    LibrarySelectionSheet(
                        listOf(book, online), emptyList(), emptyMap(), { _, _ -> }, {}, {}, {}, {}, {},
                        null, null, null, null, false, { error("Unexpected deletion") },
                    )
                }
            }
        }
        compose.onNodeWithText("Upload to cloud (1)").performClick()
        compose.mainClock.advanceTimeBy(2700)
        compose.onNodeWithText("Remove download (1)").performClick()
        compose.onNodeWithText("Download").assertExists()
        compose.runOnIdle {
            assertEquals(LibraryTransfer.DOWNLOAD, demo.state(book.bookId, book.libraryTransfer()))
            assertNull(demo.progress(online.bookId))
        }
    }

    @Test fun oneLogoTapOpensAccountAndTenRevealTheAgent() {
        var accounts = 0
        lateinit var demo: CloudLibraryDemo
        compose.setContent {
            val scope = rememberCoroutineScope()
            demo = remember { CloudLibraryDemo(scope) }
            CompositionLocalProvider(LocalCloudLibraryDemo provides demo) {
                MaterialTheme {
                    UnifiedLibraryTopBar(
                        section = UnifiedLibrarySection.HOME, selectedShelf = null,
                        onBackFromShelf = {}, uiState = ReaderScreenState(),
                        onAccountClick = { accounts++ }, searchQuery = null, onSearchQueryChange = {},
                    )
                }
            }
        }
        val logo = compose.onNodeWithTag("UnifiedLibraryProfile")
        compose.mainClock.autoAdvance = false
        try {
            logo.performClick()
            compose.mainClock.advanceTimeBy(600)
            compose.runOnIdle { assertEquals(1, accounts) }
            repeat(9) {
                logo.performClick()
                compose.mainClock.advanceTimeBy(130)
            }
            compose.onNodeWithText("Agent δ").assertDoesNotExist()
            logo.performClick()
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.onNodeWithText("Agent δ").assertIsDisplayed()
        val experiment = compose.onNodeWithText("Compose Content")
        experiment.assertExists()
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            val before = io.github.fpqc.doxa.epubreader.ReaderExperiments.composeContent
            experiment.performClick()
            try {
                compose.runOnIdle {
                    assertEquals(!before, io.github.fpqc.doxa.epubreader.ReaderExperiments.composeContent)
                    assertTrue(!demo.enabled)
                }
            } finally {
                experiment.performClick()
            }
        }
        compose.onNodeWithText("Demo transfer animations").performClick()
        compose.onNodeWithText("OK").performClick()
        compose.runOnIdle {
            assertTrue(demo.enabled)
            assertEquals(1, accounts)
        }
    }
}
