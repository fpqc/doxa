package io.github.fpqc.doxa.epubreader

import org.junit.Assert.*
import org.junit.Test

class EpubSpeechStartsTest {
    @Test fun selectionKeepsItsSourceAcrossPermissionAndViewportChanges() {
        var chapter = 2
        val target = selectedSpeechPassage("cfi", 17, null, false) { chapter }
        var submitted: SpeechPosition.Passage? = null
        val permission = PendingSpeechPermission()
        permission.queue { submitted = target }
        chapter = 6
        permission.complete()
        assertEquals(SpeechPosition.Passage(2, "cfi", 17, false), submitted)
        assertEquals(6, selectedSpeechPassage("next", 3, null, false) { chapter }?.chapter)
    }

    @Test fun explicitSourcesWinAndWholeChunksNeverGuessAChapter() {
        for (whole in listOf(true, false)) {
            assertEquals(SpeechPosition.Passage(0, "cfi", 8, whole),
                selectedSpeechPassage("cfi", 8, 0, whole) { error("already have chapter") })
        }
        assertNull(selectedSpeechPassage("cfi", 8, null, true) { error("no fallback for Sync") })
        assertNull(selectedSpeechPassage("cfi", 8, null, false) { null })
    }
}
