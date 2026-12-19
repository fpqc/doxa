package io.github.fpqc.doxa.epubreader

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
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.paginatedreader.*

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
    viewport: State<NativeVerticalLocation?>, resolve: suspend () -> Locator?,
    locate: () -> Unit
) {
    val away = when {
        paged -> {
            val page = remember(paginator, paginator?.generation, chapter, cfi, offset) {
                paginator?.findPageForCfiAndOffset(chapter, cfi, offset)
            } ?: return
            pager.settledPage != ((paginator as? io.github.fpqc.doxa.paginatedreader.BookPaginator)
                ?.spreads?.bookPageToSpread(page, paginator.totalPageCount, paired)
                ?: EpubPageSpread.rawBookPageToSpread(page, paired))
        }
        else -> {
            val block by produceState<Int?>(null, chapter, cfi) { value = resolve()?.blockIndex }
            val ranges = viewport.value?.visibleTextRanges ?: return
            speechOutsideViewport(ranges, chapter, block ?: return, offset, text.length)
        }
    }
    if (away) SpeechReturnButton(bars, locate)
}
