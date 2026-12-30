package io.github.fpqc.doxa.paginatedreader

import java.util.PriorityQueue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

/** The opening chapter runs alone. Browsing suspends background claims but a promoted
 * request still wakes a worker. Pending and in-flight state change under one lock. */
internal class ChapterQueue(private val browsing: StateFlow<Boolean>, private val background: Int) {
    private data class Request(val file: Int, val priority: Int)
    private val pending = PriorityQueue<Request>(compareBy(Request::priority, Request::file))
    private val active = mutableMapOf<Int, Int>()
    private val revision = MutableStateFlow(0L)

    @Synchronized
    fun offer(file: Int, priority: Int) {
        if (file in active) return
        val old = pending.find { it.file == file }
        if (old != null) {
            if (old.priority <= priority) return
            pending.remove(old)
        }
        pending.add(Request(file, priority))
        revision.value++
    }

    @Synchronized
    fun idle() = pending.isEmpty() && active.isEmpty()

    @Synchronized
    fun finish(file: Int) {
        active.remove(file)
        revision.value++
    }

    @Synchronized
    private fun claim(paused: Boolean): Int? {
        val next = pending.peek() ?: return null
        if (next.priority >= background && (paused || 0 in active.values)) return null
        pending.remove()
        active[next.file] = next.priority
        return next.file
    }

    suspend fun take(): Int {
        while (true) {
            val before = revision.value
            val paused = browsing.value
            claim(paused)?.let { return it }
            revision.combine(browsing) { now, busy -> now != before || paused != busy }.first { it }
        }
    }
}
