package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.text.TextMeasurer
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Only the private measurer created for this sequential chapter walk can run on its worker.
 * A shared measurer supplied by the UI still belongs to Main. */
internal class ChapterTextLayout(val measurer: TextMeasurer) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ChapterTextLayout>
}

internal suspend inline fun <T> TextMeasurer.layoutText(crossinline block: suspend () -> T): T {
    coroutineContext.ensureActive()
    if (coroutineContext[ChapterTextLayout]?.measurer === this) return block()
    return withContext(Dispatchers.Main) { block() }
}
