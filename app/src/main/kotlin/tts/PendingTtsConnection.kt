package io.github.fpqc.doxa.tts

import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Future

/** Main-looper ownership. A start belongs to exactly one connection attempt. */
internal class PendingTtsConnection<F : Future<*>, A : Any> {
    var future: F? = null
        private set
    var start: A? = null
        private set

    /** Returns a new future only when the caller must install a completion listener. */
    fun request(args: A?, create: () -> F): F? {
        val current = future
        if (current != null) {
            if (!current.failed()) {
                // A passive observer must not erase an explicit press. Last press wins.
                if (args != null) start = args
                return null
            }
            // The previous attempt failed before its main-thread listener could run.
            finish(current)
        }
        return create().also {
            future = it
            start = args
        }
    }

    fun finish(attempt: F): A? {
        if (future !== attempt) return null
        val args = start
        future = null
        start = null
        return args
    }

    fun cancel() {
        val current = future ?: return
        finish(current)
        if (!current.isDone) current.cancel(true)
    }

    private fun F.failed(): Boolean {
        if (isCancelled) return true
        if (!isDone) return false
        return try {
            get() // Already complete, never wait for a connection on the UI thread.
            false
        } catch (_: ExecutionException) {
            true
        } catch (_: CancellationException) {
            true
        }
    }
}
