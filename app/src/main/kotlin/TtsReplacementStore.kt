package io.github.fpqc.doxa

import android.content.Context
import androidx.core.content.edit
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import io.github.fpqc.doxa.shared.ReaderTtsReplacementEngine
import io.github.fpqc.doxa.shared.ReaderTtsReplacementPreferences
import io.github.fpqc.doxa.shared.ReaderTtsReplacementPreferencesJson

private const val READER_PREFS_NAME = "reader_prefs"
internal const val TTS_REPLACEMENTS_KEY = "tts_word_replacements_json"

fun loadTtsReplacementPreferences(context: Context): ReaderTtsReplacementPreferences {
    val prefs = context.getSharedPreferences(READER_PREFS_NAME, Context.MODE_PRIVATE)
    return ReaderTtsReplacementPreferencesJson.loadSavedRules(prefs.getString(TTS_REPLACEMENTS_KEY, null))
}

fun saveTtsReplacementPreferences(
    context: Context,
    preferences: ReaderTtsReplacementPreferences,
) {
    val prefs = context.getSharedPreferences(READER_PREFS_NAME, Context.MODE_PRIVATE)
    synchronized(replacementPreferencesLock) {
        prefs.edit {
            putString(TTS_REPLACEMENTS_KEY, ReaderTtsReplacementPreferencesJson.encode(preferences))
        }
    }
}

fun TtsChunk.withTtsReplacements(
    preferences: ReaderTtsReplacementPreferences,
    bookId: String?,
): TtsChunk {
    val spoken = ReaderTtsReplacementEngine.apply(
        text = text,
        preferences = preferences,
        bookId = bookId,
    ).text
    return copy(spokenText = spoken.ifBlank { text })
}

fun List<TtsChunk>.withTtsReplacements(
    preferences: ReaderTtsReplacementPreferences,
    bookId: String?,
): List<TtsChunk> {
    if (isEmpty()) return this
    val results = ReaderTtsReplacementEngine.applyAll(
        texts = map { it.text },
        preferences = preferences,
        bookId = bookId,
    )
    return mapIndexed { index, chunk ->
        val spoken = results[index].text
        chunk.copy(spokenText = spoken.ifBlank { chunk.text })
    }
}
