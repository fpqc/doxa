package com.aryan.reader.epubreader

import android.webkit.ValueCallback
import com.aryan.reader.paginatedreader.TtsChunk
import com.aryan.reader.tts.ReaderSpeechRequests
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class EpubWebSpeechTest {
    private val chunks = listOf(TtsChunk("one", "/2", 0), TtsChunk("two", "/4", 4))

    @Test
    fun replacementReleasesAWaitForAnotherChapterWithoutQueryingIt() = runTest {
        val view = mockk<InteractiveWebView>(relaxed = true)
        every { view.speechDocumentChapter } returns 2
        val request = ReaderSpeechRequests.next()
        val answers = mutableListOf<Int?>()
        val wait = launch { requestWebSpeechChunk(3, request, chunks, { view }) { answers.add(it) } }
        runCurrent()
        assertTrue(answers.isEmpty())
        ReaderSpeechRequests.invalidate()
        wait.join()
        assertEquals(listOf(null), answers)
        verify(exactly = 0) { view.evaluateJavascript(any(), any()) }
    }

    @Test
    fun obsoleteReplyCannotStartANewSessionOrReachAReplacementView() = runTest {
        val view = mockk<InteractiveWebView>(relaxed = true)
        every { view.speechDocumentChapter } returns 3
        val reply = slot<ValueCallback<String>>()
        every { view.evaluateJavascript(any(), capture(reply)) } returns Unit
        val answers = mutableListOf<Int?>()
        var current: InteractiveWebView? = view
        suspend fun query() {
            requestWebSpeechChunk(3, ReaderSpeechRequests.next(), chunks, { current }) { answers.add(it) }
        }
        query()
        val obsolete = reply.captured
        query()
        reply.captured.onReceiveValue("1")
        obsolete.onReceiveValue("0")
        query()
        current = null
        reply.captured.onReceiveValue("1")
        assertEquals(listOf(1, null, null), answers)
    }

    @Test
    fun invalidIndicesAndEmptyChaptersFinishWithoutSpeech() = runTest {
        val view = mockk<InteractiveWebView>(relaxed = true)
        every { view.speechDocumentChapter } returns 3
        val reply = slot<ValueCallback<String>>()
        every { view.evaluateJavascript(any(), capture(reply)) } returns Unit
        val answers = mutableListOf<Int?>()
        requestWebSpeechChunk(3, ReaderSpeechRequests.next(), emptyList(), { view }) { answers.add(it) }
        for (result in listOf("null", "-1", "2")) {
            requestWebSpeechChunk(3, ReaderSpeechRequests.next(), chunks, { view }) { answers.add(it) }
            reply.captured.onReceiveValue(result)
        }
        assertEquals(List(4) { null }, answers)
    }

    @Test
    fun onlyAcceptedGesturesSupersedePendingWorkAndDisposalDetaches() = runTest {
        val view = mockk<InteractiveWebView>(relaxed = true)
        val target = slot<(Int, Boolean) -> Unit>()
        every { view.setSpeechSync(any(), capture(target)) } returns Unit
        val valid = mutableListOf<() -> Boolean>()
        val job = launch {
            view.trackSpeechGestures(chunks, accept = { held -> held }) { _, _, current ->
                valid.add(current)
            }
        }
        runCurrent()
        target.captured(0, true)
        target.captured(1, false)
        target.captured(-1, true)
        assertTrue(valid.single()())
        target.captured(1, true)
        assertFalse(valid.first()())
        assertTrue(valid.last()())
        job.cancelAndJoin()
        assertFalse(valid.last()())
        verify(exactly = 1) { view.setSpeechSync(null, null) }
    }
}
