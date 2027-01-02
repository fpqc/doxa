package io.github.fpqc.doxa

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.fpqc.doxa.shared.SharedAudiobook
import io.github.fpqc.doxa.shared.SharedAudiobookPlaybackState
import io.github.fpqc.doxa.shared.SharedBookTtsListenState
import io.github.fpqc.doxa.shared.SharedTtsListenItem
import io.github.fpqc.doxa.shared.BookItem
import io.github.fpqc.doxa.shared.FileType
import io.github.fpqc.doxa.shared.ui.SharedMobileAudiobooksSection
import io.github.fpqc.doxa.shared.ui.SharedMobileAudiobookMiniPlayerFrame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SharedMobileAudiobooksSectionTest {
    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun continueFollowsConnectionWithoutHidingAnotherSourceWithTheSameId() {
        val connected = androidx.compose.runtime.mutableStateOf(true)
        val audio = SharedAudiobook(
            bookId = "same", filePath = "/books/story.m4b", format = "M4B",
            title = "Recording", durationMs = 60_000, positionMs = 0L, addedAt = 1, lastListenedAt = 0L,
        )
        val book = BookItem(id = "same", path = null, type = FileType.EPUB, displayName = "Book.epub", timestamp = 1L)
        composeTestRule.setContent {
            MaterialTheme {
                SharedMobileAudiobooksSection(
                    audiobooks = listOf(audio),
                    playback = SharedAudiobookPlaybackState(),
                    ttsItems = listOf(SharedTtsListenItem(book, null)),
                    ttsPlayback = SharedBookTtsListenState(bookId = "same", connected = connected.value),
                    onPlayAudiobook = {},
                    onOpenTtsPlayer = { _, _ -> },
                    onAddAudiobook = {},
                )
            }
        }
        composeTestRule.onAllNodesWithTag("TtsContinue").assertCountEquals(1)
        composeTestRule.onAllNodesWithTag("ListenLibraryRow-same").assertCountEquals(1)
        composeTestRule.runOnIdle { connected.value = false }
        composeTestRule.onAllNodesWithTag("TtsContinue").assertCountEquals(0)
        composeTestRule.onAllNodesWithTag("ListenLibraryRow-same").assertCountEquals(2)
    }

    @Test
    fun activeContinueItemIsNotDuplicatedInRegularList() {
        val audiobook = SharedAudiobook(
            bookId = "active",
            filePath = "/books/active.m4b",
            format = "M4B",
            title = "Active book",
            durationMs = 60_000,
            positionMs = 10_000,
            addedAt = 1,
            lastListenedAt = 2,
        )
        composeTestRule.setContent {
            MaterialTheme {
                SharedMobileAudiobooksSection(
                    audiobooks = listOf(audiobook),
                    playback = SharedAudiobookPlaybackState(bookId = "active"),
                    ttsItems = emptyList(),
                    ttsPlayback = SharedBookTtsListenState(),
                    onPlayAudiobook = {},
                    onOpenTtsPlayer = { _, _ -> },
                    onAddAudiobook = {},
                )
            }
        }

        composeTestRule.onAllNodesWithTag("AudiobookContinue").assertCountEquals(1)
        composeTestRule.onAllNodesWithTag("ListenLibraryRow-active").assertCountEquals(0)
    }

    @Test
    fun ttsRowCardTapOpensWithoutStartingAndPlayButtonStarts() {
        val book = BookItem(
            id = "tts-book",
            path = null,
            type = FileType.EPUB,
            displayName = "Book.epub",
            timestamp = 1L,
        )
        val opened = mutableListOf<Boolean>()
        var played: String? = null
        composeTestRule.setContent {
            MaterialTheme {
                SharedMobileAudiobooksSection(
                    audiobooks = emptyList(),
                    playback = SharedAudiobookPlaybackState(),
                    ttsItems = listOf(SharedTtsListenItem(book, null)),
                    ttsPlayback = SharedBookTtsListenState(),
                    onPlayAudiobook = {},
                    onOpenTtsPlayer = { _, autoStart -> opened += autoStart },
                    onPlayTtsPlayer = { item -> played = item.book.id },
                    onAddAudiobook = {},
                )
            }
        }

        // Card tap opens the player idle: playback starts from a play button.
        composeTestRule.onNodeWithTag("ListenLibraryRow-tts-book").performClick()
        assertTrue(opened == listOf(false))
        assertTrue(played == null)

        // The row play button starts playback instead.
        composeTestRule.onNodeWithTag("ListenLibraryRowPlay-tts-book").performClick()
        assertTrue(played == "tts-book")
        assertTrue(opened == listOf(false))
    }

    @Test
    fun importedCardAndPlayButtonEachStartOnce() {
        val audiobook = SharedAudiobook(
            bookId = "imported",
            filePath = "/books/imported.m4b",
            format = "M4B",
            title = "Imported book",
            durationMs = 60_000,
            positionMs = 0L,
            addedAt = 1,
            lastListenedAt = 0L,
        )
        val played = mutableListOf<String>()
        composeTestRule.setContent {
            MaterialTheme {
                SharedMobileAudiobooksSection(
                    audiobooks = listOf(audiobook),
                    playback = SharedAudiobookPlaybackState(),
                    ttsItems = emptyList(),
                    ttsPlayback = SharedBookTtsListenState(),
                    onPlayAudiobook = { book -> played += book.bookId },
                    onOpenTtsPlayer = { _, _ -> },
                    onAddAudiobook = {},
                )
            }
        }

        composeTestRule.onNodeWithTag("ListenLibraryRow-imported").performClick()
        assertTrue(played == listOf("imported"))

        composeTestRule.onNodeWithTag("ListenLibraryRowPlay-imported").performClick()
        assertTrue(played == listOf("imported", "imported"))
    }

    @Test
    fun sharedMiniPlayerFrameExpandsFromTheAndroidBenchmarkSurface() {
        var expanded = false
        composeTestRule.setContent {
            MaterialTheme {
                SharedMobileAudiobookMiniPlayerFrame(
                    title = "Book",
                    subtitle = "Chapter 2",
                    progress = 0.4f,
                    isPlaying = false,
                    onTogglePlayback = {},
                    onExpand = { expanded = true },
                    onStopPlayback = {},
                    cover = {},
                )
            }
        }

        composeTestRule.onNodeWithTag("AudiobookMiniPlayer").performClick()
        assertTrue(expanded)
    }
}
