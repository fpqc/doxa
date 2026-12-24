package io.github.fpqc.doxa.paginatedreader

import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.tts.TtsPlaybackManager

@Immutable
internal data class TtsWordHighlight(
    val chapterIndex: Int,
    val blockCfi: String,
    val wordStart: Int,
    val wordEnd: Int,
)

internal fun TtsWordHighlight.localRangeFor(
    chapterIndex: Int?,
    block: TextContentBlock,
): IntRange? {
    if (chapterIndex == null || chapterIndex != this.chapterIndex) return null
    if (block.cfi != blockCfi) return null
    val blockStart = block.startCharOffsetInSource
    val blockEnd = blockStart + block.content.length
    val start = maxOf(wordStart, blockStart)
    val end = minOf(wordEnd, blockEnd)
    return if (start < end) (start - blockStart) until (end - blockStart) else null
}

internal val LocalTtsWordHighlight: ProvidableCompositionLocal<State<TtsWordHighlight?>> =
    staticCompositionLocalOf { mutableStateOf(null) }

@OptIn(UnstableApi::class)
internal fun ttsWordHighlightFromState(
    ttsState: TtsPlaybackManager.TtsState,
    chapterIndex: Int?,
    activeForBook: Boolean,
    mediaOverlayActive: Boolean,
): TtsWordHighlight? {
    if (!activeForBook || mediaOverlayActive || ttsState.sessionEndedByStop || ttsState.sessionFinished) return null
    val ch = chapterIndex ?: return null
    val cfi = ttsState.currentWordSourceCfi?.takeIf { it.isNotBlank() } ?: return null
    val start = ttsState.currentWordStartOffset
    val end = ttsState.currentWordEndOffset
    if (start < 0 || end <= start) return null
    return TtsWordHighlight(ch, cfi, start, end)
}
