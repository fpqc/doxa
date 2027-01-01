package io.github.fpqc.doxa.shared.ui

import io.github.fpqc.doxa.shared.AudiobookSeekWindow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AudiobookScrubTest {
    @Test fun crossingChapterDuringDragDoesNotMoveTheSeekWindow() {
        val scrub = AudiobookScrub()
        scrub.move(AudiobookSeekWindow(1000, 3000, 1), 1900f)
        scrub.move(AudiobookSeekWindow(3000, 7000, 2), 500f)
        assertEquals(1500L, scrub.finish())
        assertNull(scrub.finish())
        assertNull(scrub.drag)
    }
}
