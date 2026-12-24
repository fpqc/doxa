package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.toBackgroundHighlight
import io.github.fpqc.doxa.shared.reader.RsvpSettings
import io.github.fpqc.doxa.shared.reader.RsvpWord
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RsvpResumeStateTest {
    private val resume = RsvpResumeState()
    private val word = RsvpWord("Alpha", 1, 0, 4, 20, 25)
    private val resolved = Locator(0, 4, 17)

    @Test fun alignsBothEndsAndConsumesTheExactLocatorOnce() {
        resume.arm(word, resolved)
        assertEquals(word.copy(charOffset = 17, charEnd = 22), resume.stoppedWord)
        assertSame(resolved, resume.consumeForTts())
        assertNull(resume.stoppedWord)
        assertNull(resume.stoppedLocator)
        assertNull(resume.consumeForTts())
    }

    @Test fun otherBlocksAndChaptersDoNotShiftTheWord() {
        for (other in listOf(Locator(1, 4, 12), Locator(0, 5, 12))) {
            resume.arm(word, other)
            assertSame(word, resume.stoppedWord)
            assertSame(other, resume.stoppedLocator)
        }
    }

    @Test fun handlesPartialPositionsAndClearsStaleState() {
        resume.arm(word, null)
        assertEquals(Locator(0, 4, 20), resume.stoppedLocator)
        resume.arm(null, resolved)
        assertNull(resume.stoppedWord)
        assertSame(resolved, resume.stoppedLocator)
        resume.arm(null, null)
        assertNull(resume.stoppedLocator)
        resume.arm(word, resolved)
        resume.clear()
        assertNull(resume.stoppedWord)
        assertNull(resume.stoppedLocator)
    }

    @Test fun liveWordOverridesStoppedHighlightUntilClose() = runTest {
        val session = RsvpSession(RsvpSettings(), {}, this, StandardTestDispatcher(testScheduler))
        val provider = object : RsvpSpineProvider {
            override val spineCount = 1
            override suspend fun loadSpine(spineIndex: Int) =
                RsvpSpineLoadResult.Loaded(RsvpSpineData(0, listOf(word), null))
            override suspend fun captureAuthoredOffset(locator: Locator) = null
            override suspend fun resolveLocator(
                spineIndex: Int, blockIndex: Int, charOffset: Int, authoredOffset: Int?,
            ) = resolved
            override suspend fun titleFor(spineIndex: Int, authoredOffset: Int?) = null
            override suspend fun progressFor(spineIndex: Int, authoredOffset: Int?, isBookEnd: Boolean) = null
        }
        suspend fun close(tts: Boolean) = finishRsvpClose(
            session, resume, false, { null }, null, { _, _ -> false }, {}, {}, continueWithTts = tts,
        )

        resume.arm(word, resolved)
        session.open(provider, null, 0)
        assertNull(resume.activeHighlight(session))
        runCurrent()
        assertEquals(word.toBackgroundHighlight(), resume.activeHighlight(session))
        assertEquals(resolved, close(false))
        assertEquals(word.copy(charOffset = 17, charEnd = 22).toBackgroundHighlight(true), resume.activeHighlight(session))
        session.open(provider, null, 0)
        runCurrent()
        assertEquals(resolved, close(true))
        assertNull(resume.activeHighlight(session))
        assertNull(resume.stoppedLocator)
    }

    @Test fun disablingTrackWordHidesHighlightButKeepsTtsResumeLocator() = runTest {
        val session = RsvpSession(
            RsvpSettings(trackWordInBackground = false), {}, this, StandardTestDispatcher(testScheduler)
        )
        val provider = object : RsvpSpineProvider {
            override val spineCount = 1
            override suspend fun loadSpine(spineIndex: Int) =
                RsvpSpineLoadResult.Loaded(RsvpSpineData(0, listOf(word), null))
            override suspend fun captureAuthoredOffset(locator: Locator) = null
            override suspend fun resolveLocator(
                spineIndex: Int, blockIndex: Int, charOffset: Int, authoredOffset: Int?,
            ) = resolved
            override suspend fun titleFor(spineIndex: Int, authoredOffset: Int?) = null
            override suspend fun progressFor(spineIndex: Int, authoredOffset: Int?, isBookEnd: Boolean) = null
        }
        session.open(provider, null, 0)
        runCurrent()
        assertNull(resume.activeHighlight(session))
        finishRsvpClose(
            session, resume, false, { null }, null, { _, _ -> false }, {}, {}, continueWithTts = false,
        )
        assertNull(resume.activeHighlight(session))
        assertSame(resolved, resume.consumeForTts())
    }

    @Test fun flipPageWhileRsvpPausedTurnsPageAndRetargetsSession() = runTest {
        val session = RsvpSession(RsvpSettings(), {}, this, StandardTestDispatcher(testScheduler))
        val provider = object : RsvpSpineProvider {
            override val spineCount = 3
            override suspend fun loadSpine(spineIndex: Int) = RsvpSpineLoadResult.Loaded(
                RsvpSpineData(
                    spineIndex,
                    listOf(RsvpWord("Spine$spineIndex", 0, spineIndex, 0, 0, 6)),
                    "S$spineIndex",
                )
            )
            override suspend fun captureAuthoredOffset(locator: Locator) = null
            override suspend fun resolveLocator(
                spineIndex: Int, blockIndex: Int, charOffset: Int, authoredOffset: Int?,
            ) = Locator(spineIndex, blockIndex, charOffset)
            override suspend fun titleFor(spineIndex: Int, authoredOffset: Int?) = "S$spineIndex"
            override suspend fun progressFor(spineIndex: Int, authoredOffset: Int?, isBookEnd: Boolean) = 0f
        }
        var spread = 0
        val turnedTo = mutableListOf<Int>()
        val inFlightLog = mutableListOf<Boolean>()
        suspend fun flip(delta: Int) = flipPageWhileRsvpPaused(
            delta = delta,
            session = session,
            isNativeVerticalMode = false,
            paginator = null,
            currentSpread = { spread },
            spreadCount = { 3 },
            spreadToBookPage = { it },
            isTwoPageSpread = false,
            turnReaderPage = { target, _ ->
                turnedTo += target
                spread = target
            },
            currentVerticalPage = { 0 },
            verticalPageCount = { 0 },
            scrollVerticalToPage = {},
            currentVerticalLocator = { null },
            currentChapterIndex = { spread },
            onFlipInFlightChanged = { inFlightLog += it },
        )

        session.open(provider, null, 0)
        runCurrent()
        assertEquals("Spine0", session.currentWord?.text)

        assertFalse(flip(-1))
        assertTrue(turnedTo.isEmpty())

        assertTrue(flip(1))
        runCurrent()
        assertEquals(1, spread)
        assertEquals("Spine1", session.currentWord?.text)
        assertEquals(listOf(true, false), inFlightLog)

        assertTrue(flip(-1))
        runCurrent()
        assertEquals(0, spread)
        assertEquals("Spine0", session.currentWord?.text)

        session.play()
        assertFalse(flip(1))
        assertEquals(0, spread)
        assertEquals(listOf(1, 0), turnedTo)
        session.dispose()
    }

    @Test fun resolveOverviewPlayTargetPageOnlyRetargetsChangedUnheldSyncedSpread() {
        val spreadToBookPage: (Int) -> Int = { it * 2 }
        assertNull(
            resolveOverviewPlayTargetPage(
                syncEnabled = false, isHeld = false, ttsSpread = 2, settledSpread = 5,
                spreadToBookPage = spreadToBookPage,
            )
        )
        assertNull(
            resolveOverviewPlayTargetPage(
                syncEnabled = true, isHeld = true, ttsSpread = 2, settledSpread = 5,
                spreadToBookPage = spreadToBookPage,
            )
        )
        assertNull(
            resolveOverviewPlayTargetPage(
                syncEnabled = true, isHeld = false, ttsSpread = null, settledSpread = 5,
                spreadToBookPage = spreadToBookPage,
            )
        )
        assertNull(
            resolveOverviewPlayTargetPage(
                syncEnabled = true, isHeld = false, ttsSpread = 5, settledSpread = 5,
                spreadToBookPage = spreadToBookPage,
            )
        )
        assertEquals(
            10,
            resolveOverviewPlayTargetPage(
                syncEnabled = true, isHeld = false, ttsSpread = 2, settledSpread = 5,
                spreadToBookPage = spreadToBookPage,
            )
        )
    }
}
