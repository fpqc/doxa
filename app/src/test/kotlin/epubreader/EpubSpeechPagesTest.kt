package io.github.fpqc.doxa.epubreader

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.util.zip.ZipInputStream
import org.jsoup.Jsoup

@OptIn(ExperimentalCoroutinesApi::class)
class EpubSpeechPagesTest {
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test fun onlyTheOpenReaderStreamCanAdvanceTrailingIllustrations() {
        val state = io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState(
            bookId = "current", playbackSource = "READER", bookStream = true,
        )
        assertTrue(state.isReaderStream("current"))
        assertFalse(state.isReaderStream("previous"))
        assertFalse(state.copy(bookStream = false).isReaderStream("current"))
        assertFalse(state.copy(playbackSource = "LISTENING").isReaderStream("current"))
    }


    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test fun automaticIllustrationsStillDwellWhileANewSourceIsBuffering() {
        val pending = io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState(
            playbackSource = "READER", bookStream = true, isLoading = true, isPlaying = false
        )
        assertTrue(pending.advancingSpeech())
        assertTrue(pending.copy(isLoading = false, isPlaying = true).advancingSpeech())
        assertFalse(pending.copy(isLoading = false).advancingSpeech())
        assertFalse(pending.copy(sessionEndedByStop = true).advancingSpeech())
        assertFalse(pending.copy(sessionFinished = true).advancingSpeech())
    }

    @Test fun browsingDetachesUntilReturnEvenAcrossChunkAndFileChanges() {
        var view = SpeechViewport.Attached
        assertTrue(view.follows(false))
        assertEquals(view, view.browse(sync = false, active = false))
        assertEquals(view, view.browse(sync = true, active = true))
        view = view.browse(sync = false, active = true)
        assertFalse(view.follows(false))
        assertTrue(view.follows(true))
        view = SpeechViewport.Attached
        assertTrue(view.follows(false))
        assertFalse(view.browse(false, true).follows(false))
    }

    private fun pages(book: String): List<Boolean> {
        val contents = mutableMapOf<String, String>()
        ZipInputStream(javaClass.getResourceAsStream("/epub/$book.epub")!!).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name.endsWith(".xhtml") || entry.name.endsWith(".opf")) {
                    contents[entry.name] = zip.readBytes().decodeToString()
                }
            }
        }
        val opf = Jsoup.parse(contents.getValue("book.opf"))
        return opf.select("itemref").map { ref ->
            val file = opf.getElementById(ref.attr("idref"))!!.attr("href")
            val body = Jsoup.parse(contents.getValue(file)).body()
            assertEquals(body.text().isBlank(), body.select("img").isNotEmpty())
            body.text().isNotBlank()
        }
    }

    @Test fun manualIllustrationWaitsThroughCancelledTurnThenLoadsNextPage() = runTest {
        val pages = pages("sync-islands")
        assertEquals(listOf(true, false, true, false, true), pages)
        assertNull(firstSpeechPage(listOf(1)) { pages[it] })
        assertEquals(2, firstSpeechPage(listOf(1, 2)) { pages[it] })
        assertEquals(1, firstSpeechPage(listOf(1)) { null })
        val sync = ReadAloudSyncController()
        val image = SpeechPosition.Page(1)
        sync.dispatch(SyncEvent.Start(image))
        sync.trackStart(22)
        sync.waitForText(22, 1)
        sync.abandonStart(22)
        assertTrue(sync.suppressPlayback)
        sync.dispatch(SyncEvent.BeginTurn(image))
        val retry = sync.dispatch(SyncEvent.Settle(sync.state.request, image)).single() as SyncAction.Load
        assertEquals(image, retry.position)
        sync.trackStart(23)
        sync.waitForText(23, 1)
        sync.dispatch(SyncEvent.BeginTurn(image))
        val text = SpeechPosition.Page(2)
        val load = sync.dispatch(SyncEvent.Settle(sync.state.request, text)).single() as SyncAction.Load
        assertTrue(load.play)
        assertEquals(text, load.position)
    }

    @Test fun backwardThroughTwoImagesOnlyResumesOnText() = runTest {
        val pages = pages("sync-crossing")
        val sync = ReadAloudSyncController()
        sync.dispatch(SyncEvent.Adopt(true))
        for (from in 3 downTo 1) {
            val target = from - 1
            sync.dispatch(SyncEvent.BeginTurn(SpeechPosition.Page(from)))
            val start = sync.dispatch(SyncEvent.Settle(sync.state.request, SpeechPosition.Page(target)))
                .single() as SyncAction.Load
            assertTrue(start.play)
            assertEquals(SpeechPosition.Page(target), start.position)
            val request = 50L - from
            sync.trackStart(request)
            if (!pages[target]) {
                sync.waitForText(request, target)
                sync.abandonStart(request)
                assertTrue(sync.suppressPlayback)
                assertEquals(SyncPhase.Waiting(SpeechPosition.Page(target)), sync.state.phase)
            } else {
                sync.dispatch(SyncEvent.Ready(sync.state.request))
                assertEquals(SyncPhase.Playing, sync.state.phase)
            }
        }
    }

    @Test fun pauseStopAndDetachDisarmAutomaticResume() {
        for (event in listOf(SyncEvent.Pause, SyncEvent.Stop, SyncEvent.Detach, SyncEvent.Disable)) {
            val sync = ReadAloudSyncController()
            val image = SpeechPosition.Page(1)
            sync.dispatch(SyncEvent.Start(image))
            sync.trackStart(22)
            sync.waitForText(22, 1)
            sync.dispatch(event)
            assertTrue(sync.dispatch(SyncEvent.BeginTurn(image)).isEmpty())
        }
    }

    @Test fun consecutiveAndTerminalImagesEachGetOneSecond() = runTest {
        val pages = pages("sync-crossing")
        assertEquals(listOf(true, false, false, true, false), pages)
        val shown = mutableListOf<Pair<Int, Long>>()
        assertTrue(dwellOnIllustrations(pages.indices, { true }, { !pages[it] }) {
            shown.add(it to testScheduler.currentTime)
        })
        assertEquals(listOf(1 to 0L, 2 to 1000L, 4 to 2000L), shown)
        assertEquals(3000L, testScheduler.currentTime)
        var active = true
        assertFalse(dwellOnIllustrations(1..3, { active }, { true }) { active = false })
        assertEquals(4000L, testScheduler.currentTime)
    }
}
