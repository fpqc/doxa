package io.github.fpqc.doxa

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Room owns durable state. Keep just the last job in each chain until it finishes. */
internal class ReaderStateWrites(private val scope: CoroutineScope) {
    private val positions = mutableMapOf<String, Job>()
    private val bookmarks = mutableMapOf<String, Job>()
    private val lock = Any()
    private val bookmarkMutex = Mutex()

    fun position(uri: String, save: suspend () -> Unit): Job {
        val key = uri.trim()
        if (key.isEmpty()) return Job().apply { complete() }
        return enqueue(positions, key, save)
    }

    fun bookmark(bookId: String, save: suspend () -> Unit) {
        val key = bookId.trim()
        if (key.isEmpty()) return
        enqueue(bookmarks, key) {
            // Bookmark callbacks supply whole snapshots. Skip a queued snapshot
            // only if a newer one for this book is already registered.
            val current = kotlin.coroutines.coroutineContext[Job]
            bookmarkMutex.withLock {
                if (synchronized(lock) { bookmarks[key] === current }) save()
            }
        }
    }

    private fun enqueue(tails: MutableMap<String, Job>, key: String, save: suspend () -> Unit): Job {
        // Publish the lazy job before starting it, even on Main.immediate.
        val job = synchronized(lock) {
            val previous = tails[key]
            scope.launch(start = CoroutineStart.LAZY) {
                previous?.join()
                save()
            }.also { tails[key] = it }
        }
        job.invokeOnCompletion {
            synchronized(lock) { if (tails[key] === job) tails.remove(key) }
        }
        job.start()
        return job
    }

    suspend fun awaitBook(uri: String?, bookId: String?) {
        val writes = synchronized(lock) {
            listOfNotNull(uri?.let { positions[it.trim()] }, bookId?.let { bookmarks[it.trim()] })
        }
        writes.joinAll()
    }

    suspend fun awaitAll() {
        val writes = synchronized(lock) { positions.values.toList() + bookmarks.values }
        writes.joinAll()
    }
}
