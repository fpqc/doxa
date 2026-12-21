package io.github.fpqc.doxa

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.fpqc.doxa.shared.SharedSettingsAction
import io.github.fpqc.doxa.shared.SharedSettingsDestination
import io.github.fpqc.doxa.shared.SharedSettingsHubInput
import io.github.fpqc.doxa.shared.SharedSettingsPlatform
import io.github.fpqc.doxa.shared.ReaderTtsReplacementPreferences
import io.github.fpqc.doxa.shared.reader.ReaderSettings
import io.github.fpqc.doxa.shared.sharedSettingsHubModel
import io.github.fpqc.doxa.shared.ui.SharedSettingsHub
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Locks in the settings hub's row semantics.
 *
 * The audited screen gave every toggle row two interactive nodes (the row and its switch), so a
 * screen reader stopped twice per setting and the row itself had no switch role. It also let a
 * search result run a setting's action directly, which meant a cache clear could fire out of a
 * result list. Both are regressions this file refuses to allow back.
 */
@RunWith(AndroidJUnit4::class)
class SharedSettingsHubSemanticsTest {
    @get:Rule val composeTestRule = createComposeRule()

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test
    fun speechPageExposesParagraphControlWithoutOpeningQuickSheet() {
        val model = sharedSettingsHubModel(SharedSettingsHubInput(
            platform = SharedSettingsPlatform.ANDROID, unifiedReaderSettings = true,
        ))
        composeTestRule.setContent {
            MaterialTheme {
                SharedSettingsHub(
                    model = model, query = "", onQueryChange = {},
                    readerDefaultSettings = ReaderSettings(), onReaderDefaultSettingsChange = {},
                    ttsReplacementPreferences = ReaderTtsReplacementPreferences(),
                    onTtsReplacementPreferencesChange = {}, onAction = {},
                    destination = SharedSettingsDestination.VOICE_SPEECH,
                    platformContent = {
                        TtsSettingsSheet(
                            isVisible = true, onDismiss = {},
                            currentMode = io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsMode.BASE,
                            onModeChange = {}, currentSpeakerId = "", onSpeakerChange = {},
                            getAuthToken = { null }, bookTitle = "", showParagraphSpeech = true,
                        )
                    },
                )
            }
        }
        composeTestRule.onNodeWithText("Read and highlight by paragraph").assertExists()
        composeTestRule.onNodeWithText("Advanced").assertDoesNotExist()
        composeTestRule.onNodeWithText("Please stop playback to change settings.").assertDoesNotExist()
    }

    @Test
    fun paragraphResultOpensSpeechSettings() {
        var target: SharedSettingsDestination? = null
        setHub(SharedSettingsDestination.ROOT, query = "paragraph", unified = true, onNavigate = { target = it })
        composeTestRule.onNodeWithText("Read and highlight by paragraph").performClick()
        composeTestRule.runOnIdle { assertThat(target).isEqualTo(SharedSettingsDestination.VOICE_SPEECH) }
    }

    private fun model() = sharedSettingsHubModel(
        SharedSettingsHubInput(
            platform = SharedSettingsPlatform.ANDROID,
            includePdfFileNameDisplayName = true,
        )
    )

    private fun setHub(
        destination: SharedSettingsDestination,
        query: String = "",
        unified: Boolean = false,
        onAction: (SharedSettingsAction) -> Unit = {},
        onNavigate: (SharedSettingsDestination) -> Unit = {},
    ) {
        val model = if (unified) sharedSettingsHubModel(
            SharedSettingsHubInput(platform = SharedSettingsPlatform.ANDROID, unifiedReaderSettings = true)
        ) else model()
        composeTestRule.setContent {
            MaterialTheme {
                SharedSettingsHub(
                    model = model,
                    query = query,
                    onQueryChange = {},
                    readerDefaultSettings = ReaderSettings(),
                    onReaderDefaultSettingsChange = {},
                    ttsReplacementPreferences = ReaderTtsReplacementPreferences(),
                    onTtsReplacementPreferencesChange = {},
                    onAction = onAction,
                    destination = destination,
                    onDestinationChange = onNavigate,
                )
            }
        }
    }

    /** Drives the hub like a host does, so navigation actually changes the rendered destination. */
    private fun setStatefulHub(initial: SharedSettingsDestination) {
        val model = model()
        composeTestRule.setContent {
            var destination by remember { mutableStateOf(initial) }
            MaterialTheme {
                SharedSettingsHub(
                    model = model,
                    query = "",
                    onQueryChange = {},
                    readerDefaultSettings = ReaderSettings(),
                    onReaderDefaultSettingsChange = {},
                    ttsReplacementPreferences = ReaderTtsReplacementPreferences(),
                    onTtsReplacementPreferencesChange = {},
                    onAction = {},
                    destination = destination,
                    onDestinationChange = { destination = it },
                )
            }
        }
    }

    /**
     * Renders the hub inside a tablet-width window so the expanded two-pane layout is the one under
     * test. `requiredWidth` forces the available width the hub measures, which is how the real
     * 840dp breakpoint is reached in a phone-sized test host.
     */
    @Composable
    private fun WideHubHost(destination: SharedSettingsDestination, onNavigate: (SharedSettingsDestination) -> Unit) {
        val model = model()
        Box(Modifier.requiredWidth(900.dp).requiredHeight(900.dp)) {
            SharedSettingsHub(
                model = model,
                query = "",
                onQueryChange = {},
                readerDefaultSettings = ReaderSettings(),
                onReaderDefaultSettingsChange = {},
                ttsReplacementPreferences = ReaderTtsReplacementPreferences(),
                onTtsReplacementPreferencesChange = {},
                onAction = {},
                destination = destination,
                onDestinationChange = onNavigate,
            )
        }
    }

    private fun setWideHub(destination: SharedSettingsDestination) {
        composeTestRule.setContent {
            MaterialTheme { WideHubHost(destination) {} }
        }
    }

    private fun setWideStatefulHub(
        initial: SharedSettingsDestination,
        onNavigate: (SharedSettingsDestination) -> Unit,
    ) {
        composeTestRule.setContent {
            var destination by remember { mutableStateOf(initial) }
            MaterialTheme {
                WideHubHost(destination) { next ->
                    destination = next
                    onNavigate(next)
                }
            }
        }
    }

    @Test
    fun settingsRowKeepsOneTextLabelAndOneFullSizeTarget() {
        var selected: SharedSettingsDestination? = null
        setHub(SharedSettingsDestination.EPUB_TEXT, unified = true, onNavigate = { selected = it })
        val match = hasText("Page layout & display") and hasClickAction()
        composeTestRule.onAllNodes(match).assertCountEquals(1)
        val row = composeTestRule.onNode(match)
        row.assertHeightIsAtLeast(48.dp)
        assertThat(row.fetchSemanticsNode().config.contains(SemanticsProperties.ContentDescription)).isFalse()
        row.performClick()
        composeTestRule.runOnIdle { assertThat(selected).isEqualTo(SharedSettingsDestination.VISUAL_OPTIONS) }
    }

    @Test
    fun eachToggleRowIsOneToggleableNode() {
        val toggleCount = model()
            .page(SharedSettingsDestination.APP_LIBRARY)
            .items
            .count { it.checked != null }

        setHub(SharedSettingsDestination.APP_LIBRARY)

        // A row with a separately-toggling Switch would report twice as many nodes as rows.
        composeTestRule.onAllNodes(isToggleable())
            .assertCountEquals(toggleCount)
    }

    @Test
    fun tappingAToggleRowReportsItsActionOnce() {
        val actions = mutableListOf<SharedSettingsAction>()
        setHub(SharedSettingsDestination.APP_LIBRARY, onAction = { actions += it })

        composeTestRule.onAllNodes(isToggleable()).onFirst().performClick()

        composeTestRule.runOnIdle {
            assertThat(actions).containsExactly(SharedSettingsAction.TABS_TOGGLE)
        }
    }

    @Test
    fun categoryRowNavigatesInsteadOfRunningTheAction() {
        val actions = mutableListOf<SharedSettingsAction>()
        val navigations = mutableListOf<SharedSettingsDestination>()
        setHub(
            destination = SharedSettingsDestination.ROOT,
            onAction = { actions += it },
            onNavigate = { navigations += it },
        )

        composeTestRule.onAllNodesWithText("EPUB & Text").onFirst().performClick()

        // A category row carries a navigation destination, not an action: running the action would
        // do nothing because no host maps a category destination to a setting change.
        composeTestRule.runOnIdle {
            assertThat(navigations).containsExactly(SharedSettingsDestination.EPUB_TEXT)
            assertThat(actions).isEmpty()
        }
    }

    @Test
    fun epubPageExplainsThatReaderChangesStayPerBook() {
        setHub(SharedSettingsDestination.EPUB_TEXT)

        composeTestRule
            .onNodeWithText(
                "Font, theme, and layout changes made inside the reader apply to that book only."
            )
            .assertExists()
    }

    @Test
    fun drillingIntoACategoryAnimatesThePageSwap() {
        composeTestRule.mainClock.autoAdvance = false
        setStatefulHub(SharedSettingsDestination.ROOT)

        composeTestRule.onAllNodesWithText("EPUB & Text").onFirst().performClick()
        composeTestRule.mainClock.advanceTimeByFrame()

        // A hard cut would have replaced the root list on the very next frame. The shared-axis
        // transition keeps it composed while the category page slides in, which is the whole point
        // of the animation: the user can see that the page came from the row they tapped.
        composeTestRule.onAllNodesWithText("PDF & Comics").assertCountEquals(1)

        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.mainClock.autoAdvance = true

        composeTestRule.onAllNodesWithText("PDF & Comics").assertCountEquals(0)
        composeTestRule
            .onNodeWithText("Default text layout, EPUB appearance, and reader tools")
            .assertExists()
    }

    @Test
    fun searchResultNavigatesInsteadOfRunningTheAction() {
        val actions = mutableListOf<SharedSettingsAction>()
        val navigations = mutableListOf<SharedSettingsDestination>()
        setHub(
            destination = SharedSettingsDestination.ROOT,
            query = "clear book cache",
            onAction = { actions += it },
            onNavigate = { navigations += it },
        )

        composeTestRule.onNodeWithText("Clear book cache").performClick()

        composeTestRule.runOnIdle {
            assertThat(navigations).containsExactly(SharedSettingsDestination.STORAGE_PRIVACY)
            assertThat(actions).isEmpty()
        }
    }

    /**
     * The expanded layout's category list is a real `NavigationDrawerItem`, so selection is state,
     * not a hand-painted background. Losing that would leave the wide layout with no way to tell
     * which category the right-hand pane belongs to.
     */
    @Test
    fun expandedLayoutMarksTheCurrentCategoryAsSelected() {
        setWideHub(SharedSettingsDestination.EPUB_TEXT)

        composeTestRule.onNodeWithText("EPUB & Text").assertIsSelected()
    }

    @Test
    fun expandedNavigationPaneSwitchesPages() {
        val navigations = mutableListOf<SharedSettingsDestination>()
        setWideStatefulHub(SharedSettingsDestination.ROOT, onNavigate = { navigations += it })

        composeTestRule.onNodeWithText("PDF & Comics").performClick()

        composeTestRule.runOnIdle {
            assertThat(navigations).containsExactly(SharedSettingsDestination.PDF_COMICS)
        }
    }
}
