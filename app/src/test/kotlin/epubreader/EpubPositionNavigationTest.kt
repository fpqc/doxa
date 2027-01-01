package io.github.fpqc.doxa.epubreader

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubPositionNavigationTest {
    private val navigation = EpubReaderNavigationState()

    @Test fun cancelledSpeechScrollReleasesTheAnchorAndIndicator() = runTest {
        val speech = launch(start = CoroutineStart.UNDISPATCHED) {
            navigation.navigatingToPosition { awaitCancellation() }
        }
        assertTrue(navigation.isNavigatingToPosition)
        speech.cancelAndJoin()
        assertFalse(navigation.isNavigatingToPosition)
    }

    @Test fun olderScrollCleanupCannotReleaseANewerAnchor() = runTest {
        val speech = launch(start = CoroutineStart.UNDISPATCHED) {
            navigation.navigatingToPosition { awaitCancellation() }
        }
        navigation.navigatingToPosition {
            speech.cancelAndJoin()
            assertTrue(navigation.isNavigatingToPosition)
        }
        assertFalse(navigation.isNavigatingToPosition)
    }

    @Test fun verticalSavedJumpDoesNotClaimOrClearAPagedAnchor() {
        navigation.navigatingToPosition(paged = false) { assertFalse(navigation.isNavigatingToPosition) }
        navigation.navigatingToPosition {
            navigation.navigatingToPosition(paged = false) { assertTrue(navigation.isNavigatingToPosition) }
            assertTrue(navigation.isNavigatingToPosition)
        }
        assertFalse(navigation.isNavigatingToPosition)
    }
}
