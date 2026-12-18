package io.github.fpqc.doxa.paginatedreader

import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Callable
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Execution policy only. Neither value participates in source identity. */
class HtmlWork(val budget: Int, val workers: Int) {
    init { require(budget > 0 && workers in 1..4) }

    // The synchronous DOM walker may itself be running on a coroutine pool.
    // Never wait for children dispatched back onto that same limited pool.
    private companion object {
        val pool = ThreadPoolExecutor(4, 4, 30L, TimeUnit.SECONDS, ArrayBlockingQueue(4),
            { job -> Thread(job, "Doxa-HTML").apply { isDaemon = true } },
            ThreadPoolExecutor.CallerRunsPolicy()).apply { allowCoreThreadTimeOut(true) }
    }

    internal fun <T> walk(
        nodes: List<Node>, prepare: (List<Element>) -> Callable<T>?,
        accept: (T) -> Unit, visit: (Node) -> Unit
    ) {
        if (workers == 1 || nodes.size < 2) return nodes.forEach(visit)
        // Ignore intervening whitespace for scheduling, but visit every node
        // in its original position, including inline runs around paragraphs.
        val paragraphs = nodes.filterIsInstance<Element>().filter { it.normalName() == "p" }
        var cursor = 0
        for (window in paragraphs.readerBatches(budget) { it.wholeText().length }.chunked(workers)) {
            if (window.size > 1) {
                // Finish all selector matching before any worker reads the DOM.
                val jobs = window.mapNotNull(prepare)
                if (jobs.size > 1) pool.invokeAll(jobs).forEach { accept(it.get()) }
            }
            val last = window.last().last()
            while (cursor < nodes.size) {
                val node = nodes[cursor++]
                visit(node)
                if (node === last) break
            }
        }
        while (cursor < nodes.size) visit(nodes[cursor++])
    }
}
