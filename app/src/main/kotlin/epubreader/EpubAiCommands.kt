/*
 * Episteme Reader - A native Android document reader.
 * Copyright (C) 2026 Episteme
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * mail: epistemereader@gmail.com
 */
package io.github.fpqc.doxa.epubreader

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.AiDefinitionPopup
import io.github.fpqc.doxa.AiHubBottomSheet
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.SummaryCacheManager
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.IPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.SummarizationResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Snapshot only when a command is tapped. The paginated fallback is a label,
 * not permission to summarize a chapter the paginator could not identify. */
internal class EpubAiTarget(
    val source: IPaginator?,
    private val page: Int,
    fallback: Int,
    vertical: Boolean,
    private val native: Locator?,
) {
    private val pages = source as? BookPaginator
    val chapter = if (vertical) native?.chapterIndex ?: fallback else pages?.findChapterIndexForPage(page)
    val display = chapter ?: fallback

    fun recapLimit(): Int? {
        if (pages == null || chapter == null) return null
        if (native != null) return native.charOffset.coerceAtLeast(0)
        val start = pages.chapterStartPageIndices[chapter] ?: 0
        return pages.getCharactersScrolledInChapter(chapter, page - start).toInt()
    }
}

@Composable
internal fun rememberEpubAi(
    bookId: String, book: EpubBook, context: Context, tools: EpubReaderDictionaryToolsState, scope: CoroutineScope,
): EpubAiCommands {
    val commands = remember(bookId, context, tools, scope, book) { EpubAiCommands(book, context, tools, scope) }
    DisposableEffect(commands) { onDispose { commands.dispose() } }
    return commands
}

internal class EpubAiCommands(
    private val book: EpubBook,
    private val context: Context,
    tools: EpubReaderDictionaryToolsState,
    private val scope: CoroutineScope,
) {
    val lookups = EpubReaderLookups(context, tools, scope)
    private val cache = SummaryCacheManager(context)
    private val summary = ReaderAiRequest()
    private val recap = ReaderAiRequest()
    private var visible by mutableStateOf(false)

    fun open() { visible = true }

    fun dispose() {
        summary.clear()
        recap.clear()
        lookups.definition.dismiss()
    }

    private fun title(index: Int) =
        book.chapters.getOrNull(index)?.title ?: context.getString(R.string.chapter_number_format, index + 1)

    private fun summarize(target: EpubAiTarget, force: Boolean) {
        val index = target.chapter
        summary.start(scope, target.display, save = { text ->
            if (index != null) withContext(Dispatchers.IO) { cache.saveSummary(book.title, index, title(index), text) }
        }) { emit ->
            if (index == null) {
                emit(SummarizationResult(error = context.getString(R.string.error_could_not_determine_chapter)))
                return@start
            }
            val cached = if (force) null else withContext(Dispatchers.IO) { cache.getSummary(book.title, index) }
            if (cached != null) {
                emit(SummarizationResult(summary = cached, isCacheHit = true))
                return@start
            }
            val text = withContext(Dispatchers.IO) { target.source?.getPlainTextForChapter(index) }
            if (text.isNullOrBlank()) {
                emit(SummarizationResult(error = context.getString(R.string.error_could_not_get_chapter_content)))
                return@start
            }
            summarizeBookContent(
                text, context,
                onUpdate = { emit(SummarizationResult(summary = it)) },
                onError = { emit(SummarizationResult(error = it)) },
                onFinish = {},
            )
        }
    }

    private fun generateRecap(target: EpubAiTarget, error: (String) -> Unit) {
        val limit = target.recapLimit() ?: return error("Wait for book to load fully.")
        recap.start(scope, target.display, revealOnFirstChunk = true) { emit ->
            executeRecapLogic(
                book, target.display, limit, cache, target.source, context,
                onProgressUpdate = {},
                onResultUpdate = { emit(SummarizationResult(summary = it)) },
                onError = { emit(SummarizationResult(error = it)) },
                onFinish = {},
            )
        }
    }

    @Composable
    fun Overlays(active: Boolean, chapter: () -> Int, target: () -> EpubAiTarget, error: (String) -> Unit) {
        if (visible) {
            val index = chapter()
            // Closing the sheet leaves work running. A different chapter retires both slots.
            LaunchedEffect(index) {
                summary.retainChapter(index)
                recap.retainChapter(index)
            }
            val currentSummary = summary.forChapter(index)
            val currentRecap = recap.forChapter(index)
            AiHubBottomSheet(
                bookTitle = book.title,
                currentChapterIndex = index,
                chapterTitle = title(index),
                summaryCacheManager = cache,
                summarizationResult = currentSummary?.result,
                isSummarizationLoading = currentSummary?.loading == true,
                recapResult = currentRecap?.result,
                isRecapLoading = currentRecap?.loading == true,
                onGenerateSummary = { summarize(target(), it) },
                onGenerateRecap = { generateRecap(target(), error) },
                onDismiss = { visible = false },
                onClearSummary = summary::clear,
                onClearRecap = recap::clear,
                isMainTtsActive = active,
            )
        }
        val definition = lookups.definition
        definition.word?.let { word ->
            AiDefinitionPopup(
                word = word,
                result = definition.result,
                isLoading = definition.loading,
                onDismiss = definition::dismiss,
                isMainTtsActive = active,
                onOpenExternalDictionary = { lookups.offline(word, fromPopup = true) },
            )
        }
    }
}
