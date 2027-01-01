package io.github.fpqc.doxa.epubreader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.shared.ReaderSearchState
import io.github.fpqc.doxa.shared.SearchResult
import io.github.fpqc.doxa.shared.ui.SharedReaderEpubTopBarHeight
import io.github.fpqc.doxa.shared.ui.SharedReaderTabStripHeight

/** One decision for the search field, the paper reservation and its caption. */
internal enum class MatchPlacement {
    NONE, INLINE, ROW, STACKED;

    val preview get() = this != NONE

    fun toolsAbove(tabs: Boolean): Dp = SharedReaderEpubTopBarHeight + when (this) {
        NONE -> if (tabs) SharedReaderTabStripHeight else 0.dp
        INLINE -> 0.dp
        ROW -> 48.dp
        STACKED -> 88.dp
    }
}

private fun stackMatches(width: Dp, fontScale: Float) = width < 340.dp || fontScale > 1.25f

internal fun ReaderSearchState.matchPlacement(width: Dp, height: Dp, fontScale: Float, overview: Boolean) = when {
    !isSearchActive || showSearchResultsPanel || currentSearchResultIndex !in searchResults.indices -> MatchPlacement.NONE
    stackMatches(width, fontScale) -> MatchPlacement.STACKED
    overview && width >= 840.dp && width > height -> MatchPlacement.INLINE
    else -> MatchPlacement.ROW
}

@Composable
internal fun EpubSearchField(
    session: EpubSearchSession,
    focus: FocusRequester,
    collapse: () -> Unit,
    inlineActions: EpubSearchActions? = null,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val manager = LocalFocusManager.current
    fun submit() {
        if (session.draft.isBlank()) return
        keyboard?.hide()
        manager.clearFocus()
        session.submit()
    }
    val colors = MaterialTheme.colorScheme
    val hint = stringResource(R.string.reader_search_hint)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = collapse) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.content_desc_close_search))
        }
        BasicTextField(
            value = session.draft,
            onValueChange = { session.draft = it },
            singleLine = true,
            textStyle = MaterialTheme.typography.titleMedium.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit() }),
            modifier = Modifier.weight(1f).padding(start = 8.dp).focusRequester(focus)
                .semantics { contentDescription = hint }.onPreviewKeyEvent {
                    if (it.key != Key.Enter && it.key != Key.NumPadEnter) false
                    else {
                        if (it.type == KeyEventType.KeyUp) submit()
                        true
                    }
                },
            decorationBox = { field ->
                Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                    if (session.draft.isEmpty()) Text(hint, color = colors.onSurfaceVariant)
                    field()
                }
            }
        )
        if (session.draft.isNotEmpty()) IconButton(onClick = {
            session.draft = ""
            focus.requestFocus()
            keyboard?.show()
        }) {
            Icon(Icons.Default.Close, stringResource(R.string.reader_search_clear))
        }
        if (inlineActions != null) {
            val state = session.state
            MatchControls(state.currentSearchResultIndex, state.searchResults.size, inlineActions::done, { index ->
                keyboard?.hide()
                manager.clearFocus()
                inlineActions.preview(index)
            }, Modifier.width(424.dp).semantics { liveRegion = LiveRegionMode.Polite })
        }
        var menu by remember { mutableStateOf(false) }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Default.MoreVert, stringResource(R.string.content_desc_more_options))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.content_desc_close_search)) },
                    onClick = { menu = false; collapse() })
            }
        }
    }
}

@Composable
internal fun SearchLocation(hit: SearchResult, book: BookPaginator?, wait: PageWait): String {
    if (wait != PageWait.NONE) return stringResource(R.string.paginating_stream)
    // A hit is stable in source space. Its absolute page number only becomes
    // meaningful once the earlier files have been counted. Drop the previous
    // result immediately when changing hits or replacing the paginator.
    val page by androidx.compose.runtime.key(book, hit) {
        produceState<Int?>(null, book, hit) { value = book?.findStablePageForSearchResult(hit) }
    }
    return page?.let { stringResource(R.string.library_content_search_page, it + 1) }
        ?: stringResource(R.string.library_content_search_chapter, hit.locationInSource + 1)
}

@Composable
internal fun EpubReaderSearchOverlay(
    session: EpubSearchSession,
    book: BookPaginator?,
    pageWait: PageWait,
    onNavigateResult: (Int) -> Unit,
    onDone: (Int) -> Unit,
    visiblePage: () -> Int,
    bottomInset: androidx.compose.ui.unit.Dp,
    abovePreview: Boolean,
    inlineMatches: Boolean,
) {
    val state = session.state
    if (!state.isSearchActive) return
    val hits = state.searchResults
    val index = state.currentSearchResultIndex
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun choose(i: Int) {
        keyboard?.hide()
        focus.clearFocus()
        onNavigateResult(i)
    }
    // Use the free space below the search field when the slider occupies
    // the bottom of the overview. Keep the last line of the preview readable.
    fun BoxScope.strip() = if (abovePreview) Modifier.align(Alignment.TopCenter).padding(top = SharedReaderEpubTopBarHeight)
        else Modifier.align(Alignment.BottomCenter)
    if (state.showSearchResultsPanel && hits.isEmpty() && !state.isSearchInProgress) {
        Box(Modifier.fillMaxSize()) {
            Surface(strip().fillMaxWidth()) {
                Text(stringResource(if (session.failed) R.string.epub_query_failed else R.string.epub_query_empty),
                    Modifier.padding(bottom = bottomInset).padding(16.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite })
            }
        }
    } else if (state.showSearchResultsPanel) {
        Surface(Modifier.padding(top = SharedReaderEpubTopBarHeight).fillMaxSize()) {
            Column(Modifier.padding(bottom = bottomInset)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 24.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                    verticalAlignment = Alignment.CenterVertically) {
                    if (state.isSearchInProgress) {
                        Spacer(Modifier.weight(1f))
                        CircularProgressIndicator(Modifier.size(24.dp))
                    } else if (!session.failed) {
                        Text(pluralStringResource(R.plurals.library_content_search_match_count, hits.size, hits.size))
                    }
                }
                LazyColumn(state = session.list) {
                    itemsIndexed(hits, key = { _, hit -> "${hit.locationInSource}:${hit.occurrenceIndexInLocation}" }) { i, hit ->
                        val requester = remember { FocusRequester() }
                        val mark = MaterialTheme.colorScheme.primaryContainer
                        val ink = MaterialTheme.colorScheme.onPrimaryContainer
                        val snippet = remember(hit, mark, ink) {
                            buildAnnotatedString {
                                append(hit.snippet)
                                for (range in hit.snippet.spanStyles) {
                                    addStyle(SpanStyle(color = ink, background = mark), range.start, range.end)
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth().focusRequester(requester).clickable { choose(i) }
                            .padding(start = 20.dp, end = 24.dp, top = 16.dp, bottom = 16.dp)) {
                            Icon(Icons.Default.Search, null, Modifier.size(24.dp))
                            Spacer(Modifier.width(20.dp))
                            Column {
                                Text(hit.locationTitle, style = MaterialTheme.typography.titleMedium)
                                Text(SearchLocation(hit, book, pageWait), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(12.dp))
                                Text(snippet, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                        LaunchedEffect(session.returnFocus) {
                            if (session.returnFocus == i) requester.requestFocus()
                        }
                    }
                }
            }
        }
    } else if (!inlineMatches && index in hits.indices) {
        val hit = hits[index]
        Box(Modifier.fillMaxSize()) {
            Surface(strip().fillMaxWidth()) {
                Column(Modifier.padding(bottom = bottomInset).semantics { liveRegion = LiveRegionMode.Polite },
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    // Paginated overview has a fixed caption under the paper.
                    if (!abovePreview) {
                        val location = if (pageWait != PageWait.NONE) {
                            stringResource(R.string.paginating_stream)
                        } else if (session.dragged) {
                            stringResource(R.string.library_content_search_page, visiblePage() + 1)
                        } else if (session.atOrigin) {
                            session.origin?.pageIndex?.let { stringResource(R.string.library_content_search_page, it + 1) }
                                ?: stringResource(R.string.library_content_search_chapter, (session.origin?.chapterIndex ?: 0) + 1)
                        } else SearchLocation(hit, book, pageWait)
                        Text(listOf(if (session.atOrigin || session.dragged) "" else hit.locationTitle, location).filter { it.isNotBlank() }
                            .joinToString("  \u00b7  "), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                    }
                    MatchControls(index, hits.size, onDone, ::choose)
                }
            }
        }
    }
}

@Composable
private fun MatchControls(
    index: Int,
    count: Int,
    onDone: (Int) -> Unit,
    choose: (Int) -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
) {
    val ordinal = pluralStringResource(R.plurals.epub_query_ordinal, count, index + 1, count)
    BoxWithConstraints(modifier.padding(horizontal = 8.dp)) {
        val width = maxWidth
        val stacked = stackMatches(width, androidx.compose.ui.platform.LocalDensity.current.fontScale)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (stacked) Text(ordinal)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    TextButton(onClick = { onDone(index) }) { Text(stringResource(R.string.action_done)) }
                }
                if (!stacked) Text(ordinal, Modifier.widthIn(max = width - 192.dp), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                    IconButton(onClick = { choose(index - 1) }, enabled = index > 0) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.reader_search_previous_result))
                    }
                    IconButton(onClick = { choose(index + 1) }, enabled = index < count - 1) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.reader_search_next_result))
                    }
                }
            }
        }
    }
}
