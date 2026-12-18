@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.fpqc.doxa.shared.ui

import io.github.fpqc.doxa.shared.BookItem
import io.github.fpqc.doxa.shared.pdf.IosPdfOcrLanguagePreferences
import io.github.fpqc.doxa.shared.pdf.IosPdfOcrTextPage
import io.github.fpqc.doxa.shared.pdf.boundsForRange
import io.github.fpqc.doxa.shared.pdf.buildIosPdfOcrTextPage
import io.github.fpqc.doxa.shared.pdf.IosPdfOcrPageCache
import io.github.fpqc.doxa.shared.pdf.SharedPdfSearchResult
import io.github.fpqc.doxa.shared.pdf.IosPdfiumRuntime
import io.github.fpqc.doxa.shared.pdfium.c.FPDF_CloseDocument
import io.github.fpqc.doxa.shared.pdfium.c.FPDF_ClosePage
import io.github.fpqc.doxa.shared.pdfium.c.FPDF_GetPageCount
import io.github.fpqc.doxa.shared.pdfium.c.FPDF_LoadDocument
import io.github.fpqc.doxa.shared.pdfium.c.FPDF_LoadPage
import io.github.fpqc.doxa.shared.pdfium.c.FPDFText_LoadPage
import io.github.fpqc.doxa.shared.pdfium.c.FPDFText_ClosePage
import io.github.fpqc.doxa.shared.pdfium.c.FPDFText_CountChars
import io.github.fpqc.doxa.shared.pdfium.c.FPDFText_GetText
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.get
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import io.github.fpqc.doxa.shared.ios.acquireScopeForBookPath
import io.github.fpqc.doxa.shared.ios.resolveIosReadablePath

private data class IosPdfSearchCacheKey(
    val path: String,
    val fileSize: Long,
    val modifiedAt: Long,
    val passwordHash: Int,
    val languages: List<String>,
)

private data class IosPdfSearchCacheEntry(
    val key: IosPdfSearchCacheKey,
    val index: io.github.fpqc.doxa.shared.pdf.SharedPdfSearchIndex,
    val ocrPages: Map<Int, IosPdfOcrTextPage>,
)

/**
 * Search requests can overlap (for example, a debounced query and highlight-all). Keep the
 * bounded one-document cache as one atomic entry and serialize index construction so callers
 * never observe a key/index/OCR-pages mismatch or duplicate a full-document scan.
 */
private val iosPdfSearchCacheMutex = Mutex()
private var iosPdfSearchCacheEntry: IosPdfSearchCacheEntry? = null

internal actual suspend fun searchSharedMobilePdf(
    book: BookItem,
    query: String,
    password: String?,
): List<SharedPdfSearchResult> = withContext(Dispatchers.Default) {
    iosPdfSearchCacheMutex.withLock {
        searchIosPdfLocked(book, query, password)
    }
}

private suspend fun searchIosPdfLocked(
    book: BookItem,
    query: String,
    password: String?,
): List<SharedPdfSearchResult> {
    // Scope must span the whole index build (resolve + every FPDF_LoadPage).
    val scope = acquireScopeForBookPath(book.path)
    try {
        return searchIosPdfLockedScoped(book, query, password)
    } finally {
        scope?.close()
    }
}

private suspend fun searchIosPdfLockedScoped(
    book: BookItem,
    query: String,
    password: String?,
): List<SharedPdfSearchResult> {
    val resolvedPath = book.path.resolveIosReadablePath() ?: return emptyList()
    if (!NSFileManager.defaultManager.fileExistsAtPath(resolvedPath)) {
        return emptyList()
    }

    val cacheKey = IosPdfSearchCacheKey(
        path = resolvedPath,
        fileSize = book.fileSize,
        modifiedAt = book.fileContentModifiedTimestamp,
        passwordHash = password?.hashCode() ?: 0,
        languages = IosPdfOcrLanguagePreferences.languages,
    )
    iosPdfSearchCacheEntry?.takeIf { it.key == cacheKey }?.let { cached ->
        return cached.index.search(query).withIosPdfOcrBounds(cached.ocrPages)
    }

    val indexed = IosPdfiumRuntime.withPdfium {
        val document = FPDF_LoadDocument(resolvedPath, password) ?: return@withPdfium null
        try {
            val pageCount = FPDF_GetPageCount(document)
            val index = io.github.fpqc.doxa.shared.pdf.SharedPdfSearchIndex(pageCount)
            val ocrCandidates = mutableListOf<Int>()

            for (pageIndex in 0 until pageCount) {
                currentCoroutineContext().ensureActive()
                val page = FPDF_LoadPage(document, pageIndex)
                if (page == null) {
                    index.putPage(pageIndex, "")
                    ocrCandidates += pageIndex
                    continue
                }
                try {
                    val textPage = FPDFText_LoadPage(page)
                    if (textPage == null) {
                        index.putPage(pageIndex, "")
                        ocrCandidates += pageIndex
                        continue
                    }
                    try {
                        val charCount = FPDFText_CountChars(textPage)
                        val pageText = if (charCount > 0) {
                            memScoped {
                                val buffer = allocArray<UShortVar>(charCount + 1)
                                val written = FPDFText_GetText(textPage, 0, charCount, buffer)
                                if (written > 0) {
                                    CharArray(written) { index -> buffer[index].toInt().toChar() }
                                        .concatToString()
                                        .trimEnd('\u0000')
                                } else {
                                    ""
                                }
                            }
                        } else ""
                        index.putPage(pageIndex, pageText)
                        if (pageText.isBlank()) ocrCandidates += pageIndex
                    } finally {
                        FPDFText_ClosePage(textPage)
                    }
                } finally {
                    FPDF_ClosePage(page)
                }
            }
            index to ocrCandidates
        } finally {
            FPDF_CloseDocument(document)
        }
    }
    val (index, ocrCandidates) = indexed ?: return emptyList()

    val ocrPages = buildMap {
        ocrCandidates.forEach { pageIndex ->
            currentCoroutineContext().ensureActive()
            val words = IosPdfOcrPageCache.getOrRecognize(
                resolvedPath,
                pageIndex,
                password,
                IosPdfOcrLanguagePreferences.languages,
            )
            val page = buildIosPdfOcrTextPage(words)
            if (page.text.isNotBlank()) {
                index.putPage(pageIndex, page.text)
                put(pageIndex, page)
            }
        }
    }
    iosPdfSearchCacheEntry = IosPdfSearchCacheEntry(cacheKey, index, ocrPages)
    return index.search(query).withIosPdfOcrBounds(ocrPages)
}

private fun List<SharedPdfSearchResult>.withIosPdfOcrBounds(
    ocrPages: Map<Int, IosPdfOcrTextPage>,
): List<SharedPdfSearchResult> = map { result ->
    val page = ocrPages[result.pageIndex]
    if (page == null) result else result.copy(
        boundsList = page.boundsForRange(result.matchIndex, result.matchLength),
    )
}
