package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import io.github.fpqc.doxa.epubreader.PaginatedJump

/** Compile-time placeholders. Release variants never include the debug runner. */
internal object RenderComparison {
    @Composable fun controls() = Unit
    @Composable fun run(paginator: BookPaginator, state: PagerState, jump: PaginatedJump, duration: Int) = Unit
}
