package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.IPaginator
import io.github.fpqc.doxa.paginatedreader.Locator

/** One active surface per book. Layout replacement closes the save gate until the
 * new surface has scrolled to the authored position. No suspend work owns the pager. */
internal class EpubLayoutSession(val landing: SourceLanding, initial: Locator?) {
    var requestedMode by mutableStateOf<RenderMode?>(null)
    private val current = mutableStateOf<IPaginator?>(null)
    val paginatorState: State<IPaginator?> get() = current
    val paginator by current
    private val ready = mutableStateOf(initial == null)
    val initializedState: State<Boolean> get() = ready
    val initialized by ready

    fun attach(next: IPaginator, last: Locator?, paged: Boolean) {
        landing.attach((next as? BookPaginator)?.layoutSources, last, freshPager = paged && initialized)
        current.value = next
    }

    fun leave(last: Locator?, enteringPager: Boolean = false) {
        landing.leave(last)
        if (enteringPager) {
            current.value = null
            ready.value = false
        }
    }

    // An unresolved source still permits display but never permits a synthetic save.
    fun finishRestore(destination: SourceLanding.Destination, head: Locator?, position: EpubBookPosition): Boolean {
        if (!destination.current) return false
        if (destination.complete(head)) position.locator.value = destination.locator
        ready.value = true
        return true
    }
}
