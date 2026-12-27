package io.github.fpqc.doxa

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.fpqc.doxa.shared.SharedAudiobook
import io.github.fpqc.doxa.shared.SharedAudiobookChapter
import io.github.fpqc.doxa.shared.SharedAudiobookPlaybackState
import io.github.fpqc.doxa.shared.ui.SharedAudiobookBookmarkControls
import io.github.fpqc.doxa.shared.ui.SharedMobileAudiobookPlayerSheet
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AudiobookBookmarksTest {
    @get:Rule val compose = createComposeRule()
    private val book = SharedAudiobook(
        bookId = "test", filePath = "", title = "Two chapters", format = "M4B",
        durationMs = 7_200_000, addedAt = 1,
        chapters = listOf(
            SharedAudiobookChapter("1", "One", 0, 3_600_000),
            SharedAudiobookChapter("2", "Two", 3_600_000, 7_200_000),
        ),
    )
    private val playback = mutableStateOf(
        SharedAudiobookPlaybackState(connected = true, bookId = book.bookId, positionMs = 3_661_123),
    )
    private val marks = mutableStateOf(emptyMap<Long, String>())
    private var seekMs = -1L

    private fun openPlayer() {
        compose.setContent {
            MaterialTheme {
                SharedMobileAudiobookPlayerSheet(
                    audiobook = book,
                    playback = playback.value,
                    onTogglePlayback = {},
                    onSeek = { seekMs = it },
                    onSpeedChange = {},
                    onSleepTimer = {},
                    onStopPlayback = {},
                    onDismiss = {},
                    bookmarks = SharedAudiobookBookmarkControls(
                        positions = marks.value,
                        ready = true,
                        add = { at, name -> marks.value = marks.value + (at to name) },
                        remove = { at -> marks.value = marks.value - at },
                    ),
                )
            }
        }
    }

    private fun openBookmarks() {
        openPlayer()
        compose.onNodeWithText("Bookmarks").performClick()
    }

    @Test
    fun secondChapterUsesRelativeTimesButSeeksInAbsoluteMilliseconds() {
        openPlayer()
        val slider = compose.onNodeWithTag("AudiobookSeekSlider")
        val range = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals(0f..3_600_000f, range.range)
        assertEquals(61_123f, range.current, 1f)
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(90_000f) }
        compose.runOnIdle { assertEquals(3_690_000L, seekMs) }
    }

    @Test
    fun draggingKeepsTheOriginalRangeAsPlaybackCrossesTheBoundary() {
        playback.value = playback.value.copy(positionMs = 3_599_900L)
        openPlayer()
        val slider = compose.onNodeWithTag("AudiobookSeekSlider")
        slider.performTouchInput {
            down(center.copy(x = width * 0.92f))
            moveTo(center.copy(x = width * 0.72f))
            moveTo(center)
        }
        compose.runOnIdle { playback.value = playback.value.copy(positionMs = 3_601_000L) }
        compose.onNodeWithText("One").assertIsDisplayed()
        slider.performTouchInput {
            moveTo(center.copy(x = width * 0.4f))
            up()
        }
        compose.runOnIdle { org.junit.Assert.assertTrue("Seek was $seekMs", seekMs in 1L until 3_600_000L) }
    }

    @Test
    fun namingWhilePlayingKeepsTheOriginalAbsoluteInstantAndTappingSeeksToIt() {
        openBookmarks()
        compose.onNodeWithText("Add bookmark").performClick()
        compose.runOnIdle { playback.value = playback.value.copy(positionMs = 3_667_000) }
        compose.onNode(hasSetTextAction()).performTextInput("Second act")
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("1:01:01").assertTextContains("Second act").performClick()
        compose.runOnIdle { assertEquals(3_661_123L, seekMs) }
        compose.onNodeWithText("Add bookmark").assertDoesNotExist()
    }

    @Test
    fun unnamedBookmarkRequiresConfirmationToRemoveAndNeverSeeksOnDelete() {
        openBookmarks()
        compose.onNodeWithText("Add bookmark").performClick()
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithContentDescription("Remove bookmark 1:01:01").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(mapOf(3_661_123L to ""), marks.value) }
        compose.onNodeWithContentDescription("Remove bookmark 1:01:01").performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("No bookmarks yet").assertIsDisplayed()
        compose.runOnIdle { assertEquals(-1L, seekMs) }
    }

    @Test
    fun cannotBookmarkAnotherBooksPlaybackWhileConnecting() {
        playback.value = playback.value.copy(bookId = "other")
        openBookmarks()
        compose.onNodeWithText("Add bookmark").assertIsNotEnabled()
    }
}
