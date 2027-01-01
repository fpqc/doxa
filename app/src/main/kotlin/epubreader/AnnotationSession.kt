package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.*
import io.github.fpqc.doxa.paginatedreader.data.LayoutSources
import kotlinx.coroutines.*

/** Main-thread submissions outlive the composable. A tab switch waits for
 * conversions before joining any bookmark writes they enqueue. */
internal class AnnotationWrites(private val scope: CoroutineScope) {
    private var last: Job? = null
    fun enqueue(work: suspend () -> Unit) {
        val prior = last
        last = scope.launch(start = CoroutineStart.LAZY) {
            prior?.join()
            work()
        }
        last?.start()
    }
    suspend fun drain() {
        while (true) {
            val pending = last ?: return
            pending.join()
            if (pending === last) return
        }
    }
}

internal class AnnotationSession(
    initial: AnnotationRecords,
    private val writes: AnnotationWrites,
    private val save: suspend (AnnotationRecords, AnnotationRecords) -> Unit,
) {
    val highlights = mutableStateListOf<UserHighlight>()
    var bookmarks by mutableStateOf(emptySet<Bookmark>())
    private var records = initial
    private var rendered = AnnotationRecords()
    private var layout: LayoutSources? = null
    private var revision = 0L
    private var projection = 0L
    private var haveMarks = initial.highlights.isNotEmpty()
    private var havePins = initial.bookmarks.isNotEmpty()

    private fun visible() = AnnotationRecords(highlights.toList(), bookmarks)

    private inline fun edit(target: UserHighlight, change: (UserHighlight) -> UserHighlight) {
        val index = highlights.indexOfFirst { it.id == target.id }
        if (index >= 0) highlights[index] = change(highlights[index])
    }

    fun recolor(target: UserHighlight, argb: Int) = edit(target) { it.recoloredTo(argb) }
    fun restyle(target: UserHighlight, style: HighlightStyle) = edit(target) { it.copy(style = style) }
    fun remove(target: UserHighlight) {
        val index = highlights.indexOfFirst { it.id == target.id }
        if (index >= 0) highlights.removeAt(index)
    }

    /** Snapshot echoes cannot replace edits, including a deliberate deletion. Avoid parsing
     * or mapping a whole collection when the session already owns that collection. */
    suspend fun attachSnapshots(
        target: LayoutSources?,
        marks: suspend () -> List<UserHighlight>,
        pins: suspend () -> Set<Bookmark>,
    ) {
        capture()
        val incoming = AnnotationRecords(
            if (haveMarks) emptyList() else marks(),
            if (havePins) emptySet() else pins(),
        )
        attach(target, incoming)
    }

    fun capture() {
        val before = rendered
        val after = visible()
        if (before == after) return
        if (before.highlights != after.highlights) haveMarks = true
        if (before.bookmarks != after.bookmarks) havePins = true
        val producer = layout
        rendered = after
        revision++
        writes.enqueue {
            val prior = records
            val updated = prior.edited(before, after, producer)
            records = updated
            if (prior != updated) save(prior, updated)
        }
    }

    suspend fun attach(target: LayoutSources?, late: AnnotationRecords = AnnotationRecords()) {
        val request = ++projection
        while (request == projection) {
            capture()
            val version = revision
            writes.drain()
            if (request != projection) return
            if (version != revision) continue
            val input = AnnotationRecords(
                if (haveMarks) records.highlights else late.highlights,
                if (havePins) records.bookmarks else late.bookmarks,
            )
            val result = input.project(target)
            currentCoroutineContext().ensureActive()
            if (request != projection) return
            capture()
            if (version != revision) continue
            records = input
            haveMarks = haveMarks || input.highlights.isNotEmpty()
            havePins = havePins || input.bookmarks.isNotEmpty()
            layout = target
            rendered = result
            if (highlights.toList() != result.highlights) {
                highlights.clear()
                highlights.addAll(result.highlights)
            }
            bookmarks = result.bookmarks
            return
        }
    }

    suspend fun export(): List<UserHighlight> {
        capture()
        writes.drain()
        return records.highlights
    }
}
