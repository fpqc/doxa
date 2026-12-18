package io.github.fpqc.doxa.paginatedreader

/** Absolute source offsets, relative displayed offsets. A generated mark can
 * occupy display space without consuming authored text. */
data class SpeechRange internal constructor(
    val start: Int,
    val end: Int,
    private val mapping: List<HtmlSourceRun>?
) {
    internal fun suffix(delta: Int): SpeechRange {
        if (mapping == null) return SpeechRange(start + delta, end, null)
        return clip(mapping, delta, mapping.last().end)
    }

    internal fun displayedAfter(offset: Int): Int? {
        if (offset <= start) return 0
        if (offset >= end) return null
        if (mapping == null) return offset - start
        for (run in mapping) {
            if (run.from >= offset) return run.start
            if (offset < run.until) return run.displayed(offset, run.until)?.first
        }
        return null
    }

    companion object {
        internal fun clip(runs: List<HtmlSourceRun>, left: Int, right: Int): SpeechRange {
            val hit = runs.binarySearchBy(left) { it.start }
            val first = if (hit >= 0) hit else -hit - 2
            val head = runs[first]
            if (head.end >= right && head.until - head.from == head.end - head.start) {
                return SpeechRange(head.from + left - head.start, head.from + right - head.start, null)
            }
            val clipped = buildList {
                for (i in first until runs.size) {
                    val run = runs[i]
                    if (run.start >= right) break
                    val a = maxOf(left, run.start)
                    val b = minOf(right, run.end)
                    val interval = run.source(a, b)
                    add(HtmlSourceRun(interval?.first ?: run.from, interval?.let { it.last + 1 } ?: run.until,
                        a - left, b - left))
                }
            }
            return SpeechRange(clipped.first().from, clipped.last().until, clipped)
        }
    }
}
