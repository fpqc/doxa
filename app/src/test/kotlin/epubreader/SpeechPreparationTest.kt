package io.github.fpqc.doxa.epubreader

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class SpeechPreparationTest {
    @Test fun explicitStartJumpsOnceToTheFirstReadableSpread() = runBlocking {
        val jumps = mutableListOf<Int>()
        val read = { spread: Int -> if (spread == 3) 7 else null }
        assertEquals(7, speechLanding(1, 6, true, { true }, { read(it) }, { jumps.add(it) }))
        assertNull(speechLanding(1, 6, false, { true }, { read(it) }, { jumps.add(it) }))
        assertNull(speechLanding(4, 6, true, { true }, { read(it) }, { jumps.add(it) }))
        assertEquals(7, speechLanding(3, 6, true, { true }, { read(it) }, { jumps.add(it) }))
        assertEquals(listOf(3), jumps)
    }

    @Test fun aSupersededStartCannotJumpOrPlay() = runBlocking {
        var active = true
        assertNull(speechLanding(0, 3, true, { active },
            { if (it == 0) null else { active = false; 1 } }, { fail() }))
        active = true
        assertNull(speechLanding(0, 3, true, { active },
            { if (it == 0) null else 1 }, { active = false }))
    }

    @Test fun coverAndRapidTurnsShareWorkButOnlyTheCurrentRequestCanPlay() = runBlocking {
        val result = CompletableDeferred<Int>()
        var builds = 0
        val prep = SpeechPreparation(this) { builds++; result.await() }
        var token = 1
        val cover = async(start = CoroutineStart.UNDISPATCHED) { prep.await { token == 1 } }
        token = 2
        val page = async(start = CoroutineStart.UNDISPATCHED) { prep.await { token == 2 } }
        result.complete(42)
        assertNull(cover.await())
        assertEquals(42, page.await())
        assertEquals(42, prep.await { true })
        assertEquals(1, builds)
    }

    @Test fun adjacentSpeechCrossesSilentFilesButNeverGuessesAtMissingBindings() = runBlocking {
        val text = listOf(io.github.fpqc.doxa.paginatedreader.TtsChunk("ok", "", 0))
        for (direction in listOf(1, -1)) {
            val request = io.github.fpqc.doxa.tts.SpeechNeighbour(if (direction == 1) 0 else 3, direction)
            val visits = mutableListOf<Int>()
            assertEquals(text, adjacentSpeech(request, 4, { true }) {
                visits.add(it)
                if (it in 1..2) emptyList() else text
            })
            assertEquals(if (direction == 1) listOf(1,2,3) else listOf(2,1,0), visits)
            assertNull(adjacentSpeech(request, 4, { true }) { if (it in 1..2) null else text })
            var live = true
            assertNull(adjacentSpeech(request, 4, { live }) { live = false; text })
        }
    }

    @Test fun failedPreparationCanRetry() = runBlocking {
        var attempts = 0
        val prep = SpeechPreparation(this) { if (++attempts == 1) null else 7 }
        assertNull(prep.await { false })
        assertNull(prep.await { true })
        assertEquals(7, prep.await { true })
    }
}
