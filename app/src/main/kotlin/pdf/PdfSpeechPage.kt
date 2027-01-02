package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.paginatedreader.TtsChunk
import io.github.fpqc.doxa.tts.splitTextIntoChunksWithSourceOffsets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

internal suspend fun ReaderDocument.readSpeechPage(pageIndex: Int, selection: Int?): PdfSpeechPage? =
    withContext(Dispatchers.IO) {
        // PDFium reports positions in the original, untrimmed text. Release both
        // native handles before splitting the extracted string.
        val raw = try {
            openPage(pageIndex)?.use { page ->
                page.openTextPage().use { text ->
                    val count = text.textPageCountChars()
                    if (count > 0) text.textPageGetText(0, count) else null
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Timber.e(error, "TTS: Error extracting text via Pdfium for page $pageIndex")
            null
        }
        raw?.let { PdfSpeechPage.prepare(pageIndex, it, selection) }
    }

/** The service returns the original chunk text and ordinal even when the spoken text was replaced. */
internal class PdfSpeechPage private constructor(
    val pageIndex: Int,
    val chunks: List<TtsChunk>,
    val startChunkIndex: Int,
    private val ranges: List<TtsHighlightData>,
) {
    fun highlight(index: Int, text: String?): TtsHighlightData? {
        if (text == null || chunks.getOrNull(index)?.text != text) return null
        return ranges[index]
    }

    companion object {
        fun prepare(pageIndex: Int, raw: String, selection: Int?): PdfSpeechPage? {
            val processed = preprocessTextForTts(raw)
            val spans = splitTextIntoChunksWithSourceOffsets(processed.cleanText)
            if (spans.isEmpty()) return null
            val ranges = ArrayList<TtsHighlightData>(spans.size)
            val chunks = ArrayList<TtsChunk>(spans.size)
            val requested = selection?.coerceIn(0, processed.indexMap.last()) ?: 0
            var first = -1
            for ((index, span) in spans.withIndex()) {
                var clean = span.startOffsetInSource
                var start = processed.indexMap[clean]
                var trim = 0
                // Joining sentences can compress a whitespace run into one space.
                // Walk it once here rather than searching for spoken text on every highlight.
                for ((offset, char) in span.text.withIndex()) {
                    if (!char.isWhitespace()) {
                        while (clean < processed.cleanText.length && processed.cleanText[clean].isWhitespace()) clean++
                    }
                    val rawOffset = processed.indexMap.getOrNull(clean) ?: return null
                    if (first < 0 && rawOffset >= requested) {
                        first = index
                        trim = offset
                        start = rawOffset
                    }
                    clean++
                }
                val end = processed.indexMap[clean - 1] + 1
                ranges.add(TtsHighlightData(start, end - start))
                chunks.add(TtsChunk(span.text.substring(trim), "", index))
            }
            return PdfSpeechPage(pageIndex, chunks, first.coerceAtLeast(0), ranges)
        }
    }
}
