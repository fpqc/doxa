package io.github.fpqc.doxa.audiobook

import io.github.fpqc.doxa.FileType
import io.github.fpqc.doxa.shared.SharedListenMediaOverlayInfo
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ListenPreparationTest {
    private fun book(id: String, narrated: Boolean = true) = ListeningBook(
        id, id, null, null, FileType.EPUB, emptyList(),
        mediaOverlay = SharedListenMediaOverlayInfo(hasNarration = narrated),
    )

    @Test fun slowProbeCannotPublishOrAutoStartAfterSwitchEvenWhenReturningToSameBook() = runTest {
        val release = CompletableDeferred<Unit>()
        var probes = 0
        val selected = mutableListOf<PreparedListenBook>()
        val open = ListenPreparation({ book(it) }, { BookTtsListeningProgressEntity(bookId = it) }) { id ->
            val n = ++probes
            if (n == 1) withContext(NonCancellable) { release.await() }
            File("$id-$n")
        }
        val first = open.open(this, "a", { throw it }) { error("stale start") }
        testScheduler.runCurrent()
        open.open(this, "b", { throw it }) { selected += it }
        first.cancel()
        testScheduler.runCurrent()
        open.open(this, "a", { throw it }) { selected += it }
        testScheduler.runCurrent()
        release.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("b", "a"), selected.map { it.book.bookId })
        assertEquals(listOf("b", "a"), selected.map { it.progress?.bookId })
        assertEquals(listOf(File("b-2"), File("a-3")), selected.map { it.archive })
    }

    @Test fun dismissalSuppressesLateErrorsButActiveFailuresCanRetry() = runTest {
        val release = CompletableDeferred<Unit>()
        var attempts = 0
        val events = mutableListOf<String>()
        val open = ListenPreparation({ book(it) }, { null }) {
            when (++attempts) {
                1 -> withContext(NonCancellable) { release.await(); error("stale") }
                2 -> error("active")
                else -> File(it)
            }
        }
        fun select() = open.open(this, "a", { events += it.message.orEmpty() }) { events += "ready" }
        val dismissed = select()
        testScheduler.runCurrent()
        dismissed.cancel()
        release.complete(Unit)
        testScheduler.advanceUntilIdle()
        select().join()
        select().join()
        assertEquals(listOf("active", "ready"), events)
    }

    @Test fun plainBookSkipsArchiveAndMissingArchiveCannotReusePreviousNarration() = runTest {
        val probes = mutableListOf<String>()
        val open = ListenPreparation({ book(it, it != "plain") }, { null }) {
            probes += it
            if (it == "narrated") File(it) else null
        }
        open.open(this, "narrated", { throw it }) { assertEquals(it.book.mediaOverlay, it.overlay) }.join()
        for (id in listOf("plain", "missing")) {
            open.open(this, id, { throw it }) {
                assertNull(it.archive)
                assertFalse(it.overlay.hasNarration)
            }.join()
        }
        assertEquals(listOf("narrated", "missing"), probes)
    }

    @Test fun sheetAndTranscriptReuseOneSourceWhileServiceKeepsItsOwnBook() = runTest {
        val sheet = ListenSourceCache<Any>()
        val service = ListenSourceCache<Any>()
        val release = CompletableDeferred<Unit>()
        val parsed = mutableListOf<String>()
        suspend fun load(id: String): Any {
            parsed += id
            release.await()
            return Any()
        }
        val first = async { sheet.source("a", ::load) }
        val second = async { sheet.source("a", ::load) }
        testScheduler.runCurrent()
        release.complete(Unit)
        assertSame(first.await(), second.await())
        assertEquals(listOf("a"), parsed)
        val playing = service.source("a", ::load)
        sheet.source("b", ::load)
        sheet.source("a", ::load)
        assertSame(playing, service.source("a", ::load))
        assertEquals(listOf("a", "a", "b", "a"), parsed)
    }
}
