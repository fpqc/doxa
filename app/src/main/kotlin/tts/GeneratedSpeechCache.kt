package io.github.fpqc.doxa.tts

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Playlist mutation and publication run on the player looper. Prefetch workers can query
 * readiness concurrently. An entry is ready exactly when the file has been accepted.
 *
 * A chunk number only identifies a file within the current playlist. Always detach by
 * number on the looper and give background deletion the actual files, never the numbers.
 */
internal class GeneratedSpeechCache(
    private val lifetime: TtsPlaybackLifetime,
    private val playerDispatcher: CoroutineDispatcher = Dispatchers.Main,
) {
    private val files = ConcurrentHashMap<Int, File>()
    val indices: Set<Int> get() = files.keys
    fun contains(index: Int) = files.containsKey(index)
    operator fun get(index: Int): File? = files[index]

    // Validate on the player looper, in the same turn as registration or publication.
    suspend fun onPlayer(current: () -> Boolean, commit: () -> Unit) {
        withContext(playerDispatcher) {
            if (!lifetime.released && current()) commit()
        }
    }

    /** Called from generation IO. Cancellation can win either side of the looper handoff. */
    suspend fun publish(index: Int, file: File, current: () -> Boolean, accepted: () -> Unit) {
        var adopted = false
        try {
            onPlayer(current) {
                val previous = files.put(index, file)
                adopted = true
                if (previous != null && previous != file) dispose(listOf(previous))
                accepted()
            }
        } finally {
            // After adoption, only playlist retirement may delete this file, even if
            // cancellation prevents the result of withContext from reaching the producer.
            if (!adopted) discardUnpublished(file)
        }
    }

    fun remove(index: Int) {
        files.remove(index)?.let { dispose(listOf(it)) }
    }

    fun retainOnly(index: Int) = detach { it != index }
    fun discardAfter(index: Int) = detach { it > index }

    fun clear() {
        val detached = files.values.toList()
        files.clear()
        dispose(detached)
    }

    private inline fun detach(remove: (Int) -> Boolean) {
        val detached = files.keys.filter(remove).mapNotNull { files.remove(it) }
        dispose(detached)
    }

    private fun dispose(detached: List<File>) {
        val temporary = detached.filter { it.isTemporarySpeech() }
        if (temporary.isNotEmpty()) lifetime.disposeDetached { temporary.forEach { it.delete() } }
    }

    /** Called on IO after release cancels and joins all producers. */
    fun finish() {
        files.values.forEach(::discardUnpublished)
        files.clear()
    }

    fun discardUnpublished(file: File?) {
        if (file != null && file.isTemporarySpeech()) file.delete()
    }

    // Fish and Gemini use persistent cached_chunk_* files, even after a session ends.
    private fun File.isTemporarySpeech() =
        name.startsWith("tts_audio_chunk_") || name.startsWith("base_tts_") || name.startsWith("tts_live_")
}
