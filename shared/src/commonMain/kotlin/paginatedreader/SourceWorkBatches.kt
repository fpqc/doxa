package io.github.fpqc.doxa.paginatedreader

/** Count UTF-16 units, keeping containers and oversized blocks indivisible. */
internal fun <T> List<T>.readerBatches(budget: Int, weight: (T) -> Int): Sequence<List<T>> = sequence {
    require(budget > 0)
    var first = 0
    var used = 0L
    for (index in indices) {
        val size = weight(this@readerBatches[index]).coerceAtLeast(1)
        if (index > first && used + size > budget) {
            yield(subList(first, index))
            first = index
            used = 0L
        }
        used += size
    }
    if (first < size) yield(subList(first, size))
}

suspend fun paginateSourceBlocks(
    blocks: List<ContentBlock>, budget: Int, pageHeight: Int,
    measurementProvider: BlockMeasurementProvider, density: androidx.compose.ui.unit.Density,
    onPageCommitted: (Page) -> Unit = {},
    onConsumed: (Int) -> Unit = {},
): List<Page> {
    val batches = blocks.readerBatches(budget) {
        (it as? TextContentBlock)?.content?.length ?: budget
    }.iterator()
    var handedOut = 0
    return paginateReaderPartitions(pageHeight, measurementProvider, density, onPageCommitted = onPageCommitted) {
        // The partition reader asks for more only after draining the previous batch.
        if (handedOut > 0) onConsumed(handedOut)
        if (batches.hasNext()) batches.next().also { handedOut += it.size } else null
    }
}
