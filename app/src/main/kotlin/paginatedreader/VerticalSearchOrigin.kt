package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/** Wait for the first loaded index, then freeze the source chapter while the jump crosses gaps. */
@Composable
internal fun rememberVerticalSearchOrigin(
    searchJump: NativeSearchJump?,
    flowItems: List<NativeVerticalFlowItem>,
    listState: LazyListState,
): Int? {
    if (searchJump == null || flowItems.isEmpty()) return null
    return remember(searchJump, listState) {
        flowItems[listState.firstVisibleItemIndex.coerceAtMost(flowItems.lastIndex)].chapterIndex
    }
}
