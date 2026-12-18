package com.aryan.reader.tts

import android.os.Binder
import android.os.Bundle
import android.os.Parcel
import com.aryan.reader.paginatedreader.TtsChunk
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
