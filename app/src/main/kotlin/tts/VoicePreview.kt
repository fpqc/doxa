package io.github.fpqc.doxa.tts

/**
 * One engine per press. Replacement and release run on main. Always queue callbacks
 * there too: init can be synchronous inside the constructor, and done/error can
 * arrive from binder threads after shutdown.
 */
internal class VoicePreview<E : Any>(
    private val post: (() -> Unit) -> Unit,
    private val shutdown: (E) -> Unit,
) {
    private var active: E? = null

    fun replace(create: ((Boolean) -> Unit) -> E?, speak: (E, () -> Unit) -> Boolean) {
        release()
        var engine: E? = null
        var initialized = false
        engine = create { ready ->
            post {
                val owner = engine ?: return@post
                if (owner !== active || initialized) return@post
                initialized = true
                val finished = { post { releaseIfCurrent(owner) } }
                if (!ready || !speak(owner, finished)) releaseIfCurrent(owner)
            }
        }
        active = engine
    }

    private fun releaseIfCurrent(owner: E) {
        if (active === owner) release()
    }

    fun release() {
        val old = active ?: return
        active = null
        shutdown(old)
    }
}
