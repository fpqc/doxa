package com.aryan.reader.epubreader

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

internal enum class WebChapterDirection(val delta: Int, val landing: ChapterScrollPosition) {
    PREVIOUS(-1, ChapterScrollPosition.END),
    NEXT(1, ChapterScrollPosition.START)
}

/** One per book, confined to the UI thread. A second release cannot queue another turn. */
internal class EpubWebChapterTurns {
    private var busy = false

    suspend fun turn(
        source: Int,
        chapterCount: Int,
        direction: WebChapterDirection,
        pull: Boolean,
        current: () -> Boolean,
        prepare: () -> Unit,
        capture: suspend () -> EpubWebPosition,
        save: (EpubWebPosition.Exact) -> Unit,
        move: (Int, ChapterScrollPosition) -> Unit
    ) {
        val target = source + direction.delta
        if (busy || source !in 0 until chapterCount || target !in 0 until chapterCount || !current()) return
        busy = true
        try {
            prepare()
            // Start the read during the gesture delay. A slow document must not hold up a turn
            // for the full tab-switch deadline. A missed save leaves the existing position intact.
            val position = coroutineScope {
                val reply = async { withTimeoutOrNull(250L) { capture() } }
                delay(if (pull) 50L else 20L)
                reply.await()
            }
            if (!current() || position == EpubWebPosition.Replaced) return
            if (position is EpubWebPosition.Exact && position.locator.chapterIndex == source) {
                save(position)
            }
            if (!current()) return
            move(target, direction.landing)
            if (!pull) delay(300L)
        } finally {
            busy = false
        }
    }
}
