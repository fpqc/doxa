package io.github.fpqc.doxa.tts

import io.github.fpqc.doxa.tts.GeneratedSpeechPlan.Result.Ready
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Playlist mutation and publication run on the player looper. Prefetch workers can query
 * readiness concurrently. An entry is ready exactly when the file has been accepted.
 *
 * Keep generated word timings with the audio, leaving the source sequence untouched.
 * A chunk number only identifies a file within the current playlist. Always detach by
 * number on the looper and give background deletion the actual files, never the numbers.
 */
internal class GeneratedSpeechCache(
    private val lifetime: TtsPlaybackLifetime,
    private val playerDispatcher: CoroutineDispatcher = Dispatchers.Main,
) {
    private val entries = ConcurrentHashMap<Int, Ready>()
    val indices: Set<Int> get() = entries.keys
    fun contains(index: Int) = entries.containsKey(index)
    operator fun get(index: Int): Ready? = entries[index]

    // Validate on the player looper, in the same turn as registration or publication.
    suspend fun onPlayer(current: () -> Boolean, commit: () -> Unit) {
        withContext(playerDispatcher) {
            if (!lifetime.released && current()) commit()
        }
    }

    /** Called from generation IO. Cancellation can win either side of the looper handoff. */
    suspend fun publish(index: Int, ready: Ready, current: () -> Boolean, accepted: () -> Unit) {
        var adopted = false
        try {
            onPlayer(current) {
                val previous = entries.put(index, ready)
                adopted = true
                if (previous != null && previous.file != ready.file) dispose(listOf(previous.file))
                accepted()
            }
        } finally {
            // After adoption, only playlist retirement may delete this file, even if
            // cancellation prevents the result of withContext from reaching the producer.
            if (!adopted) discardUnpublished(ready.file)
        }
    }

    fun remove(index: Int) {
        entries.remove(index)?.file?.let { dispose(listOf(it)) }
    }

    fun retainOnly(index: Int) = detach { it != index }
    fun discardAfter(index: Int) = detach { it > index }

    fun clear() {
        val detached = entries.values.map { it.file }
        entries.clear()
        dispose(detached)
    }

    private inline fun detach(remove: (Int) -> Boolean) {
        val detached = entries.keys.filter(remove).mapNotNull { entries.remove(it)?.file }
        dispose(detached)
    }

    private fun dispose(detached: List<File>) {
        val temporary = detached.filter { it.isTemporarySpeech() }
        if (temporary.isNotEmpty()) lifetime.disposeDetached { temporary.forEach { it.delete() } }
    }

    /** Called on IO after release cancels and joins all producers. */
    fun finish() {
        entries.values.forEach { discardUnpublished(it.file) }
        entries.clear()
    }

    fun discardUnpublished(file: File?) {
        if (file != null && file.isTemporarySpeech()) file.delete()
    }

    // Fish and Gemini use persistent cached_chunk_* files, even after a session ends.
    private fun File.isTemporarySpeech() =
        name.startsWith("tts_audio_chunk_") || name.startsWith("base_tts_") || name.startsWith("tts_live_")
}
