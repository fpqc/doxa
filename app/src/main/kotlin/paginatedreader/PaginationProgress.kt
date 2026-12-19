package io.github.fpqc.doxa.paginatedreader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue

/** One layout generation. Weight files by source sentences or extraction length, with a unit for silent files.
 * Within a file track drained blocks, not elapsed time or estimated page counts. */
internal class PaginationProgress(lengths: List<Int>) {
    private val weights = LongArray(lengths.size) { lengths[it].coerceAtLeast(1).toLong() }
    private var total = weights.sum()
    private var completed = 0
    private var stablePrefix by androidx.compose.runtime.mutableIntStateOf(0)

    fun hasStableStart(index: Int) = index <= stablePrefix
    var started by androidx.compose.runtime.mutableStateOf(false)
        private set

    @Synchronized
    fun useSentenceCounts(counts: IntArray) {
        if (started || counts.size != weights.size) return
        for (i in counts.indices) weights[i] = counts[i].coerceAtLeast(1).toLong()
        total = weights.sum()
    }

    val percent get() = (fraction * 100).toInt()

    fun begin() { started = true }
    private val credited = DoubleArray(weights.size)
    private var done = 0.0
    var fraction by mutableFloatStateOf(0f)
        private set

    @Synchronized
    fun consumed(index: Int, blocks: Int, count: Int) {
        if (count > 0 && blocks in 1 until count) credit(index, blocks.toDouble() / count)
    }

    @Synchronized
    fun finalized(index: Int) = credit(index, 1.0)

    private fun credit(index: Int, part: Double) {
        if (part <= credited[index]) return
        begin()
        if (part == 1.0) completed++
        done += (part - credited[index]) * weights[index]
        credited[index] = part
        if (index == stablePrefix && part == 1.0) {
            var next = stablePrefix
            while (next < credited.size && credited[next] == 1.0) next++
            stablePrefix = next
        }
        fraction = if (completed == weights.size) 1f else (done / total).toFloat().coerceAtMost(.9999f)
    }
}
