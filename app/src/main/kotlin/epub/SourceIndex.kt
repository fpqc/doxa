package io.github.fpqc.doxa.epub

import io.github.fpqc.doxa.epub.stream.SourceText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** Keep both in-flight jobs and submitted work bounded. Await in publication order. */
internal suspend fun indexSource(
    sourceIndex: Int, language: String, text: String, budget: Int, workers: Int
): SourceText {
    require(workers > 0)
    return SourceText.index(sourceIndex, language, text, budget) { ranges, split ->
        if (ranges.size == 1 || workers == 1) ranges.flatMap(split)
        else coroutineScope {
            buildList {
                for (batch in ranges.chunked(workers)) {
                    batch.map { range -> async(Dispatchers.Default) { split(range) } }
                        .awaitAll().forEach { addAll(it) }
                }
            }
        }
    }
}
