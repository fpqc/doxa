package io.github.fpqc.doxa.paginatedreader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechChapterTest {
    @Test fun pausedPassageCannotPaintOrFollowAnIdenticalBlockAcrossAnIllustration() {
        assertTrue(speechMatchesChapter(0, 0))
        assertFalse(speechMatchesChapter(0, 1))
        assertFalse(speechMatchesChapter(0, 2))
        assertFalse(speechMatchesChapter(0, null))
        assertTrue(speechMatchesChapter(2, 2))
        assertFalse(speechMatchesChapter(2, 0))
    }

    @Test fun unscopedMediaOverlayKeepsItsOwnMatchingRules() {
        assertTrue(speechMatchesChapter(null, 2))
    }
}
