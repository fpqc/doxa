package io.github.fpqc.doxa.tts

import android.os.Binder
import android.os.Bundle
import io.github.fpqc.doxa.paginatedreader.TtsChunk

// The media service lives in the app process. Send a local reference, never
// serialize book text or retain a global request registry on failed connects.
private const val INPUT = "doxa.speech.input"

internal class SpeechInput(chunks: List<TtsChunk>) : Binder() {
    val units = if (chunks is StartingSpeech) chunks else chunks.map {
        if (it.spokenText.isBlank()) it.copy(spokenText = it.text) else it
    }
}

internal var Bundle.speechInput: SpeechInput?
    get() = getBinder(INPUT) as? SpeechInput
    set(value) = putBinder(INPUT, value)

internal fun TtsPlaybackManager.TtsState.atUnit(unit: TtsChunk?): TtsPlaybackManager.TtsState {
    val source = unit?.sourceIndex ?: return this
    return copy(chapterIndex = source, chapterTitle = unit.sectionTitle, bookStream = true)
}

// A media item transition and the custom layout can arrive in either order.
// A CFI only has meaning in the source document that supplied it.
internal data class StreamPosition(val source: Int, val cfi: String, val offset: Int, val text: String)

internal fun Bundle.streamPosition(): StreamPosition? {
    if (!getBoolean("bookStream") || getInt("currentChunkIndex", -1) < 0) return null
    return StreamPosition(
        getInt("chapterIndex", -1).takeIf { it >= 0 } ?: return null,
        getString("sourceCfi") ?: return null,
        getInt("startOffset", -1).takeIf { it >= 0 } ?: return null,
        getString("streamText") ?: return null
    )
}
