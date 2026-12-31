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
import kotlinx.coroutines.Dispatchers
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
    if (content.isBlank()) {
        onError(context.getString(R.string.ai_error_book_content_empty))
        onFinish()
        return
    }
    Timber.d("Starting summarization for content of length: ${content.length}")

    if (BuildConfig.IS_OFFLINE) {
        onError(context.getString(R.string.ai_error_offline_oss))
        onFinish()
        return
    }
    callByokTextAi(
        context = context,
        feature = AiFeature.SUMMARIZE,
        systemInstruction = SUMMARIZE_SYSTEM_INSTRUCTION,
        userPrompt = content,
        temperature = 0.2,
        maxTokens = 8192,
        onUpdate = onUpdate,
        onError = onError
    )
    onFinish()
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

    val pastSummaries = mutableListOf<String>()
    val chapters = epubBook.chapters

    // 1. Fetch Past Summaries
    for (i in 0 until chapterIndex) {
        onProgressUpdate("Analyzing Chapter ${i + 1}...")

        val cached = summaryCacheManager.getSummary(epubBook.title, i)
        if (cached != null) {
            pastSummaries.add(cached)
        } else {
            val textToSummarize = paginator?.getPlainTextForChapter(i) ?: withContext(Dispatchers.IO) {
                try {
                    val chapter = chapters[i]
                    val doc = Jsoup.parse(File(epubBook.extractionBasePath, chapter.contentFilePath()), "UTF-8")
                    doc.body().text()
                } catch (_: Exception) { "" }
            }

            if (textToSummarize.length > 100) {
                val sb = StringBuilder()
                val latch = kotlinx.coroutines.CompletableDeferred<Boolean>()

                summarizeBookContent(
                    content = textToSummarize,
                    context = context,
                    onUpdate = { sb.append(it) },
                    onError = {
                        Timber.e("Failed to summarize Ch $i for recap: $it")
                        latch.complete(false)
                    },
                    onFinish = {
                        latch.complete(true)
                        val summary = sb.toString()
                        if (summary.isNotBlank()) {
                            val chapterTitle = chapters.getOrNull(i)?.title ?: "Chapter ${i + 1}"
                            summaryCacheManager.saveSummary(epubBook.title, i, chapterTitle, summary)
                            pastSummaries.add(summary)
                        }
                    }
                )

                val success = latch.await()
                if (success && sb.isNotEmpty()) {
                    val summary = sb.toString()

                    val chapterTitle = chapters.getOrNull(i)?.title ?: "Chapter ${i + 1}"

                    summaryCacheManager.saveSummary(
                        bookTitle = epubBook.title,
                        chapterIndex = i,
                        chapterTitle = chapterTitle,
                        summary = summary
                    )
                    pastSummaries.add(summary)
                }
            }
        }
        // Small delay to prevent rate limits
        if (pastSummaries.isNotEmpty() && !summaryCacheManager.hasSummary(epubBook.title, i)) {
            delay(500)
        }
    }

    // 2. Get Current Context
    onProgressUpdate("Reading current position...")

    val currentChapterText = paginator?.getPlainTextForChapter(chapterIndex)
        ?: withContext(Dispatchers.IO) {
            try {
                Jsoup.parse(File("${epubBook.extractionBasePath}/${chapters[chapterIndex].htmlFilePath}"), "UTF-8").body().text()
            } catch (_: Exception) { "" }
        }

    val endIndex = characterLimit.coerceIn(0, currentChapterText.length)
    val textSoFar = currentChapterText.substring(0, endIndex)

    // Fallback if text is blank
    val finalContextText = if (textSoFar.isBlank() && currentChapterText.isNotEmpty()) {
        currentChapterText.take(500)
    } else {
        textSoFar
    }

    onProgressUpdate("Generating Recap...")
    fetchRecap(
        pastSummaries = pastSummaries,
        currentText = finalContextText,
        context = context,
        onUpdate = { chunk -> onResultUpdate(chunk) },
        onError = { error -> onError(error) },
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
