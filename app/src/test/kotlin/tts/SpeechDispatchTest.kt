package io.github.fpqc.doxa.tts

import io.github.fpqc.doxa.paginatedreader.SpeechRange
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import io.github.fpqc.doxa.shared.ReaderTtsReplacementPreferences
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class SpeechDispatchTest {
    private fun unit(start: Int, text: String) = TtsChunk(text, "x", start, sentenceId = 0L,
        visibleOffset = start, authored = SpeechRange(start, start + text.length, null))
    private val a = unit(0, "Alpha")
    private val b = unit(5, "Bravo")
    private val c = unit(10, "Charlie")
    private val dispatch = SpeechDispatch("one", emptySet())
    private fun update(vararg units: TtsChunk) =
        SpeechDispatch.Update(units.toList(), ReaderTtsReplacementPreferences())

    @Test fun readyDocumentPlaysWhileTheBookLoadsAndJoinsInBothDirections() = runBlocking {
        val signal = kotlinx.coroutines.CompletableDeferred<SpeechDispatch.Update?>()
        val here = a.copy(sentenceId = 1L shl 32)
        val next = b.copy(sentenceId = (1L shl 32) + 5)
        val after = c.copy(sentenceId = 2L shl 32)
        val window = StartingSpeech(listOf(here, next), Any(), signal, 3)
        val gate = requireNotNull(SpeechDispatch.forStream("book", window))
        assertTrue(gate.await())
        assertNull(gate.move(here, 1))
        assertTrue(gate.canExtend(-1))
        assertTrue(gate.canExtend(1))
        val boundary = async { gate.await(edge = true) }
        yield()
        assertFalse(boundary.isCompleted)
        signal.complete(update(a, here, next, after))
        assertTrue(boundary.await())
        assertEquals(0, gate.move(here, -1)?.index)
        assertEquals(2, gate.move(here, 1)?.index)
        val move = requireNotNull(gate.move(next, 1))
        assertEquals(3, move.index)
        gate.accepted(move.units)
        assertFalse(gate.canExtend(1))
        assertNull(gate.move(next, 1))
    }

    @Test fun shortDocumentsCanAdvanceAndReverseBeforeTheBookIsReady() = runBlocking {
        val signal = kotlinx.coroutines.CompletableDeferred<SpeechDispatch.Update?>()
        val requests = kotlinx.coroutines.channels.Channel<SpeechNeighbour>(1)
        fun window(chunk: TtsChunk) = StartingSpeech(listOf(chunk), Any(), signal, 4, requests)
        val after = c.copy(sentenceId = 3L shl 32)
        val gate = requireNotNull(SpeechDispatch.forStream("book", window(a)))
        for (direction in listOf(1, -1)) {
            val step = async { gate.await(edge = true, direction = direction) }
            val request = requests.receive()
            assertEquals(direction, request.direction)
            assertEquals(if (direction == 1) 0 else 3, request.source)
            val dest = if (direction == 1) after else a
            request.reply.complete(SpeechDispatch.Update(window(dest), ReaderTtsReplacementPreferences()))
            assertTrue(step.await())
            val move = requireNotNull(gate.move(if (direction == 1) a else after, direction))
            assertEquals(dest, move.units[move.index])
            gate.accepted(move.units)
        }
        assertFalse(signal.isCompleted)
        val final = async { gate.await(edge = true) }
        requests.receive()
        signal.complete(update(a, after))
        assertTrue(final.await())
        assertEquals(1, gate.move(a, 1)?.index)
    }

    @Test fun failedBackgroundPreparationIsNotEndOfBook() = runBlocking {
        val signal = kotlinx.coroutines.CompletableDeferred<SpeechDispatch.Update?>()
        val window = StartingSpeech(listOf(a,b), Any(), signal, 2)
        val gate = requireNotNull(SpeechDispatch.forStream("book", window))
        signal.complete(null)
        assertTrue(gate.await())
        assertFalse(gate.await(edge = true))
    }

    @Test fun aNewLayoutSupersedesThePendingBook() = runBlocking {
        val signal = kotlinx.coroutines.CompletableDeferred<SpeechDispatch.Update?>()
        val window = StartingSpeech(listOf(a), Any(), signal, 2)
        val gate = requireNotNull(SpeechDispatch.forStream("book", window))
        val pending = async { gate.await(edge = true) }
        yield()
        gate.finish(gate.begin(), update(a, c))
        signal.complete(update(a, b))
        assertTrue(pending.await())
        assertEquals(c, gate.move(a, 1)?.units?.last())
    }

    @Test fun cloudPlaylistKeepsTheDecoderButRejectsReorderedAudioAfterResize() {
        val playlist = mutableListOf(a, b)
        dispatch.onFence = { playlist.subList(1, playlist.size).clear() }
        fun synthesize(chunk: TtsChunk): () -> Unit {
            val ticket = dispatch.audioTicket()
            return { if (dispatch.acceptsAudio(ticket)) playlist.add(chunk) }
        }
        val original = synthesize(b)
        dispatch.finish(dispatch.begin(changed = false), null)
        assertEquals(listOf(a, b), playlist)
        val before = dispatch.begin()
        assertEquals(listOf(a), playlist)
        val stale = synthesize(b)
        val after = dispatch.begin()
        dispatch.finish(after, update(a, c))
        dispatch.finish(before, update(a, b, c))
        original()
        assertEquals(listOf(a), playlist)
        val move = requireNotNull(dispatch.move(a, 1))
        dispatch.accepted(move.units)
        synthesize(move.units[move.index])()
        stale()
        original()
        assertEquals(listOf(a, c), playlist)
    }

    @Test fun hiddenAndRevealedSuccessorsUseTheNewSourceOrder() {
        dispatch.finish(dispatch.begin(), update(a, c))
        assertEquals(1, dispatch.move(a, 1)?.index)
        assertEquals(1, dispatch.move(b, 1)?.index)
        assertEquals(0, dispatch.move(c, -1)?.index)
        assertEquals(2, dispatch.move(c, 1)?.index)
        dispatch.finish(dispatch.begin(), update(a, b, c))
        assertEquals(1, dispatch.move(a, 1)?.index)
        assertEquals(1, dispatch.move(c, -1)?.index)
        assertNull(SpeechDispatch.forStream("one", listOf(a)))
    }

    @Test fun regroupedSuccessorDoesNotReplayThePrefix() {
        dispatch.finish(dispatch.begin(), update(unit(0, "AlphaBravo"), c))
        val move = requireNotNull(dispatch.move(a, 1))
        val next = move.units[move.index]
        assertEquals("Bravo", next.spokenText)
        assertEquals(5, next.authored?.start)
        assertEquals(5, next.startOffsetInSource)
    }

    @Test fun staleOrInterruptedRefreshCannotReleaseAReplacement() = runBlocking {
        val before = dispatch.begin()
        val waiting = async { dispatch.await() }
        yield()
        val after = dispatch.begin()
        dispatch.finish(before, update(a, b, c))
        dispatch.abandon(before)
        yield()
        assertFalse(waiting.isCompleted)
        dispatch.finish(after, update(a, c))
        assertTrue(waiting.await())
        assertEquals(listOf(a, c), dispatch.move(a, 1)?.units)
        dispatch.abandon(dispatch.begin())
        assertFalse(dispatch.await())
    }
}
