package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.mutableStateOf
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.LocatorConverter
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Test

class EpubSpeechTrackingTest {
    private val start = TtsState(
        playbackSource = "READER", bookId = "a", chapterIndex = 3, currentText = "Second sentence",
        sourceCfi = "paragraph", startOffsetInSource = 12, currentWordStartOffset = 19,
    )
    private val live = mutableStateOf(start)
    private val epub = mockk<EpubBook> { every { title } returns "Title" }
    private val converter = mockk<LocatorConverter>()
    private val viewport = mockk<EpubViewport> {
        every { currentRenderMode } returns RenderMode.VERTICAL_SCROLL
        every { paginator } returns null
    }
    private val tracking = EpubSpeechTracking(
        EpubSpeechSession("a", mutableStateOf(null), mutableStateOf(null), live),
        EpubSpeechFollow(false, mutableStateOf(SpeechViewport.Attached)), epub, converter, mockk(),
    )

    @Test fun verticalSentenceNeedsOnlyItsLocatorEvenWithoutAPaginator() = runTest {
        coEvery { converter.getLocatorFromCfi(epub, 3, "paragraph", "a") } returns Locator(3, 7, 0)
        val point = Locator(3, 7, 12)
        every { viewport.requestNativeVerticalLocatorScroll(point, null, 3, true) } returns Unit
        tracking.followSentence(start, 3, viewport)
        verify(exactly = 1) { viewport.requestNativeVerticalLocatorScroll(point, null, 3, true) }
        verify(exactly = 0) { viewport.paginator }
    }

    @Test fun advancingDuringCfiResolutionDoesNotScrollToAnOlderSentence() = runTest {
        coEvery { converter.getLocatorFromCfi(epub, 3, "paragraph", "a") } coAnswers {
            live.value = start.copy(startOffsetInSource = 32)
            Locator(3, 7, 0)
        }
        tracking.followSentence(start, 3, viewport)
        verify(exactly = 0) { viewport.requestNativeVerticalLocatorScroll(any(), any(), any(), any()) }
    }
}
