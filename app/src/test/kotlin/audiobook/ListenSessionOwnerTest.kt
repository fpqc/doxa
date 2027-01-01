package io.github.fpqc.doxa.audiobook

import io.github.fpqc.doxa.FileType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenSessionOwnerTest {
    private fun book(id: String) = ListeningBook(id, id, null, null, FileType.EPUB, emptyList())
    private fun progress(id: String) = BookTtsListeningProgressEntity(bookId = id)

    @Test fun cancelledSwitchKeepsOldSourceEvenIfCheckpointFinishesLate() = runTest {
        val owner = ListenSessionOwner { Any() }
        val original = owner.repositoryFor("a")
        val cursor = progress("a")
        owner.commit(original, book("a"), cursor) {}
        val candidate = owner.repositoryFor("b")
        assertNotSame(original, candidate)
        assertSame(original, owner.repositoryFor("a"))

        val release = CompletableDeferred<Unit>()
        val starts = mutableListOf<String>()
        val switching = launch {
            owner.commit(candidate, book("b"), progress("b")) {
                withContext(NonCancellable) { release.await() }
            }
            starts += "b"
        }
        testScheduler.runCurrent()
        assertSame(cursor, owner.active?.progress)
        switching.cancel()
        release.complete(Unit)
        switching.join()
        assertTrue(starts.isEmpty())
        assertSame(original, owner.repositoryFor("a"))
        assertSame(cursor, owner.active?.progress)
    }

    @Test fun failedAndSuccessfulHandoffsPublishOnlyCompleteSessions() = runTest {
        val owner = ListenSessionOwner { Any() }
        val original = owner.repositoryFor("a")
        owner.commit(original, book("a"), progress("a")) {}
        val candidate = owner.repositoryFor("b")
        val failed = runCatching {
            owner.commit(candidate, book("b"), progress("b")) { error("save failed") }
        }
        assertEquals("save failed", failed.exceptionOrNull()?.message)
        assertSame(original, owner.repositoryFor("a"))
        val cursor = progress("b")
        owner.commit(candidate, book("b"), cursor) {
            assertSame(cursor, it)
            assertSame(original, owner.repositoryFor("a"))
        }
        assertSame(candidate, owner.repositoryFor("b"))
        assertEquals("b", owner.active?.book?.bookId)
        assertSame(cursor, owner.active?.progress)
        assertNotSame(original, owner.repositoryFor("a"))
    }
}
