package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState

/** An identified session must match by id. Only older sessions may rely on the title. */
internal fun TtsState.isReaderSpeechFor(id: String, title: String): Boolean {
    if (playbackSource != "READER") return false
    if (bookId != null && bookId != id) return false
    if (bookId == null && bookTitle != null && bookTitle != title) return false
    return isPlaying || isLoading || sessionFinished || chapterIndex != null ||
        !currentWordSourceCfi.isNullOrBlank() || !sourceCfi.isNullOrBlank() || !currentText.isNullOrBlank()
}

/** Both persistence and Back to Read Aloud use the same source point, even as speech advances. */
internal class EpubSpeechPosition(
    val chapter: Int,
    val cfi: String,
    val offset: Int?,
    val locator: Locator,
)

/** Call with the live snapshot on demand. The paginated host omits word ticks during composition. */
internal suspend fun TtsState.resolveEpubSpeechPosition(
    pendingChapter: Int?,
    resolve: suspend (Int, String) -> Locator?,
): EpubSpeechPosition? {
    val chapter = chapterIndex ?: pendingChapter ?: return null
    val cfi = (currentWordSourceCfi ?: sourceCfi)?.takeIf { it.isNotBlank() } ?: return null
    val offset = currentWordStartOffset.takeIf { it >= 0 } ?: startOffsetInSource.takeIf { it >= 0 }
    val base = resolve(chapter, cfi) ?: return null
    return EpubSpeechPosition(chapter, cfi, offset, offset?.let { base.copy(charOffset = it) } ?: base)
}
