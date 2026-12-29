package io.github.fpqc.doxa

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.fpqc.doxa.shared.ui.MobileUnifiedLibrarySection
import io.github.fpqc.doxa.shared.ui.SharedAndroidUnifiedScaffold
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SharedAndroidUnifiedScaffoldTest {
    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun homeImportFabIsOwnedBySharedScaffold() {
        var importClicks = 0
        setScaffold(
            section = MobileUnifiedLibrarySection.HOME,
            showingShelf = false,
            onImport = { importClicks++ },
        )

        composeTestRule.onNodeWithTag("UnifiedLibraryImport").performClick()
        composeTestRule.runOnIdle { assertThat(importClicks).isEqualTo(1) }
    }

    @Test
    fun libraryImportOpensTheSamePickerAsHome() {
        var importClicks = 0
        setScaffold(section = MobileUnifiedLibrarySection.LIBRARY, onImport = { importClicks++ })
        composeTestRule.onNodeWithTag("UnifiedLibraryImport").performClick()
        composeTestRule.runOnIdle { assertThat(importClicks).isEqualTo(1) }
    }

    @Test
    fun shelfFabIsHiddenInsideSelectedShelf() {
        setScaffold(
            section = MobileUnifiedLibrarySection.SHELVES,
            showingShelf = true,
        )

        composeTestRule.onAllNodesWithTag("UnifiedLibraryNewShelf").assertCountEquals(0)
    }

    @Test
    fun pullToSyncIsOfferedWhenASyncMechanismExists() {
        setScaffold(section = MobileUnifiedLibrarySection.HOME, canPullToSync = true)

        composeTestRule.onNodeWithTag("UnifiedLibraryPullToRefresh").assertIsDisplayed()
    }

    @Test
    fun pullToSyncIsHiddenWhenNoSyncMechanismExists() {
        // Cloud sync off with no locally-synced folder means refresh would be a no-op, so
        // the gesture must not be advertised.
        setScaffold(section = MobileUnifiedLibrarySection.HOME, canPullToSync = false)

        composeTestRule.onAllNodesWithTag("UnifiedLibraryPullToRefresh").assertCountEquals(0)
    }

    @Test
    fun instantRefreshSettlesBelowAppBarThenRetracts() {
        var requests = 0
        setScaffold(
            section = MobileUnifiedLibrarySection.LIBRARY,
            canPullToSync = true,
            onRefresh = { requests++ },
        )
        val spinner = hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.onNodeWithTag("UnifiedLibraryPullToRefresh").performTouchInput {
            swipeDown(startY = height * 0.3f, endY = height * 0.95f)
        }
        composeTestRule.mainClock.advanceTimeBy(240)
        composeTestRule.runOnIdle { assertThat(requests).isEqualTo(1) }
        val bounds = composeTestRule.onNode(spinner, useUnmergedTree = true)
            .assertIsDisplayed().getUnclippedBoundsInRoot()
        assertThat(bounds.top.value).isAtLeast(84f)
        composeTestRule.mainClock.advanceTimeBy(1200)
        composeTestRule.onAllNodes(spinner, useUnmergedTree = true).assertCountEquals(0)
    }

    private fun setScaffold(
        section: MobileUnifiedLibrarySection,
        showingShelf: Boolean = false,
        onImport: () -> Unit = {},
        canPullToSync: Boolean = false,
        onRefresh: () -> Unit = {},
    ) {
        composeTestRule.setContent {
            MaterialTheme {
                SharedAndroidUnifiedScaffold(
                    section = section,
                    showingShelf = showingShelf,
                    importDescription = "Import",
                    addAudiobookDescription = "Add audiobook",
                    newShelfLabel = "New shelf",
                    onImport = onImport,
                    onAddAudiobook = {},
                    onNewShelf = {},
                    topBar = { Box(Modifier.height(84.dp)) },
                    bottomBar = {},
                    sectionContent = { _, padding ->
                        Box(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
                            Box(Modifier.height(2000.dp))
                        }
                    },
                    canPullToSync = canPullToSync,
                    onRefresh = onRefresh,
                )
            }
        }
    }
}
