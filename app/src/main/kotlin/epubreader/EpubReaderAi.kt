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
import timber.log.Timber
import androidx.compose.runtime.Composable
import io.github.fpqc.doxa.AiDefinitionPopup
import io.github.fpqc.doxa.shared.ReaderAiFeature as AiFeature
import io.github.fpqc.doxa.shared.SUMMARY_LANGUAGE_INSTRUCTION
import io.github.fpqc.doxa.shared.AiDefinitionResult
import io.github.fpqc.doxa.AiHubBottomSheet
import io.github.fpqc.doxa.BuildConfig
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.shared.SummarizationResult
import io.github.fpqc.doxa.SummaryCacheManager
import io.github.fpqc.doxa.callByokTextAi
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.epub.contentFilePath
import io.github.fpqc.doxa.fetchRecap
import io.github.fpqc.doxa.paginatedreader.IPaginator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.io.File

/**
 * Handles the raw network streaming for book content summarization.
 */
private const val SUMMARIZE_SYSTEM_INSTRUCTION = "You are an expert in analyzing written content. Provide a concise, easy-to-read summary of the provided chapter. Identify the main ideas, plot points, and themes. Do not add a preamble. $SUMMARY_LANGUAGE_INSTRUCTION"

suspend fun summarizeBookContent(
    content: String,
    context: Context,
    onUpdate: (String) -> Unit,
    onError: (String) -> Unit,
    onFinish: () -> Unit
) {
    requestChapterSummary(content, context, onUpdate, onError)
    onFinish()
}

private suspend fun requestChapterSummary(
    content: String,
    context: Context,
    onUpdate: (String) -> Unit,
    onError: (String) -> Unit,
): Boolean {
    val request = currentCoroutineContext()
    request.ensureActive()
    if (content.isBlank()) {
        onError(context.getString(R.string.ai_error_book_content_empty))
        return false
    }
    Timber.d("Starting summarization for content of length: ${content.length}")

    if (BuildConfig.IS_OFFLINE) {
        onError(context.getString(R.string.ai_error_offline_oss))
        return false
    }
    return callByokTextAi(
        context = context,
        feature = AiFeature.SUMMARIZE,
        systemInstruction = SUMMARIZE_SYSTEM_INSTRUCTION,
        userPrompt = content,
        temperature = 0.2,
        maxTokens = 8192,
        onUpdate = { request.ensureActive(); onUpdate(it) },
        onError = { request.ensureActive(); onError(it) },
    )
}

/** Collect each previous chapter once. A provider may emit text and then return a failure. */
internal suspend fun recapHistory(
    chapterIndex: Int,
    cached: (Int) -> String?,
    chapterText: (Int) -> String,
    summarize: suspend (Int, String, (String) -> Unit) -> Boolean,
    save: (Int, String) -> Unit,
    hasSummary: (Int) -> Boolean,
    onProgressUpdate: (String) -> Unit,
): List<String> {
    val history = mutableListOf<String>()
    for (i in 0 until chapterIndex) {
        val request = currentCoroutineContext()
        request.ensureActive()
        onProgressUpdate("Analyzing Chapter ${i + 1}...")
        val existing = withContext(Dispatchers.IO) { cached(i) }
        if (!existing.isNullOrBlank()) {
            history.add(existing)
        } else {
            val text = withContext(Dispatchers.IO) { chapterText(i) }
            if (text.length > 100) {
                val buffer = StringBuilder()
                val success = summarize(i, text) { chunk ->
                    request.ensureActive()
                    buffer.append(chunk)
                }
                request.ensureActive()
                if (success && buffer.isNotBlank()) {
                    val summary = buffer.toString()
                    withContext(Dispatchers.IO) {
                        ensureActive()
                        save(i, summary)
                    }
                    history.add(summary)
                }
            }
        }
        // Keep the existing backoff for chapters without a saved result.
        if (history.isNotEmpty() && !withContext(Dispatchers.IO) { hasSummary(i) }) delay(500)
    }
    return history
}

/**
 * Orchestrates the logic for generating a Story Recap.
 * Fetches past summaries from cache/network and combines with current context.
 */
suspend fun executeRecapLogic(
    epubBook: EpubBook,
    chapterIndex: Int,
    characterLimit: Int,
    summaryCacheManager: SummaryCacheManager,
    paginator: IPaginator?,
    context: Context,
    onProgressUpdate: (String) -> Unit,
    onResultUpdate: (String) -> Unit,
    onError: (String) -> Unit,
    onFinish: () -> Unit
) {
    Timber.d("executeRecapLogic called. ChapterIndex: $chapterIndex, CharLimit: $characterLimit")

    val chapters = epubBook.chapters
    if (chapterIndex !in chapters.indices) {
        onError(context.getString(R.string.error_could_not_determine_chapter))
        onFinish()
        return
    }
    fun chapterText(index: Int): String {
        paginator?.getPlainTextForChapter(index)?.let { return it }
        return try {
            val file = File(epubBook.extractionBasePath, chapters[index].contentFilePath())
            Jsoup.parse(file, "UTF-8").body().text()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ""
        }
    }

    val pastSummaries = recapHistory(
        chapterIndex = chapterIndex,
        cached = { summaryCacheManager.getSummary(epubBook.title, it) },
        chapterText = ::chapterText,
        summarize = { i, text, append ->
            requestChapterSummary(text, context, append) { error ->
                Timber.e("Failed to summarize Ch $i for recap: $error")
            }
        },
        save = { i, summary ->
            summaryCacheManager.saveSummary(epubBook.title, i, chapters[i].title, summary)
        },
        hasSummary = { summaryCacheManager.hasSummary(epubBook.title, it) },
        onProgressUpdate = onProgressUpdate,
    )
    onProgressUpdate("Reading current position...")
    val currentChapterText = withContext(Dispatchers.IO) { chapterText(chapterIndex) }

    val endIndex = characterLimit.coerceIn(0, currentChapterText.length)
    val textSoFar = currentChapterText.substring(0, endIndex)

    // Fallback if text is blank
    val finalContextText = if (textSoFar.isBlank() && currentChapterText.isNotEmpty()) {
        currentChapterText.take(500)
    } else {
        textSoFar
    }

    val request = currentCoroutineContext()
    request.ensureActive()
    onProgressUpdate("Generating Recap...")
    fetchRecap(
        pastSummaries = pastSummaries,
        currentText = finalContextText,
        context = context,
        onUpdate = { chunk -> request.ensureActive(); onResultUpdate(chunk) },
        onError = { error -> request.ensureActive(); onError(error) },
        onFinish = { onFinish() }
    )
}

/**
 * Container for all AI-related popups and dialogs (Summary, Recap, Definition).
 */
@Composable
fun EpubReaderAiOverlays(
    bookTitle: String,
    currentChapterIndex: Int,
    chapterTitle: String,
    summaryCacheManager: SummaryCacheManager,
    showAiHubSheet: Boolean,
    summarizationResult: SummarizationResult?,
    isSummarizationLoading: Boolean,
    onGenerateSummary: (Boolean) -> Unit,
    recapResult: SummarizationResult?,
    isRecapLoading: Boolean,
    onGenerateRecap: () -> Unit,
    onDismissAiHub: () -> Unit,
    onClearSummary: () -> Unit = {},
    onClearRecap: () -> Unit = {},
    showAiDefinitionPopup: Boolean,
    selectedTextForAi: String?,
    aiDefinitionResult: AiDefinitionResult?,
    isAiDefinitionLoading: Boolean,
    onDismissAiDefinition: () -> Unit,
    isTtsSessionActive: Boolean,
    onOpenExternalDictionary: (String) -> Unit,
) {
    if (showAiHubSheet) {
        AiHubBottomSheet(
            bookTitle = bookTitle,
            currentChapterIndex = currentChapterIndex,
            chapterTitle = chapterTitle,
            summaryCacheManager = summaryCacheManager,
            summarizationResult = summarizationResult,
            isSummarizationLoading = isSummarizationLoading,
            onGenerateSummary = onGenerateSummary,
            recapResult = recapResult,
            isRecapLoading = isRecapLoading,
            onGenerateRecap = onGenerateRecap,
            onDismiss = onDismissAiHub,
            onClearSummary = onClearSummary,
            onClearRecap = onClearRecap,
            isMainTtsActive = isTtsSessionActive,
        )
    }

    if (showAiDefinitionPopup) {
        AiDefinitionPopup(
            word = selectedTextForAi,
            result = aiDefinitionResult,
            isLoading = isAiDefinitionLoading,
            onDismiss = onDismissAiDefinition,
            isMainTtsActive = isTtsSessionActive,
            onOpenExternalDictionary = {
                selectedTextForAi?.let { text -> onOpenExternalDictionary(text) }
            },
        )
    }

}
