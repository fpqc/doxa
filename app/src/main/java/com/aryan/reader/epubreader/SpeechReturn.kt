package com.aryan.reader.epubreader

import android.webkit.WebView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.aryan.reader.R
import com.aryan.reader.paginatedreader.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

@Composable
internal fun BoxScope.SpeechReturnButton(bars: Boolean, locate: () -> Unit) {
    Surface(
        onClick = locate,
        modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding()
            .padding(top = if (bars) 112.dp else 12.dp).widthIn(max = 320.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shadowElevation = 3.dp
    ) {
        Text(stringResource(R.string.tts_locate_chunk), Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            style = MaterialTheme.typography.labelLarge)
    }
}

internal fun speechOutsideViewport(
    ranges: List<NativeVerticalVisibleTextRange>, chapter: Int, block: Int, offset: Int, length: Int
): Boolean = ranges.none {
    it.chapterIndex == chapter && it.blockIndex == block &&
        it.startCharOffset < offset + length.coerceAtLeast(1) && it.endCharOffset > offset
}

@Composable
internal fun BoxScope.EpubSpeechReturn(
    bars: Boolean, chapter: Int, cfi: String, offset: Int, text: String,
    paged: Boolean, paired: Boolean, pager: PagerState, paginator: IPaginator?,
    native: Boolean, viewport: State<NativeVerticalLocation?>, resolve: suspend () -> Locator?,
    web: WebView?, currentChapter: Int, scroll: State<Int>, revision: Int, locate: () -> Unit
) {
    val away = when {
        paged -> {
            val page = remember(paginator, paginator?.generation, chapter, cfi, offset) {
                paginator?.findPageForCfiAndOffset(chapter, cfi, offset)
            } ?: return
            pager.settledPage != EpubPageSpread.rawBookPageToSpread(page, paired)
        }
        native -> {
            val block by produceState<Int?>(null, chapter, cfi) { value = resolve()?.blockIndex }
            val ranges = viewport.value?.visibleTextRanges ?: return
            speechOutsideViewport(ranges, chapter, block ?: return, offset, text.length)
        }
        currentChapter != chapter -> true
        web != null -> {
            // Query only after the scroll settles. Discard replies from replaced documents.
            val outside by produceState(false, web, revision, cfi, offset, text, scroll.value) {
                delay(150)
                value = suspendCancellableCoroutine { reply ->
                    web.evaluateJavascript(
                        speechVisibilityScript(cfi, offset, text)
                    ) { if (reply.isActive) reply.resume(it == "true") }
                }
            }
            outside
        }
        else -> false
    }
    if (away) SpeechReturnButton(bars, locate)
}

// A paused or virtualized passage may have no painted span. Use the same text
// resolver as the Sync gesture path without creating a new highlight or scrolling.
internal fun speechVisibilityScript(cfi: String, offset: Int, text: String): String = """
    (function(){
        var mark = document.querySelector('.tts-highlight');
        if (!mark) {
            if (!window.readerSpeechChunkAt) return false;
            return window.readerSpeechChunkAt(null, null,
                [['${escapeJsString(cfi)}', $offset, '${escapeJsString(text)}']]) < 0;
        }
        var rect = mark.getBoundingClientRect();
        return rect.bottom <= 0 || rect.top >= window.innerHeight;
    })()
""".trimIndent()
