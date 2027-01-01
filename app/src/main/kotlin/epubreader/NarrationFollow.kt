package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.reader.SharedMediaOverlayPlaybackState
import io.github.fpqc.doxa.shared.reader.SharedMediaOverlayProjection
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

// The reader shows a clip number, not a running clock. Listen still gets every engine update.
internal fun sameReaderNarration(
    a: SharedMediaOverlayPlaybackState,
    b: SharedMediaOverlayPlaybackState,
) = a.spineItemIndex == b.spineItemIndex && a.clipIndex == b.clipIndex &&
    a.isPlaying == b.isPlaying && a.isLoading == b.isLoading && a.speed == b.speed &&
    a.narrator == b.narrator

// A fresh start clears the session's projected chapter even if the engine returns to the
// exact same clip. A natural continuation changes spine without changing the run.
internal data class NarrationClip(val run: Long, val spine: Int, val index: Int)

internal fun SharedMediaOverlayPlaybackState.readerClip(run: Long, loadedSpine: Int?): NarrationClip? {
    val spine = spineItemIndex ?: return null
    if (spine != loadedSpine) return null
    return NarrationClip(run, spine, clipIndex)
}

internal fun Locator?.narrationOffset(chapter: Int) =
    this?.takeIf { it.chapterIndex == chapter }?.charOffset?.takeIf { it >= 0 }

/** One session's chapter handoff. Only a new clip can move the reader. A chapter change
 * by itself can only seek the audio, never scroll back to the previous clip. */
internal class NarrationFollow(initialChapter: Int) {
    private var visible = initialChapter
    private var navigation = 0L
    private var seeking = false
    var projection by mutableStateOf<SharedMediaOverlayProjection?>(null)
        private set

    suspend fun readerMoved(chapter: Int, seek: suspend () -> Unit) {
        if (chapter == visible) return
        visible = chapter
        projection = null
        val request = ++navigation
        seeking = true
        try {
            seek()
        } finally {
            if (request == navigation) seeking = false
        }
    }

    suspend fun clip(
        resolve: suspend () -> SharedMediaOverlayProjection?,
        show: (Int) -> Unit,
    ) {
        // The outgoing chapter can continue playing while the new one resolves its anchors.
        if (seeking) return
        val request = navigation
        val resolved = resolve()
        currentCoroutineContext().ensureActive()
        if (navigation != request) return
        projection = resolved
        val target = resolved?.chapterIndex ?: return
        if (target == visible) return
        // Both surfaces update the chapter synchronously. Consume the echo without restarting audio.
        visible = target
        show(target)
    }
}
