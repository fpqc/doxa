package com.aryan.reader.epubreader

import com.aryan.reader.paginatedreader.Locator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EpubWebChapterTurnsTest {
    private val turns = EpubWebChapterTurns()
    private val exact = EpubWebPosition.Exact(Locator(1, 2, 3), "/4/2:3")
    private val events = mutableListOf<String>()
    private var current = true

    private suspend fun turn(
        source: Int = 1,
        direction: WebChapterDirection = WebChapterDirection.NEXT,
        pull: Boolean = true,
        capture: suspend () -> EpubWebPosition = { exact }
    ) = turns.turn(
        source, 3, direction, pull,
        current = { current },
        prepare = { events += "prepare" },
        capture = capture,
        save = { events += "save ${it.locator.chapterIndex}" },
        move = { chapter, entry -> events += "$chapter $entry" }
    )

    @Test
    fun doubleReleaseWhileReadingSavesOnceBeforeMovingOneChapter() = runTest {
        val reply = CompletableDeferred<EpubWebPosition>()
        val first = launch(start = CoroutineStart.UNDISPATCHED) { turn { reply.await() } }
        turn(direction = WebChapterDirection.PREVIOUS)
        reply.complete(exact)
        first.join()
        assertEquals(listOf("prepare", "save 1", "2 START"), events)
        assertEquals(50L, testScheduler.currentTime)
    }

    @Test
    fun seamlessTurnKeepsItsCooldownAndLandsAtThePreviousEnd() = runTest {
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            turn(direction = WebChapterDirection.PREVIOUS, pull = false)
        }
        testScheduler.advanceTimeBy(21)
        turn(pull = false)
        first.join()
        assertEquals(listOf("prepare", "save 1", "0 END"), events)
        assertEquals(320L, testScheduler.currentTime)
    }

    @Test
    fun staleViewOrChapterCannotSaveOrRedirect() = runTest {
        turn { current = false; exact }
        current = true
        turn { EpubWebPosition.Replaced }
        assertEquals(listOf("prepare", "prepare"), events)
    }

    @Test
    fun boundaryAndOutdatedGesturesDoNothing() = runTest {
        turn(0, WebChapterDirection.PREVIOUS)
        turn(2)
        current = false
        turn()
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun missesAndWrongChapterDoNotOverwriteTheSavedPassage() = runTest {
        turn { EpubWebPosition.Unavailable }
        turn { exact.copy(locator = Locator(2, 1, 0)) }
        assertEquals(listOf("prepare", "2 START", "prepare", "2 START"), events)
    }

    @Test
    fun slowJavascriptCannotBlockOrWriteAfterTheTurn() = runTest {
        lateinit var reply: (String?) -> Unit
        turn {
            captureWebPosition(true, { true }, { reply = it }) { exact.locator }
        }
        assertEquals(250L, testScheduler.currentTime)
        reply("""{"cfi":"/4/2:3"}""")
        assertEquals(listOf("prepare", "2 START"), events)
    }

    @Test
    fun cancelledTurnReleasesTheNextGesture() = runTest {
        val pending = launch(start = CoroutineStart.UNDISPATCHED) { turn { awaitCancellation() } }
        pending.cancelAndJoin()
        turn()
        assertEquals(listOf("prepare", "prepare", "save 1", "2 START"), events)
    }
}
