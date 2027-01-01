package io.github.fpqc.doxa.mediaoverlay

import io.github.fpqc.doxa.shared.reader.SharedMediaOverlayPlaybackRequest
import java.io.File
import java.util.concurrent.Future

/**
 * Main-thread ownership of the two asynchronous steps before narration. One connection can
 * serve several successive play requests, but each archive attachment belongs to one play.
 */
internal class NarrationLoads {
    class Load(val request: SharedMediaOverlayPlaybackRequest, val file: File?)

    // Reserve before dispatch. A stop on the UI thread can overtake Listen's queued play.
    @Volatile private var issued: Load? = null
    private var active: Load? = null
    val current: Load? get() = active?.takeIf { it === issued }
    private var connection: Future<*>? = null
    private var attached: File? = null
    val connecting get() = connection != null

    fun issue(request: SharedMediaOverlayPlaybackRequest, file: File?): Load =
        Load(request, file).also { issued = it }

    fun begin(load: Load): Boolean {
        if (load !== issued) return false
        active = load
        return true
    }

    fun invalidate() {
        issued = null
    }

    fun binding(future: Future<*>) {
        check(!connecting)
        connection = future
    }

    fun finishBinding(future: Future<*>): Boolean {
        if (connection !== future) return false
        connection = null
        return true
    }

    fun needsAttachment(load: Load): Boolean {
        if (load.file == null || load.file == attached) return false
        // The service may open B before its reply arrives. A subsequent A must attach again.
        attached = null
        return true
    }

    fun finishAttachment(load: Load, success: Boolean): Boolean {
        if (load !== current) return false
        attached = load.file.takeIf { success }
        if (!success) active = null
        return true
    }

    fun stop() {
        active = null
        attached = null
        val pending = connection
        connection = null
        pending?.cancel(false)
    }
}

/**
 * Listen can post a stop from IO while the reader issues a new play on main. Keep ordinary
 * UI calls immediate, but never let one jump ahead of commands already in the main queue.
 */
internal class NarrationCommands(
    private val isMain: () -> Boolean,
    private val post: (Runnable) -> Unit,
) {
    private var pending = 0

    fun dispatch(action: () -> Unit) {
        synchronized(this) {
            if (!isMain() || pending != 0) {
                pending++
                post(Runnable {
                    synchronized(this) { pending-- }
                    action()
                })
                return
            }
        }
        action()
    }
}
