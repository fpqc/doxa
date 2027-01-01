package io.github.fpqc.doxa.epubreader

import android.media.AudioManager
import androidx.compose.foundation.focusable
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.RenderMode
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

// The search field is a descendant. Preview receives its keys even after it gains focus.
internal fun volumeNavigationEnabled(enabled: Boolean, searching: Boolean) = enabled && !searching

/** Read the current page at key dispatch. No page-by-page subscription or music polling. */
@Composable
internal fun EpubRenderState.pageInput(
    focus: FocusRequester,
    pager: PagerState,
    vertical: EpubReaderVerticalScrollRequests,
    prefs: EpubReaderReadingPrefsState,
    navigation: EpubReaderNavigationState,
    searching: Boolean,
    readingAloud: Boolean,
    browse: () -> Unit,
    turn: suspend (Int, Boolean) -> Unit,
): Modifier {
    val context = LocalContext.current
    val audio = remember(context) { requireNotNull(context.getSystemService(AudioManager::class.java)) }
    val line = with(LocalDensity.current) {
        (LocalConfiguration.current.screenHeightDp.dp.toPx() * 0.16f).roundToInt().coerceAtLeast(96)
    }
    val mode = currentRenderModeState.value
    val verticalMode = mode == RenderMode.VERTICAL_SCROLL
    val scope = rememberCoroutineScope()
    LaunchedEffect(focus, pager, prefs, currentRenderModeState, searching) {
        if (searching) return@LaunchedEffect
        observeReaderFocus(
            volumeMode = { if (prefs.volumeScrollEnabled) currentRenderModeState.value else null },
            page = { pager.currentPage },
            request = { focus.requestFocus() },
        )
    }

    fun scroll(delta: Int) {
        browse()
        vertical.nativeVerticalScrollDeltaRequestId++
        vertical.nativeVerticalScrollDeltaAnimated = false
        vertical.nativeVerticalScrollDeltaRequest = delta.toFloat()
    }

    fun navigate(delta: Int, boundary: Boolean = false) {
        val count = if (verticalMode) nativeVerticalTotalPagesState.value else pager.pageCount
        val current = if (verticalMode) nativeVerticalCurrentPageState.value else pager.currentPage
        val target = if (!boundary) current + delta else if (delta < 0) 0 else count - 1
        if (verticalMode) {
            browse()
            vertical.nativeVerticalScrollRequest = target.coerceIn(0, (count - 1).coerceAtLeast(0))
        } else if (canTurnPaginatedPage(layoutSession.initialized, navigation.isPaginatedReconfigurationRestoring)) {
            scope.launch {
                val pages = pager.pageCount
                if (pages > 0) turn(target.coerceIn(0, pages - 1), false)
            }
        }
    }

    return Modifier.focusRequester(focus).focusable()
        .volumeScrollHandler(
            volumeNavigationEnabled(prefs.volumeScrollEnabled, searching), mode, readingAloud, audio,
            onVerticalStep = { scroll(vertical.volumeStep(it)) },
            onNextPage = { navigate(1) }, onPrevPage = { navigate(-1) },
        )
        .epubReaderKeyboardNavigationHandler(
            enabled = !searching, renderMode = mode,
            isRightToLeftPagination = prefs.rightToLeftPagination,
            verticalLineScrollPx = line, onVerticalScrollBy = ::scroll,
            onNextPage = { navigate(1) }, onPreviousPage = { navigate(-1) },
            onFirstPage = { navigate(-1, boundary = true) },
            onLastPage = { navigate(1, boundary = true) },
        )
}

// Always claim keyboard focus on entry. Only volume navigation needs to reclaim it after a
// page change. Search and disposal cancel this observer along with any pending request.
internal suspend fun observeReaderFocus(
    volumeMode: () -> RenderMode?,
    page: () -> Int,
    request: () -> Unit,
) {
    var entering = true
    snapshotFlow(volumeMode).collectLatest { mode ->
        if (entering || mode != null) request()
        entering = false
        if (mode == RenderMode.PAGINATED) {
            snapshotFlow(page).collectLatest { target ->
                delay(200)
                if (volumeMode() == mode && page() == target) request()
            }
        }
    }
}
