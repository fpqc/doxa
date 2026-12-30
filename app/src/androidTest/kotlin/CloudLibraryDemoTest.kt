package io.github.fpqc.doxa

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.epubreader.ReaderExperiments
import androidx.compose.ui.semantics.SemanticsActions
import io.github.fpqc.doxa.shared.ui.rememberReaderMotionPolicy
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier

class CloudLibraryDemoTest {
    @get:Rule val compose = createComposeRule()
    private val book = RecentFileItem("demo", null, FileType.EPUB, "Sample", 0L)

    @Test fun tuneScrubbingAndRestoreSessionDefaults() {
        val before = ReaderExperiments.previewMillis
        val animation = ReaderExperiments.animateScrub
        try {
            compose.setContent { MaterialTheme { Column { ScrubExperiment() } } }
            for (ms in listOf(1, 17, 30)) {
                compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
                    .performSemanticsAction(SemanticsActions.SetProgress) { it(ms.toFloat()) }
                compose.onNodeWithText(cloudText(R.string.trial_scrub_interval, ms)).assertIsDisplayed()
            }
            compose.onNodeWithText(cloudText(R.string.trial_scrub_animate)).performClick()
            compose.runOnIdle { assertEquals(!animation, ReaderExperiments.animateScrub) }
            compose.onNodeWithText(cloudText(R.string.trial_scrub_reset)).performClick()
            compose.runOnIdle {
                assertTrue(ReaderExperiments.animateScrub)
                assertEquals(20, ReaderExperiments.previewMillis)
            }
        } finally {
            compose.runOnIdle {
                ReaderExperiments.previewMillis = before
                ReaderExperiments.animateScrub = animation
            }
        }
    }

    @Test fun playbackDoesNotCallTheNormalActionAndResetCancelsPendingSuccess() {
        lateinit var demo: CloudLibraryDemo
        var calls = 0
        var reduceMotion = false
        compose.setContent {
            reduceMotion = rememberReaderMotionPolicy().reduceMotion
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
        val toggle = compose.onNodeWithText(cloudText(R.string.cl_lib_demo_transfer_animations))
        val transfer = compose.onNodeWithTag("Transfer_demo")
        val ring = compose.onNodeWithTag("DemoRing_demo", useUnmergedTree = true)
        val completed = compose.onNodeWithContentDescription(cloudText(R.string.cl_lib_demo_download, book.cardTitle()))
        fun action(kind: LibraryTransfer) = compose.onNodeWithContentDescription(
            cloudText(R.string.cl_lib_label_and_value, kind.action, book.cardTitle()),
        )

        // A disconnected library has no real upload button. Let the toggle compose the demo one first.
        transfer.assertDoesNotExist()
        toggle.performClick()
        transfer.assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        try {
            transfer.performClick()
            compose.mainClock.advanceTimeBy(800)
            if (reduceMotion) {
                ring.assertDoesNotExist()
            } else {
                ring.assertIsDisplayed()
                transfer.performClick()
                compose.mainClock.advanceTimeBy(1700)
            }
            completed.assertIsDisplayed()
            compose.runOnIdle { demo.play(book.bookId, LibraryTransfer.DOWNLOADED, false) }
            compose.mainClock.advanceTimeBy(50)
            action(LibraryTransfer.DOWNLOAD).performClick()
            compose.mainClock.advanceTimeBy(2500)
            completed.assertIsDisplayed()
            compose.onNodeWithText(cloudText(R.string.cl_lib_reset_demo)).performClick()
            compose.mainClock.advanceTimeBy(50)
            action(LibraryTransfer.UPLOAD).performClick()
            compose.mainClock.advanceTimeBy(500)
            toggle.performClick()
            compose.mainClock.advanceTimeBy(3000)
            transfer.assertDoesNotExist()
            ring.assertDoesNotExist()
            completed.assertDoesNotExist()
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
