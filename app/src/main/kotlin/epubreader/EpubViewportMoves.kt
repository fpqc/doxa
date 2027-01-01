package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Main-thread ownership starts at the tap, before closing a drawer or awaiting pagination. */
internal class EpubViewportMoves {
    private var pending: Job? = null
    var navigatingByToc by mutableStateOf(false)
        private set

    fun cancel() {
        val previous = pending
        pending = null
        navigatingByToc = false
        previous?.cancel()
    }

    fun launch(scope: CoroutineScope, move: suspend Request.() -> Unit): Job {
        val next = scope.launch(start = CoroutineStart.LAZY) {
            val owner = coroutineContext[Job]!!
            try {
                Request(owner).move()
            } finally {
                if (pending === owner) {
                    navigatingByToc = false
                    pending = null
                }
            }
        }
        val previous = pending
        pending = next
        navigatingByToc = false
        previous?.cancel()
        next.start()
        return next
    }

    inner class Request(private val job: Job) {
        fun beginToc() {
            job.ensureActive()
            navigatingByToc = true
        }

        // A provider may return normally after cancellation. Check before publishing anything.
        suspend inline fun <T> resolve(work: () -> T): T {
            job.ensureActive()
            val answer = work()
            job.ensureActive()
            return answer
        }
    }
}

/** Target-specific policy chooses the alternate (recorded page or fragment) and whether to
 * permit a chapter fallback. Preserve which match was used when constructing a text anchor. */
internal data class EpubPageMatch(val page: Int, val exact: Boolean = false, val chapterStart: Boolean = false)

internal suspend fun BookPaginator?.resolveJumpPage(
    locator: Locator?,
    fallbackChapter: Int?,
    alternate: suspend () -> Int? = { null },
): EpubPageMatch? {
    if (locator != null) this?.findStablePageForLocator(locator)?.let { return EpubPageMatch(it, exact = true) }
    alternate()?.let { return EpubPageMatch(it) }
    if (fallbackChapter == null) return null
    return this?.findStableSpineStartPage(fallbackChapter)?.let { EpubPageMatch(it, chapterStart = true) }
}
