package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.mutableStateOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubSpeechFollowTest {
    private val saved = mutableStateOf(SpeechViewport.Attached)
    private val follow = EpubSpeechFollow(false, saved)

    @Test fun detachedAcrossResumeAndRecreationUntilExplicitReturn() {
        assertTrue(follow.followsPages(showBars = true))
        follow.restore()
        val stale = requireNotNull(follow.pending)
        follow.browse(active = true)
        assertFalse(stale.current)
        follow.resume()
        assertNull(follow.pending)
        val recreated = EpubSpeechFollow(false, saved)
        recreated.restore()
        assertFalse(recreated.follows)
        assertNull(recreated.pending)
        recreated.returnToSpeech()
        assertTrue(requireNotNull(recreated.pending).current)
        assertFalse(recreated.syncState.value)
        assertTrue(recreated.followsPages(showBars = true))
    }

    @Test fun completionOnlyConsumesItsOwnAttemptAndRestoreHappensOnce() {
        follow.resume()
        val first = requireNotNull(follow.pending)
        follow.restore()
        assertTrue(first.current)
        follow.resume()
        val second = requireNotNull(follow.pending)
        assertFalse(first.current)
        first.finish()
        assertTrue(second.current)
        second.finish()
        follow.restore()
        assertNull(follow.pending)
    }

    @Test fun syncKeepsAttachmentButHoldsPageFollowUnderControls() {
        follow.browse(active = false)
        assertTrue(follow.follows)
        follow.browse(active = true)
        follow.sync(true)
        val locate = requireNotNull(follow.pending)
        assertEquals(EpubSpeechFollow.Reason.Overlay, locate.reason)
        follow.browse(active = true)
        assertTrue(locate.current)
        assertFalse(follow.followsPages(showBars = true))
        assertTrue(follow.followsPages(showBars = false))
        follow.cancel()
        assertFalse(locate.current)
        follow.sync(false)
        assertTrue(follow.followsPages(showBars = true))
        assertNull(follow.pending)
    }
}
