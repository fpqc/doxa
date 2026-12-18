package io.github.fpqc.doxa.tts

import android.os.Binder
import android.os.Bundle
import android.os.Parcel
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SpeechInputTest {
    @Test fun largeStartKeepsOneLocalReferenceAcrossParcel() {
        val chunks = MutableList(20000) { TtsChunk("x".repeat(100), "cfi-$it", it) }
        val input = SpeechInput(chunks)
        chunks.clear()
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(Bundle().apply { speechInput = input })
            assertTrue(parcel.dataSize() < 4096)
            parcel.setDataPosition(0)
            val restored = requireNotNull(parcel.readBundle()?.speechInput)
            assertSame(input, restored)
            assertEquals(19999, restored.units.last().startOffsetInSource)
        } finally {
            parcel.recycle()
        }
    }

    @Test fun skipPublishesTheDestinationSourceWithReusedCfi() {
        val first = TtsChunk("One", "/4", 0, sentenceId = 0, sectionTitle = "Opening")
        val last = TtsChunk("Last", "/4", 0, sentenceId = 3L shl 32, sectionTitle = "Closing")
        val active = TtsPlaybackManager.TtsState().atUnit(last)
        assertTrue(active.bookStream)
        assertEquals(3, active.chapterIndex)
        val units = listOf(first, last)
        val before = active.atUnit(units[resolveTtsChunkSkipTarget(1, units.size, -1)!!])
        assertEquals(0, before.chapterIndex)
        assertEquals("Opening", before.chapterTitle)
        assertNull(resolveTtsChunkSkipTarget(0, units.size, -1))
        assertSame(before, before.atUnit(TtsChunk("PDF", "", 0)))
    }

    @Test fun replacementsAndBlankFallbackSurviveIndependentStarts() {
        val first = Bundle().apply {
            speechInput = SpeechInput(listOf(TtsChunk("Dr", "a", 5, spokenText = "Doctor")))
        }
        val second = Bundle().apply {
            speechInput = SpeechInput(listOf(TtsChunk("b", "b", 6, spokenText = " ")))
        }
        assertEquals("Doctor", first.speechInput!!.units.single().spokenText)
        assertEquals("b", second.speechInput!!.units.single().spokenText)
        assertNull(Bundle().speechInput)
        assertNull(Bundle().apply { putBinder("doxa.speech.input", Binder()) }.speechInput)
    }
}
