package io.github.fpqc.doxa.tts

import android.os.Bundle
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TtsControllerThreadingTest {
    @Test fun turningAcrossAPictureNeverPairsNewTextWithThePreviousSource() {
        val session = Bundle().apply {
            putBoolean("bookStream", true)
            putInt("currentChunkIndex", 30)
            putInt("chapterIndex", 2)
            putString("sourceCfi", "/4/8")
            putInt("startOffset", 42)
            putString("streamText", "Last sentence")
        }
        assertEquals(StreamPosition(2, "/4/8", 42, "Last sentence"), session.streamPosition())
        // The media item may already be at /4/2 while the service is still loading.
        session.putInt("chapterIndex", 4)
        session.putInt("currentChunkIndex", -1)
        assertNull(session.streamPosition())
        session.putInt("currentChunkIndex", 31)
        session.putString("sourceCfi", "/4/2")
        session.putInt("startOffset", 0)
        session.putString("streamText", "Next heading")
        assertEquals(StreamPosition(4, "/4/2", 0, "Next heading"), session.streamPosition())
        session.remove("chapterIndex")
        assertNull(session.streamPosition())
    }


    @Test
    fun `media controller is pinned to main application looper`() {
        assertSame(Looper.getMainLooper(), ttsControllerApplicationLooper())
    }
}