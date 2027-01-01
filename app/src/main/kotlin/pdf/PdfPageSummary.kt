package io.github.fpqc.doxa.pdf

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.fpqc.doxa.AiHubBottomSheet
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.SummaryCacheManager
import io.github.fpqc.doxa.callByokGeminiInlineAi
import io.github.fpqc.doxa.epubreader.ReaderAiRequest
import io.github.fpqc.doxa.pdf.data.VirtualPage
import io.github.fpqc.doxa.shared.ReaderAiFeature
import io.github.fpqc.doxa.shared.SUMMARY_LANGUAGE_INSTRUCTION
import io.github.fpqc.doxa.shared.SummarizationResult
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import timber.log.Timber

internal fun pdfSummarySource(display: Int, layout: List<VirtualPage>): Int? =
    if (layout.isEmpty()) display.takeIf { it >= 0 }
    else (layout.getOrNull(display) as? VirtualPage.PdfPage)?.pdfIndex?.takeIf { it >= 0 }

/** Owned by a single open document. A layout edit can replace the source under a stationary cursor. */
internal class PdfPageSummary {
    private var request by mutableStateOf<ReaderAiRequest?>(null)
    private var source: Int? = null
    val active get() = request != null

    fun forPage(display: Int, original: Int?): ReaderAiRequest? =
        if (source == original) request?.forChapter(display) else null

    fun retain(display: Int, original: Int?) {
        if (forPage(display, original) == null) clear()
    }

    fun clear() {
        request?.clear()
        request = null
        source = null
    }

    fun start(
        scope: CoroutineScope,
        display: Int,
        original: Int?,
        save: suspend (String) -> Unit,
        generate: suspend ((SummarizationResult) -> Unit) -> Unit,
    ) {
        clear()
        source = original
        request = ReaderAiRequest().also { it.start(scope, display, save = save, generate = generate) }
    }
}

@Composable
internal fun PdfSummaryOverlay(
    visible: Boolean,
    bookId: String,
    bookTitle: String,
    document: ReaderDocument?,
    displayPage: Int,
    layout: List<VirtualPage>,
    isMainTtsActive: Boolean,
    onDismiss: () -> Unit,
) {
    val summary = remember(bookId, document) { PdfPageSummary() }
    DisposableEffect(summary) { onDispose { summary.clear() } }
    if (!visible && !summary.active) return
    val source = pdfSummarySource(displayPage, layout)
    val current = summary.forPage(displayPage, source)
    if (current == null && summary.active) SideEffect { summary.retain(displayPage, source) }
    val scope = rememberCoroutineScope()
    if (!visible) return

    val context = LocalContext.current
    // The sheet also reads the cache directly, before a generation request exists.
    val cache = remember(context, bookId, document, source != null) {
        if (document != null && source != null) SummaryCacheManager.forPdf(context, bookId) else null
    }
    val title = context.getString(R.string.pdf_page_short, displayPage + 1)
    key(summary, bookTitle, cache) {
        AiHubBottomSheet(
            bookTitle = bookTitle,
            currentChapterIndex = source ?: -1,
            chapterTitle = title,
            summaryCacheManager = cache,
            summarizationResult = current?.result,
            isSummarizationLoading = current?.loading == true,
            onClearSummary = summary::clear,
            onGenerateSummary = { force ->
                summary.start(scope, displayPage, source, save = { text ->
                    if (cache != null && source != null) withContext(Dispatchers.IO) {
                        ensureActive()
                        val originalTitle = context.getString(R.string.pdf_page_short, source + 1)
                        cache.saveSummary(bookTitle, source, originalTitle, text)
                    }
                }) { emit ->
                    val cached = if (force || cache == null || source == null) null else withContext(Dispatchers.IO) {
                        cache.getSummary(bookTitle, source)
                    }
                    if (cached != null) emit(SummarizationResult(summary = cached, isCacheHit = true))
                    else generatePdfSummary(context, document, source, emit)
                }
            },
            onDismiss = onDismiss,
            isMainTtsActive = isMainTtsActive,
        )
    }
}

private suspend fun generatePdfSummary(
    context: Context,
    document: ReaderDocument?,
    page: Int?,
    emit: (SummarizationResult) -> Unit,
) {
    if (page == null || document == null) {
        val message = if (page == null) R.string.pdf_error_blank_page_summary else R.string.pdf_error_document_not_loaded
        emit(SummarizationResult(error = context.getString(message)))
        return
    }
    withContext(Dispatchers.IO) {
        try {
            val bitmap = renderPageToBitmap(document, page) ?: error("Could not render page to bitmap.")
            val base64Image = try {
                ensureActive()
                val output = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, output)
                Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
            } finally {
                bitmap.recycle()
            }
            ensureActive()
            callByokGeminiInlineAi(
                context = context,
                feature = ReaderAiFeature.SUMMARIZE,
                mimeType = "image/jpeg",
                base64Data = base64Image,
                systemInstruction = "You are an expert in analyzing visual content. You will be given an image of a page. Describe what is happening, identify key information, and summarize the text. Do not add a preamble. $SUMMARY_LANGUAGE_INSTRUCTION",
                temperature = 0.2,
                maxTokens = 8192,
                onUpdate = { ensureActive(); emit(SummarizationResult(summary = it)) },
                onError = { ensureActive(); emit(SummarizationResult(error = it)) },
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Timber.e(e, "Exception during PDF page summarization")
            emit(SummarizationResult(error = context.getString(R.string.error_occurred_format, e.localizedMessage)))
        }
    }
}
