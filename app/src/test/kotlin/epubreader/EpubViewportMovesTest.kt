package io.github.fpqc.doxa.epubreader

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubViewportMovesTest {
    private val moves = EpubViewportMoves()

    @Test fun lateLookupCannotMoveOrReleaseANewerDrawerJump() = runTest {
        val landings = mutableListOf<Int>()
        val old = CompletableDeferred<Int>()
        val entered = CompletableDeferred<Unit>()
        val first = moves.launch(this) {
            beginToc()
            entered.complete(Unit)
            val page = resolve { withContext(NonCancellable) { old.await() } }
            landings.add(page)
        }
        entered.await()
        val current = CompletableDeferred<Int>()
        val started = CompletableDeferred<Unit>()
        val second = moves.launch(this) {
            beginToc()
            started.complete(Unit)
            val page = resolve { current.await() }
            landings.add(page)
        }
        started.await()
        old.complete(1)
        first.join()
        assertTrue(moves.navigatingByToc)
        assertTrue(landings.isEmpty())
        current.complete(9)
        second.join()
        assertEquals(listOf(9), landings)
        assertFalse(moves.navigatingByToc)
    }

    @Test fun manualTurnTakesOverEvenBeforeDispatchAndDuringLookup() = runTest {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val first = moves.launch(this) { error("obsolete action") }
        moves.cancel()
        first.join()
        val late = moves.launch(this) {
            beginToc()
            started.complete(Unit)
            resolve { withContext(NonCancellable) { finish.await() } }
            error("late action")
        }
        started.await()
        moves.cancel()
        assertFalse(moves.navigatingByToc)
        finish.complete(Unit)
        late.join()
        assertTrue(late.isCancelled)
    }
}
