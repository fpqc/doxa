package io.github.fpqc.doxa

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ExternalOpenLifetimeTest {
    private val reader = MutableStateFlow(ReaderScreenState())
    private val opens = PendingReaderOpens(reader)

    @Test fun delayedProviderCannotOpenOrClearAnotherTemporaryImport() = runTest {
        val first = opens.beginImport(temporary = true)
        val release = CompletableDeferred<Unit>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            release.await()
            assertFalse(first.finishImport("stale provider error"))
        }
        val second = opens.beginImport(temporary = true)
        release.complete(Unit)
        job.join()
        assertTrue(reader.value.isLoading)
        assertTrue(reader.value.isTemporaryExternalOpen)
        assertNull(reader.value.errorMessage)
        assertTrue(second.finishImport("provider failed"))
        assertFalse(reader.value.isLoading)
        assertFalse(reader.value.isTemporaryExternalOpen)
        assertEquals("provider failed", reader.value.errorMessage)
        assertFalse(second.finishImport())
    }

    @Test fun searchSupersedesPendingIntentWithoutLeavingTemporarySpinner() {
        val intent = opens.beginImport(temporary = true)
        val search = opens.begin()
        assertFalse(reader.value.isLoading)
        assertFalse(reader.value.isTemporaryExternalOpen)
        assertFalse(intent.finishImport())
        assertTrue(search.isCurrent())
    }

    @Test fun cancelledImportKeepsLiveReaderLoadingAndDoesNotRestoreStartup() {
        reader.value = startReaderSession(reader.value, "active", FileType.EPUB)
        val pending = opens.beginImport(temporary = false)
        assertTrue(pending.finishImport())
        assertTrue(reader.value.isLoading)
        assertFalse(opens.startup.isCurrent())
        assertEquals("active", reader.value.selectedBookId)
    }

    @Test fun closeInvalidatesTemporaryImportAndDelayedRecentLookup() = runTest {
        val first = opens.beginImport(temporary = true)
        opens.close()
        assertFalse(first.finishImport("late"))
        assertFalse(reader.value.isTemporaryExternalOpen)
        val recent = opens.begin()
        assertNull(recent.resolve({ opens.close(); "uri" }) { error("stale") })
        assertNull(reader.value.errorMessage)
    }
}
