package com.aryan.reader.tts

import android.os.Binder
import android.os.Bundle
import com.aryan.reader.paginatedreader.TtsChunk

// The media service lives in the app process. Send a local reference, never
// serialize book text or retain a global request registry on failed connects.
private const val INPUT = "doxa.speech.input"

internal class SpeechInput(chunks: List<TtsChunk>) : Binder() {
    val units = chunks.map {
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
