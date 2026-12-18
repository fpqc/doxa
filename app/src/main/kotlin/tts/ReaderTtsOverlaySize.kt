package io.github.fpqc.doxa.tts

import io.github.fpqc.doxa.isModBuild
import android.content.Context
import androidx.core.content.edit
import io.github.fpqc.doxa.shared.readerTtsOverlayAlignmentBias as sharedReaderTtsOverlayAlignmentBias
import io.github.fpqc.doxa.shared.readerTtsOverlayAlternativeSizes as sharedReaderTtsOverlayAlternativeSizes
import io.github.fpqc.doxa.shared.resolveReaderTtsOverlaySize as sharedResolveReaderTtsOverlaySize
import io.github.fpqc.doxa.shared.readerTtsChunkLabel

/** Compatibility alias for Android call sites; the state contract lives in shared. */
typealias ReaderTtsOverlaySize = io.github.fpqc.doxa.shared.ReaderTtsOverlaySize

private const val READER_PREFS_NAME = "reader_prefs"
private const val READER_TTS_OVERLAY_SIZE_KEY = "reader_tts_overlay_size"

internal fun readerTtsOverlayAlignmentBias(size: ReaderTtsOverlaySize): Float {
    return sharedReaderTtsOverlayAlignmentBias(size)
}

internal fun readerTtsOverlayAlternativeSizes(size: ReaderTtsOverlaySize): List<ReaderTtsOverlaySize> {
    return sharedReaderTtsOverlayAlternativeSizes(size)
}

internal fun resolveReaderTtsOverlaySize(savedName: String?): ReaderTtsOverlaySize {
    return sharedResolveReaderTtsOverlaySize(savedName)
}

internal fun loadReaderTtsOverlaySize(context: Context): ReaderTtsOverlaySize {
    val prefs = context.getSharedPreferences(READER_PREFS_NAME, Context.MODE_PRIVATE)
    return resolveReaderTtsOverlaySize(prefs.getString(READER_TTS_OVERLAY_SIZE_KEY, if (isModBuild) ReaderTtsOverlaySize.SMALL.name else null))
}

internal fun saveReaderTtsOverlaySize(context: Context, size: ReaderTtsOverlaySize) {
    val prefs = context.getSharedPreferences(READER_PREFS_NAME, Context.MODE_PRIVATE)
    prefs.edit { putString(READER_TTS_OVERLAY_SIZE_KEY, size.name) }
}


