package io.github.fpqc.doxa.epubreader

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.ReaderAutoScrollSession
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.NativeVerticalLocation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive

/** Speed reading cannot retain a provider after its layout is replaced. */
@Composable
internal fun rememberReaderRsvp(bookId: String, book: BookPaginator?): RsvpSession {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = remember(context, bookId) { loadRsvpSettings(context) }
    val session = remember(context, bookId, book) {
        RsvpSession(settings, { saveRsvpSettings(context, it) }, scope)
    }
    DisposableEffect(session) { onDispose { session.dispose() } }
    return session
}

internal fun RsvpSession.startAt(
    context: Context, book: BookPaginator, viewport: EpubViewport, vertical: Boolean, twoPages: Boolean,
    spread: Int, last: Locator?, chapter: Int,
): Boolean {
    if (isOpen) return false
    if (!vertical && !book.hasFinalPageCounts) {
        Toast.makeText(context, R.string.paginating_stream, Toast.LENGTH_SHORT).show()
        return false
    }
    val (point, start) = resolveRsvpLaunchAnchor(
        vertical, book, spread, viewport::spreadToBookPage, twoPages, viewport::currentNativeVerticalLocator, last, chapter,
    )
    updateSettings { loadRsvpSettings(context) }
    open(PaginatorRsvpSpineProvider(book), point, start)
    return true
}

@Composable
internal fun RsvpSession.pages(
    book: BookPaginator?, vertical: Boolean, twoPages: Boolean, pager: PagerState, viewport: EpubViewport,
): RsvpPages? {
    if (!isOpen || book == null) return null
    val scope = rememberCoroutineScope()
    val pages = remember(this, book, vertical) {
        if (vertical) RsvpPages(this, scope)
        else RsvpPages(this, book.totalPageCount, scope, book::indexedTextPage, book::firstTextOnPage)
    }
    DisposableEffect(pages) { onDispose { pages.dispose() } }
    LaunchedEffect(pages) { pages.track() }
    if (!vertical) LaunchedEffect(pages, twoPages, pager) {
        snapshotFlow { pages.page }.collectLatest { page ->
            if (page < 0) return@collectLatest
            val spread = viewport.bookPageToSpread(page)
            if (spread in 0 until pager.pageCount && spread != pager.currentPage) pager.scrollToPage(spread)
        }
    }
    return pages
}

@Composable
internal fun ReaderWakePolicy(keepOn: Boolean, session: RsvpSession) {
    val view = LocalView.current
    val awake = keepOn || session.isPlaying
    DisposableEffect(view, awake) {
        view.keepScreenOn = awake
        onDispose { view.keepScreenOn = false }
    }
}

@Composable
internal fun rememberAutoScroll(
    bookId: String, vertical: Boolean, speed: EpubReaderAutoScrollSpeedState,
    requests: EpubReaderVerticalScrollRequests, location: State<NativeVerticalLocation?>,
): ReaderAutoScrollSession {
    val scope = rememberCoroutineScope()
    val session = remember(bookId) { ReaderAutoScrollSession(scope) }
    DisposableEffect(session) { onDispose { session.stop() } }
    if (vertical && session.scrolling) LaunchedEffect(session, speed.autoScrollSpeed, requests, location) {
        while (isActive && session.scrolling) {
            if (location.value?.isAtEnd == true) {
                session.pause()
                break
            }
            requests.nativeVerticalScrollDeltaRequestId++
            requests.nativeVerticalScrollDeltaAnimated = false
            requests.nativeVerticalScrollDeltaRequest = speed.autoScrollSpeed.coerceAtLeast(0f) * 0.5f
            delay(16L)
        }
    }
    return session
}
