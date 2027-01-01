package io.github.fpqc.doxa.tts

/** The engine can send callbacks for two queued sentences with the same generation. */
internal class DeviceSpeechQueue {
    private var active: LocalTtsUtterance? = null
    private var queued: LocalTtsUtterance? = null
    private var started = false
    var offset = 0
        private set

    val hasNext get() = active != null

    fun begin(generation: Int, chunk: Int, start: Int): LocalTtsUtterance {
        offset = start
        started = false
        queued = null
        return LocalTtsUtterance(generation, chunk, start).also { active = it }
    }

    fun lookahead(count: Int): LocalTtsUtterance? {
        val current = active ?: return null
        val next = current.chunkIndex + 1
        if (queued != null || next !in 0 until count) return null
        return LocalTtsUtterance(current.generation, next, 0).also { queued = it }
    }

    fun owns(id: LocalTtsUtterance) = active == id || queued == id

    fun start(id: LocalTtsUtterance): Boolean {
        if (id == queued) {
            // Some engines deliver the successor start before the previous completion.
            active = id
            queued = null
        } else if (id != active || started) return false
        started = true
        offset = id.spokenStartOffset
        return true
    }

    fun range(id: LocalTtsUtterance, start: Int, length: Int): Boolean {
        if (id != active || !started) return false
        offset = localSpeechRangeStart(id, start, length) ?: return false
        return true
    }

    fun done(id: LocalTtsUtterance): Boolean {
        if (id != active) return false
        active = queued
        queued = null
        started = false
        // Keep the last audible offset until the successor actually starts.
        return true
    }

    fun pause() {
        active = null
        queued = null
        started = false
    }

    fun reset() {
        pause()
        offset = 0
    }
}

internal fun LocalTtsUtterance.engineId() =
    localTtsUtteranceId(generation, chunkIndex, spokenStartOffset)
