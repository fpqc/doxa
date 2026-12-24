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
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
}
