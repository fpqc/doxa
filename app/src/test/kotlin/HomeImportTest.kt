package io.github.fpqc.doxa

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class HomeImportTest {
    @Test fun mixedFilesPreservePickerOrderAndDuplicateAudioPrecedence() = runBlocking {
        val caller = Thread.currentThread()
        val input = listOf("b", "a", "d", "c", "a", "b", "c")
        val checked = mutableListOf<String>()
        val (audio, books) = classifyHomeDocuments(input) {
            assertNotSame(caller, Thread.currentThread())
            checked.add(it)
            it == "c" || (it == "a" && checked.size == 5)
        }
        assertSame(caller, Thread.currentThread())
        assertEquals(input, checked)
        assertEquals(listOf("c", "a", "c"), audio)
        assertEquals(listOf("b", "d", "b"), books)
    }

    @Test fun emptyAndHomogeneousBatchesStayOnTheirOriginalRoutes() = runBlocking {
        val rows = listOf(2, 1, 1)
        val none = emptyList<Int>()
        assertEquals(none to none, classifyHomeDocuments(none) { error("no files") })
        assertEquals(rows to none, classifyHomeDocuments(rows) { true })
        assertEquals(none to rows, classifyHomeDocuments(rows) { false })
    }

    @Test fun failedProbeDoesNotPublishAPartialBatch() = runBlocking {
        val failure = SecurityException("provider unavailable")
        val result = runCatching {
            classifyHomeDocuments(listOf(1, 2)) { if (it == 2) throw failure else true }
        }
        assertEquals(failure.javaClass, result.exceptionOrNull()?.javaClass)
        assertEquals(failure.message, result.exceptionOrNull()?.message)
    }

    @Test fun mixedBatchDoesNotScanAllAudioEntriesForEachBook() = runBlocking {
        var comparisons = 0
        class Entry(val id: Int) {
            override fun hashCode() = id
            override fun equals(other: Any?): Boolean {
                comparisons++
                return other is Entry && other.id == id
            }
        }
        val input = List(1000) { Entry(it) }
        val (audio, books) = classifyHomeDocuments(input) { it.id % 2 == 0 }
        assertEquals(500, audio.size)
        assertEquals(500, books.size)
        org.junit.Assert.assertTrue(comparisons <= input.size)
    }

    @Test fun leavingTheScreenStopsFurtherProviderReadsAndPublication() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val checked = mutableListOf<Int>()
        var published = false
        val job = launch {
            classifyHomeDocuments(listOf(1, 2)) {
                checked.add(it)
                entered.complete(Unit)
                check(release.await(10, TimeUnit.SECONDS))
                true
            }
            published = true
        }
        try {
            withTimeout(5_000) { entered.await() }
            job.cancel()
        } finally {
            release.countDown()
        }
        job.join()
        assertEquals(listOf(1), checked)
        assertFalse(published)
    }
}
