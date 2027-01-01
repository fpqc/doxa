package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.epub.EpubTocEntry
import io.github.fpqc.doxa.epub.SourceDocument
import io.github.fpqc.doxa.epub.SourceToc
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.reader.RsvpDisplayStyle
import io.github.fpqc.doxa.shared.reader.RsvpSettings
import io.github.fpqc.doxa.shared.reader.RsvpSourceBlock
import io.github.fpqc.doxa.shared.reader.tokenizeBlocks
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RsvpSessionTest {
    @Test fun opensAtAuthoredWordAndClosesAtItsExactCoordinate() = runTest {
        val book = FakeProvider("Alpha beta gamma")
        val reader = session()
        reader.open(book, Locator(0, 4, 26), 0)
        assertTrue(reader.isLoading)
        runCurrent()
        assertFalse(reader.isLoading)
        assertEquals("beta", reader.currentWord?.text)
        assertEquals("Source 0 at 106", reader.chapterTitle)
        assertEquals(0f, reader.bookProgress)
        assertEquals(Locator(0, 4, 26), reader.closeAndResolveLocator())
        assertEquals(106, book.resolvedAuthoredOffset)
        assertFalse(reader.isOpen)
    }

    @Test fun skipsEmptySpinesAndStepsInBothDirections() = runTest {
        val reader = session()
        val book = FakeProvider("First last", "", "Next other", "")
        reader.open(book, null, 1)
        runCurrent()
        assertEquals("Next", reader.currentWord?.text)
        reader.stepWord(-1)
        runCurrent()
        assertEquals("last", reader.currentWord?.text)
        reader.stepWord(1)
        runCurrent()
        assertEquals("Next", reader.currentWord?.text)
        reader.jumpSection(forward = false)
        runCurrent()
        assertEquals("First", reader.currentWord?.text)
        reader.open(book, null, 3)
        runCurrent()
        assertEquals(2, reader.currentSpineIndex)
        reader.dispose()
    }

    @Test fun sectionButtonsFollowAuthoredMarkersWithinAndAcrossFiles() = runTest {
        val reader = session()
        val base = FakeProvider("One more Two words", "Unlisted", "", "Intro Three")
        val files = List(4) { SourceDocument(it, "s$it", "file $it") }
        val entries = listOf(
            EpubTocEntry("First", "s0", null, 0),
            EpubTocEntry("Second", "s0", "two", 0),
            EpubTocEntry("Nested", "s0", "two", 1),
            EpubTocEntry("Picture", "s2", null, 0),
            EpubTocEntry("Third", "s3", "three", 0)
        )
        val book = object : RsvpSpineProvider by base {
            override suspend fun toc() = SourceToc.resolve(files, entries, emptyList()) {
                sequenceOf("two" to 109, "three" to 106)
            }
        }
        reader.open(book, null, 0)
        runCurrent()
        fun jump(forward: Boolean, expected: String) {
            reader.jumpSection(forward)
            runCurrent()
            assertEquals(expected, reader.currentWord?.text)
        }
        jump(false, "One")
        jump(true, "Two")
        reader.stepWord(1)
        runCurrent()
        jump(false, "One")
        jump(true, "Two")
        jump(true, "Three")
        jump(true, "Three")
        jump(false, "Two")
        reader.dispose()
    }

    @Test fun continuousButtonsAndScrollUseLiveLocatorsWithoutPagination() = runTest {
        val reader = session()
        val flow = RsvpPages(reader, this)
        reader.open(FakeProvider("one two six ten"), null, 0)
        runCurrent()
        flow.track()
        assertEquals(-1, flow.page)
        flow.flowStep = { Locator(0, 4, if (it > 0) 28 else 20) }
        flow.step(1)
        runCurrent()
        assertEquals("six", reader.currentWord?.text)
        flow.step(-1)
        runCurrent()
        assertEquals("one", reader.currentWord?.text)
        assertFalse(reader.isPlaying)
        reader.play()
        val id = flow.beginTurn()
        advanceTimeBy(1200)
        assertEquals("one", reader.currentWord?.text)
        flow.settleFlow(id, Locator(0, 4, 24))
        runCurrent()
        assertEquals("two", reader.currentWord?.text)
        assertTrue(reader.isPlaying)
        flow.dispose()
        reader.dispose()
    }

    @Test fun replacingSpreadDuringDragReleasesOnlyItsHoldWithoutSeeking() = runTest {
        val reader = session()
        val pages = RsvpPages(reader, 3, this, { 0 }, { error("an interrupted drag must not seek") })
        reader.open(FakeProvider("one two six ten"), null, 0)
        runCurrent()
        reader.play()
        fun turns() = ManualPageTurns(
            this, pages, ReadAloudSyncController(), { error("unexpected speech command") },
            browse = {}, canSync = { false }, page = { 0 }, awaitIdle = { error("old spread") },
        )
        val old = turns()
        val drag = old.begin()
        advanceTimeBy(1500)
        assertEquals("one", reader.currentWord?.text)
        old.dispose()
        old.finish(drag)
        assertNull(old.begin())
        runCurrent()
        assertEquals("two", reader.currentWord?.text)

        val replacement = turns()
        replacement.begin()
        val newer = pages.beginTurn()
        replacement.dispose()
        advanceTimeBy(1500)
        assertEquals("two", reader.currentWord?.text)
        pages.cancelTurn(newer)
        runCurrent()
        assertEquals("six", reader.currentWord?.text)
        pages.dispose()
        reader.dispose()
    }

    @Test fun spreadChangeAfterIdleRetiresAnUnresolvedWordOnTheSamePaginator() = runTest {
        val reader = session()
        reader.open(FakeProvider("one two six ten"), null, 0)
        runCurrent()
        val gate = CompletableDeferred<Unit>()
        var lookups = 0
        val pages = RsvpPages(reader, 3, this, { 0 }, { target ->
            lookups++
            if (target == 2) withContext(NonCancellable) { gate.await() }
            Locator(0, 4, 20 + target * 4)
        })
        var page = 0
        fun turns() = ManualPageTurns(
            this, pages, ReadAloudSyncController(), { error("unexpected speech command") },
            browse = {}, canSync = { false }, page = { page }, awaitIdle = {},
        )
        try {
            val old = turns()
            val drag = old.begin()
            page = 2
            old.finish(drag)
            runCurrent()
            assertEquals(1, lookups)
            old.finish(drag)
            runCurrent()
            assertEquals(1, lookups)
            val replacement = turns()
            old.dispose(replacement)
            gate.complete(Unit)
            runCurrent()
            assertEquals("one", reader.currentWord?.text)
            val next = replacement.begin()
            page = 1
            replacement.finish(next)
            runCurrent()
            assertEquals("two", reader.currentWord?.text)
            replacement.dispose()
        } finally {
            gate.complete(Unit)
            pages.dispose()
            reader.dispose()
        }
    }

    @Test fun manualTurnsHoldPlaybackAndSeekOnlyTheLastSettledPage() = runTest {
        val reader = session()
        val pages = RsvpPages(reader, 3, this, { 0 }, { Locator(0, 4, 20 + it * 4) })
        reader.open(FakeProvider("one two six ten"), null, 0)
        runCurrent()
        reader.play()
        val first = pages.beginTurn()
        advanceTimeBy(1500)
        assertEquals("one", reader.currentWord?.text)
        val last = pages.beginTurn()
        pages.settleTurn(last, 0, 2)
        pages.settleTurn(first, 0, 1)
        runCurrent()
        assertEquals("six", reader.currentWord?.text)
        assertTrue(reader.isPlaying)
        reader.pause()
        pages.settleTurn(pages.beginTurn(), 2, 1)
        runCurrent()
        assertEquals("two", reader.currentWord?.text)
        assertFalse(reader.isPlaying)
        reader.stepWord(1)
        runCurrent()
        pages.settleTurn(pages.beginTurn(), 1, 1)
        runCurrent()
        assertEquals("six", reader.currentWord?.text)
        pages.dispose()
        reader.dispose()
    }

    @Test fun pageStepsUsePhysicalPagesAcrossSourcesAndSkipIllustrations() = runTest {
        val reader = session()
        val book = FakeProvider("One Two Three", "Four Five")
        val starts = listOf(Locator(0, 4, 20), Locator(0, 4, 24), null, Locator(1, 4, 20))
        val pages = RsvpPages(reader, starts.size, this, { at ->
            when {
                at.chapterIndex == 1 -> 3
                at.charOffset >= 24 -> 1
                else -> 0
            }
        }, { starts[it] })
        reader.open(book, null, 0)
        runCurrent()
        val tracking = launch { pages.track() }
        try {
            runCurrent()
            assertEquals(0, pages.page)
            pages.step(1)
            runCurrent()
            assertEquals("Two", reader.currentWord?.text)
            pages.goTo(3)
            runCurrent()
            assertEquals("Four", reader.currentWord?.text)
            pages.step(-1)
            runCurrent()
            assertEquals("Two", reader.currentWord?.text)
            pages.step(1)
            runCurrent()
            assertEquals("Four", reader.currentWord?.text)
            pages.step(1)
            runCurrent()
            assertEquals("Four", reader.currentWord?.text)
        } finally {
            tracking.cancel()
            pages.dispose()
            reader.dispose()
        }
    }

    @Test fun missingTocUsesReadableFilesInBothDirections() = runTest {
        val reader = session()
        val base = FakeProvider("One", "", "Two")
        val book = object : RsvpSpineProvider by base {
            override suspend fun toc() = SourceToc.resolve(
                List(3) { SourceDocument(it, "s$it", "file $it") }, emptyList(), emptyList()
            ) { emptySequence() }
        }
        reader.open(book, null, 0)
        runCurrent()
        reader.jumpSection(forward = true)
        runCurrent()
        assertEquals("Two", reader.currentWord?.text)
        reader.jumpSection(forward = false)
        runCurrent()
        assertEquals("One", reader.currentWord?.text)
        reader.dispose()
    }

    @Test fun jumpsBetweenSentencesAndAcrossEmptySpines() = runTest {
        val reader = session()
        reader.open(FakeProvider("One ends. Final.", "", "Second starts."), null, 0)
        runCurrent()
        reader.jumpSentence(forward = true)
        runCurrent()
        assertEquals("Final.", reader.currentWord?.text)
        reader.jumpSentence(forward = true)
        runCurrent()
        assertEquals("Second", reader.currentWord?.text)
        reader.jumpSentence(forward = false)
        runCurrent()
        assertEquals("Final.", reader.currentWord?.text)
        reader.jumpSentence(forward = false)
        runCurrent()
        assertEquals("One", reader.currentWord?.text)
        reader.dispose()
    }

    @Test fun rampFreezesOnBackgroundAndManualSpeedRebasesIt() = runTest {
        val persisted = mutableListOf<RsvpSettings>()
        val reader = session(
            settings = RsvpSettings(
                wpm = 100, rampEnabled = true, rampTargetWpm = 900,
                rampDurationSeconds = 30, smartPunctuationPause = false,
            ),
            persist = { persisted.add(it) },
        )
        reader.open(FakeProvider("word ".repeat(1000)), null, 0)
        runCurrent()
        reader.play()
        advanceTimeBy(5_000)
        assertTrue(reader.rampState.displayWpm() > 100)
        reader.onHostBackgrounded()
        val paused = reader.rampState
        assertFalse(reader.isPlaying)
        advanceTimeBy(35_000)
        assertEquals(paused, reader.rampState)
        reader.updateSettings { it.copy(fontSizeSp = 46f) }
        assertEquals(paused, reader.rampState)
        reader.setWpm(350)
        assertEquals(350, reader.rampState.displayWpm())
        assertEquals(0L, reader.rampState.elapsedActiveMs)
        assertEquals(900, reader.rampState.targetWpm)
        assertEquals(350, persisted.last().wpm)
        reader.play()
        advanceTimeBy(32_000)
        assertEquals(900, reader.rampState.displayWpm())
        assertFalse(reader.rampState.isRamping())
        reader.dispose()
    }

    @Test fun fixationBeatOnlyAppearsInLetterLock() = runTest {
        val waits = mutableListOf<Long>()
        val book = FakeProvider("One")
        val reader = session(RsvpSettings(wpm = 300, smartPunctuationPause = false)) {
            waits += it
            delay(it)
        }
        reader.open(book, null, 0)
        runCurrent()
        reader.play()
        advanceTimeBy(200)
        runCurrent()
        assertTrue(reader.isFixationBeat)
        assertEquals(listOf(200L, 70L), waits)
        reader.setDisplayStyle(RsvpDisplayStyle.NORMAL)
        assertFalse(reader.isFixationBeat)
        reader.pause()
        assertEquals(1, reader.wordsReadInSession)
        reader.open(book, null, 0)
        runCurrent()
        waits.clear()
        reader.play()
        advanceTimeBy(200)
        runCurrent()
        assertFalse(reader.isFixationBeat)
        assertTrue(reader.isAtBookEnd)
        assertFalse(reader.isPlaying)
        reader.play()
        assertFalse(reader.isPlaying)
        assertEquals(listOf(200L), waits)
        reader.restartCurrentChapter()
        runCurrent()
        assertFalse(reader.isAtBookEnd)
        reader.dispose()
    }

    @Test fun playingCrossesEmptySpinesAndStopsAtBookEnd() = runTest {
        val reader = session(RsvpSettings(displayStyle = RsvpDisplayStyle.NORMAL, smartPunctuationPause = false))
        reader.open(FakeProvider("One", "", "Two", ""), null, 0)
        runCurrent()
        reader.play()
        advanceTimeBy(200)
        runCurrent()
        assertEquals("Two", reader.currentWord?.text)
        assertEquals(1, reader.wordsReadInSession)
        advanceTimeBy(200)
        runCurrent()
        assertTrue(reader.isAtBookEnd)
        assertEquals(1f, reader.bookProgress)
        assertEquals(2, reader.wordsReadInSession)
        reader.dispose()
    }

    @Test fun reportsEmptyBookAndCannotPlay() = runTest {
        val reader = session()
        reader.open(FakeProvider("", " "), null, 1)
        runCurrent()
        assertTrue(reader.isEmptyBook)
        assertFalse(reader.isLoading)
        assertNull(reader.currentWord)
        reader.play()
        assertFalse(reader.isPlaying)
        assertNull(reader.closeAndResolveLocator())
    }

    @Test fun lateLoadCannotOverwriteReopenedSession() = runTest {
        val gate = CompletableDeferred<Unit>()
        val old = FakeProvider("Old")
        val blocked = object : RsvpSpineProvider by old {
            override suspend fun loadSpine(spineIndex: Int): RsvpSpineLoadResult =
                withContext(NonCancellable) {
                    gate.await()
                    old.loadSpine(spineIndex)
                }
        }
        val reader = session()
        reader.open(blocked, null, 0)
        runCurrent()
        assertTrue(reader.isLoading)
        assertNull(reader.closeAndResolveLocator())
        reader.open(FakeProvider("New"), null, 0)
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        assertEquals("New", reader.currentWord?.text)
        assertFalse(reader.isLoading)
        reader.dispose()
    }

    @Test fun closeResolutionCannotRetargetAReopenedSession() = runTest {
        val gate = CompletableDeferred<Unit>()
        val old = FakeProvider("Old")
        val blocked = object : RsvpSpineProvider by old {
            override suspend fun resolveLocator(
                spineIndex: Int,
                blockIndex: Int,
                charOffset: Int,
                authoredOffset: Int?,
            ): Locator {
                gate.await()
                return old.resolveLocator(spineIndex, blockIndex, charOffset, authoredOffset)
            }
        }
        val reader = session()
        reader.open(blocked, null, 0)
        runCurrent()
        val closed = async { reader.closeAndResolveLocator() }
        runCurrent()
        reader.open(FakeProvider("New"), null, 0)
        runCurrent()
        gate.complete(Unit)
        assertNull(closed.await())
        assertTrue(reader.isOpen)
        assertEquals("New", reader.currentWord?.text)
        reader.dispose()
    }

    @Test fun transientFailureDoesNotPoisonCacheOrMarkBookEnd() = runTest {
        var failSecond = true
        val base = FakeProvider("One", "Two")
        val flaky = object : RsvpSpineProvider by base {
            override suspend fun loadSpine(spineIndex: Int): RsvpSpineLoadResult =
                if (spineIndex == 1 && failSecond) RsvpSpineLoadResult.Unavailable else base.loadSpine(spineIndex)
        }
        val reader = session(RsvpSettings(displayStyle = RsvpDisplayStyle.NORMAL, smartPunctuationPause = false))
        reader.open(flaky, null, 0)
        runCurrent()
        reader.play()
        advanceTimeBy(200)
        runCurrent()
        assertFalse(reader.isPlaying)
        assertFalse(reader.isAtBookEnd)
        assertEquals("One", reader.currentWord?.text)
        failSecond = false
        reader.play()
        advanceTimeBy(200)
        runCurrent()
        assertEquals("Two", reader.currentWord?.text)
        reader.dispose()
    }

    @Test fun closeWithSyncStaysOpenWhileResolvingAndIgnoresDuplicateClose() = runTest {
        val gate = CompletableDeferred<Unit>()
        val syncStarted = CompletableDeferred<Unit>()
        val base = FakeProvider("Alpha")
        val delayed = object : RsvpSpineProvider by base {
            override suspend fun resolveLocator(
                spineIndex: Int,
                blockIndex: Int,
                charOffset: Int,
                authoredOffset: Int?,
            ): Locator {
                gate.await()
                return base.resolveLocator(spineIndex, blockIndex, charOffset, authoredOffset)
            }
        }
        val reader = session()
        reader.open(delayed, null, 0)
        runCurrent()
        var syncCalls = 0
        val first = async {
            reader.closeWithSync {
                syncCalls++
                syncStarted.complete(Unit)
            }
        }
        runCurrent()
        assertTrue(reader.isOpen)
        assertTrue(reader.isClosing)
        val second = async { reader.closeWithSync { syncCalls++ } }
        runCurrent()
        second.await()
        gate.complete(Unit)
        syncStarted.await()
        first.await()
        assertEquals(1, syncCalls)
        assertFalse(reader.isOpen)
        assertFalse(reader.isClosing)
    }

    @Test fun openClearsLoadingWithoutWaitingForSlowBookProgress() = runTest {
        val progressGate = CompletableDeferred<Unit>()
        val base = FakeProvider("Alpha beta")
        val slowMeta = object : RsvpSpineProvider by base {
            override suspend fun progressFor(spineIndex: Int, authoredOffset: Int?, isBookEnd: Boolean): Float {
                progressGate.await()
                return 0.5f
            }
        }
        val reader = session()
        reader.open(slowMeta, null, 0)
        runCurrent()
        assertFalse(reader.isLoading)
        assertEquals("Alpha", reader.currentWord?.text)
        assertNull(reader.bookProgress)
        progressGate.complete(Unit)
        runCurrent()
        assertEquals(0.5f, reader.bookProgress)
        reader.dispose()
    }

    @Test fun initialUnavailableSetsFailureAndRetryRecovers() = runTest {
        var fail = true
        val base = FakeProvider("Recovered word")
        val flaky = object : RsvpSpineProvider by base {
            override suspend fun loadSpine(spineIndex: Int): RsvpSpineLoadResult =
                if (fail) RsvpSpineLoadResult.Unavailable else base.loadSpine(spineIndex)
        }
        val reader = session()
        reader.open(flaky, null, 0)
        runCurrent()
        assertFalse(reader.isLoading)
        assertFalse(reader.isEmptyBook)
        assertTrue(reader.isLoadFailed)
        reader.play()
        assertFalse(reader.isPlaying)
        fail = false
        reader.retryOpen()
        runCurrent()
        assertFalse(reader.isLoadFailed)
        assertEquals("Recovered", reader.currentWord?.text)
        reader.dispose()
    }

    @Test fun ignoresPlayAndStepWhileClosing() = runTest {
        val gate = CompletableDeferred<Unit>()
        val base = FakeProvider("Alpha beta")
        val delayed = object : RsvpSpineProvider by base {
            override suspend fun resolveLocator(
                spineIndex: Int,
                blockIndex: Int,
                charOffset: Int,
                authoredOffset: Int?,
            ): Locator {
                gate.await()
                return base.resolveLocator(spineIndex, blockIndex, charOffset, authoredOffset)
            }
        }
        val reader = session()
        reader.open(delayed, null, 0)
        runCurrent()
        val closing = async { reader.closeWithSync {} }
        runCurrent()
        assertTrue(reader.isClosing)
        reader.play()
        reader.stepWord(1)
        runCurrent()
        assertFalse(reader.isPlaying)
        assertEquals("Alpha", reader.currentWord?.text)
        gate.complete(Unit)
        closing.await()
        assertFalse(reader.isOpen)
        assertFalse(reader.isClosing)
    }

    @Test fun seekToAnchorMovesPausedCursorToNewPageWithoutResettingRamp() = runTest {
        val reader = session(
            RsvpSettings(
                wpm = 100, rampEnabled = true, rampTargetWpm = 900,
                rampDurationSeconds = 30, smartPunctuationPause = false,
            )
        )
        reader.open(FakeProvider("Alpha beta gamma", "Second page words"), null, 0)
        runCurrent()
        reader.play()
        advanceTimeBy(5_000)
        reader.pause()
        val rampBefore = reader.rampState
        val readBefore = reader.wordsReadInSession
        assertTrue(readBefore > 0)
        assertTrue(rampBefore.elapsedActiveMs > 0L)

        reader.seekToAnchor(Locator(1, 4, 27), 1)?.join()
        runCurrent()
        assertEquals(1, reader.currentSpineIndex)
        assertEquals("page", reader.currentWord?.text)
        assertEquals(rampBefore, reader.rampState)
        assertEquals(readBefore, reader.wordsReadInSession)

        reader.play()
        assertNull(reader.seekToAnchor(Locator(0, 4, 20), 0))
        assertEquals(1, reader.currentSpineIndex)
        reader.dispose()
    }

    @Test fun playTappedDuringSeekStartsFromNewPage() = runTest {
        val gate = CompletableDeferred<Unit>()
        val base = FakeProvider("First chapter", "Second chapter")
        val delayed = object : RsvpSpineProvider by base {
            override suspend fun loadSpine(spineIndex: Int): RsvpSpineLoadResult {
                if (spineIndex == 1) gate.await()
                return base.loadSpine(spineIndex)
            }
        }
        val reader = session(RsvpSettings(smartPunctuationPause = false))
        reader.open(delayed, null, 0)
        runCurrent()
        assertEquals("First", reader.currentWord?.text)

        val seek = reader.seekToAnchor(null, 1)
        runCurrent()
        reader.play()
        assertFalse(reader.isPlaying)
        gate.complete(Unit)
        seek?.join()
        runCurrent()
        assertEquals(1, reader.currentSpineIndex)
        assertEquals("Second", reader.currentWord?.text)
        assertTrue(reader.isPlaying)
        reader.dispose()
    }

    @Test fun seekToAnchorWithContinuePlayingJumpsWhilePlayingAndResumes() = runTest {
        val reader = session(RsvpSettings(smartPunctuationPause = false))
        reader.open(FakeProvider("Alpha beta gamma", "Second page words"), null, 0)
        runCurrent()
        reader.play()
        assertTrue(reader.isPlaying)

        reader.seekToAnchor(Locator(1, 4, 27), 1, continuePlaying = true)?.join()
        runCurrent()
        assertEquals(1, reader.currentSpineIndex)
        assertEquals("page", reader.currentWord?.text)
        assertTrue(reader.isPlaying)
        reader.dispose()
    }

    @Test fun seekToAnchorWithContinuePlayingKeepsIsPlayingTrueDuringSeek() = runTest {
        val gate = CompletableDeferred<Unit>()
        val base = FakeProvider("Alpha beta", "Second page words")
        val delayed = object : RsvpSpineProvider by base {
            override suspend fun loadSpine(spineIndex: Int): RsvpSpineLoadResult {
                if (spineIndex == 1) gate.await()
                return base.loadSpine(spineIndex)
            }
        }
        val reader = session(RsvpSettings(wpm = 300, smartPunctuationPause = false))
        reader.open(delayed, null, 0)
        runCurrent()
        reader.play()
        assertTrue(reader.isPlaying)

        val seek = reader.seekToAnchor(Locator(1, 4, 20), 1, continuePlaying = true)
        runCurrent()
        assertTrue(reader.isPlaying)

        gate.complete(Unit)
        seek?.join()
        runCurrent()
        assertEquals(1, reader.currentSpineIndex)
        assertEquals("Second", reader.currentWord?.text)
        assertTrue(reader.isPlaying)

        advanceTimeBy(200)
        runCurrent()
        assertEquals("page", reader.currentWord?.text)
        reader.dispose()
    }

    private fun TestScope.session(
        settings: RsvpSettings = RsvpSettings(),
        persist: (RsvpSettings) -> Unit = {},
        delayFn: suspend (Long) -> Unit = { delay(it) },
    ) = RsvpSession(settings, persist, this, StandardTestDispatcher(testScheduler), delayFn)

    private class FakeProvider(vararg texts: String) : RsvpSpineProvider {
        private val spines = texts.mapIndexed { index, text ->
            RsvpSpineData(index, tokenizeBlocks(index, listOf(RsvpSourceBlock(4, text, 20, 100))), "Source $index")
        }
        override val spineCount get() = spines.size
        var resolvedAuthoredOffset: Int? = null

        override suspend fun loadSpine(spineIndex: Int): RsvpSpineLoadResult =
            spines.getOrNull(spineIndex)?.let(RsvpSpineLoadResult::Loaded) ?: RsvpSpineLoadResult.Unavailable
        override suspend fun captureAuthoredOffset(locator: Locator) = locator.charOffset + 80
        override suspend fun resolveLocator(spineIndex: Int, blockIndex: Int, charOffset: Int, authoredOffset: Int?): Locator {
            resolvedAuthoredOffset = authoredOffset
            return Locator(spineIndex, blockIndex, charOffset)
        }
        override suspend fun titleFor(spineIndex: Int, authoredOffset: Int?) = "Source $spineIndex at $authoredOffset"
        override suspend fun progressFor(spineIndex: Int, authoredOffset: Int?, isBookEnd: Boolean) =
            if (isBookEnd) 1f else spineIndex.toFloat() / spineCount
    }
}
