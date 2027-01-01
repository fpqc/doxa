package io.github.fpqc.doxa.pdf

import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import io.github.fpqc.doxa.pdf.data.VirtualPage
import io.github.fpqc.doxa.shared.SearchResult
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Pixels added to every edge of a PDF-space highlight rect after mapping it to bitmap space.
 *
 * `mapRectToDevice` returns an `android.graphics.Rect`, so each edge is truncated toward zero and can
 * drop up to a pixel of the final glyph. One pixel of growth is imperceptible at text sizes and keeps
 * the highlight from ending just short of its last character. iOS keeps float bounds and needs no
 * equivalent.
 */
private const val PDF_HIGHLIGHT_RECT_TRUNCATION_COMPENSATION_PX = 1

@Stable
internal class PdfPageMarks {
    var allTextPageHighlightRects by mutableStateOf<List<Rect>>(emptyList())
    var pageLinks by mutableStateOf<List<PageLink>>(emptyList())
    var userHighlightScreenRects by mutableStateOf<List<Pair<PdfUserHighlight, List<Rect>>>>(emptyList())
    var standardAnnotScreenRects by mutableStateOf<List<Pair<EmbeddedAnnotation, Rect>>>(emptyList())
    var imageScreenRects by mutableStateOf<List<android.graphics.Rect>>(emptyList())
    var searchFocusedRects by mutableStateOf<List<Rect>>(emptyList())
    var searchAllRects by mutableStateOf<List<Rect>>(emptyList())
}

@Composable
internal fun PdfPageMarks.HighlightEffects(
    raster: PdfPageRaster,
    pdfDocumentItem: ReaderDocument,
    pageIndex: Int,
    virtualPage: VirtualPage?,
    isPdfPage: Boolean,
    pdfPageIndex: Int,
    camera: PdfPageCamera,
    effectiveScale: Float,
    isScrolling: Boolean,
    userHighlights: List<PdfUserHighlight>,
    showAllTextHighlights: Boolean,
    onHighlightLoading: (Boolean) -> Unit,
) = with(raster) {
    LaunchedEffect(raster, userHighlights, actualBitmapWidthPx, actualBitmapHeightPx, currentPageRotation, virtualPage) {
        if (!isPdfPage || actualBitmapWidthPx == 0 || actualBitmapHeightPx == 0 || userHighlights.isEmpty()) {
            userHighlightScreenRects = emptyList()
            return@LaunchedEffect
        }
        withContext(Dispatchers.IO) {
            try {
                pdfDocumentItem.openPage(pdfPageIndex)?.use { page ->
                    val growth = PDF_HIGHLIGHT_RECT_TRUNCATION_COMPENSATION_PX
                    val mapped = userHighlights.map { highlight ->
                        val screenRects = highlight.bounds.map { pdfRectF ->
                            // mapRectToDevice returns an android.graphics.Rect, so each edge is
                            // truncated toward zero and can lose up to 1px of the last glyph. Grow
                            // by a pixel so the highlight always covers its full range instead of
                            // stopping just short of the final character.
                            page.mapRectToDevice(
                                startX = 0,
                                startY = 0,
                                sizeX = actualBitmapWidthPx,
                                sizeY = actualBitmapHeightPx,
                                rotate = currentPageRotation,
                                coords = pdfRectF
                            ).let { mapped ->
                                Rect(
                                    mapped.left - growth,
                                    mapped.top - growth,
                                    mapped.right + growth,
                                    mapped.bottom + growth,
                                )
                            }
                        }
                        highlight to screenRects
                    }
                    withContext(Dispatchers.Main) {
                        userHighlightScreenRects = mapped
                    }
                }
            } catch (e: Exception) {
                Timber.e(e, "Failed to map user highlights to screen rects")
            }
        }
    }


    LaunchedEffect(
        raster,
        showAllTextHighlights, pageIndex, pdfDocumentItem, actualBitmapWidthPx, camera.scale, isScrolling, virtualPage
    ) {
        if (!isPdfPage) {
            if (allTextPageHighlightRects.isNotEmpty()) {
                allTextPageHighlightRects = emptyList()
            }
            return@LaunchedEffect
        }

        if (isScrolling) {
            return@LaunchedEffect
        }

        if (effectiveScale > 1f) {
            if (allTextPageHighlightRects.isNotEmpty()) {
                allTextPageHighlightRects = emptyList()
            }
            return@LaunchedEffect
        }

        if (!showAllTextHighlights) {
            if (allTextPageHighlightRects.isNotEmpty()) {
                allTextPageHighlightRects = emptyList()
            }
            return@LaunchedEffect
        }

        if (actualBitmapWidthPx == 0 || actualBitmapHeightPx == 0) {
            return@LaunchedEffect
        }

        onHighlightLoading(true)

        var rects: List<Rect> = emptyList()
        var tempPage: ReaderPage? = null

        try {
            withContext(Dispatchers.IO) {
                tempPage = pdfDocumentItem.openPage(pdfPageIndex)
                tempPage?.openTextPage()?.use { textPage ->
                    val charCount = textPage.textPageCountChars()
                    if (charCount > 0) {
                        val pdfRectsF =
                            textPage.textPageGetRectsForRanges(intArrayOf(0, charCount))?.map {
                                it.rect
                            } ?: emptyList()

                        if (pdfRectsF.isNotEmpty()) {
                            val mappedScreenRects = pdfRectsF.mapNotNull { pdfRectF ->
                                tempPage?.mapRectToDevice(
                                    startX = 0,
                                    startY = 0,
                                    sizeX = actualBitmapWidthPx,
                                    sizeY = actualBitmapHeightPx,
                                    rotate = currentPageRotation,
                                    coords = pdfRectF
                                )?.takeIf { it.width() > 0 && it.height() > 0 }
                            }
                            if (mappedScreenRects.isNotEmpty()) {
                                rects = mappedScreenRects
                                Timber.d(
                                    "Found ${rects.size} rects for all-text highlight via PDFium."
                                )
                            }
                        } else {
                            Timber.d(
                                "PDFium's textPageGetRectsForRanges returned no rects for page $pageIndex."
                            )
                        }
                    } else {
                        Timber.d("PDFium found 0 characters on page $pageIndex.")
                    }
                }
            }
        } catch (e: Exception) {
            Timber.e(e, "Error getting all-text highlights via PDFium")
        } finally {
            withContext(NonCancellable) {
                withContext(Dispatchers.IO) {
                    try {
                        tempPage?.close()
                    } catch (e: Exception) {
                        Timber.w("Error closing tempPage in highlights: ${e.message}")
                    }
                }
            }
        }

        allTextPageHighlightRects = rects
        onHighlightLoading(false)
    }
}

@Composable
internal fun PdfPageMarks.LinkAndImageEffect(
    raster: PdfPageRaster,
    pdfDocumentItem: ReaderDocument,
    pageIndex: Int,
    virtualPage: VirtualPage?,
    isPdfPage: Boolean,
    pdfPageIndex: Int,
    linkVerticalPaddingPx: Int,
) = with(raster) {
    LaunchedEffect(raster, pageIndex, pdfDocumentItem, actualBitmapWidthPx, actualBitmapHeightPx, virtualPage) {
        if (!isPdfPage || actualBitmapWidthPx == 0 || actualBitmapHeightPx == 0) {
            if (pageLinks.isNotEmpty()) pageLinks = emptyList()
            if (standardAnnotScreenRects.isNotEmpty()) standardAnnotScreenRects = emptyList()
            if (imageScreenRects.isNotEmpty()) imageScreenRects = emptyList()
            return@LaunchedEffect
        }

        withContext(Dispatchers.IO) {
            val allLinks = mutableListOf<PageLink>()
            var mappedAnnots = emptyList<Pair<EmbeddedAnnotation, Rect>>()
            var mappedImageRects = emptyList<android.graphics.Rect>()
            val annotLink = 2

            try {
                pdfDocumentItem.openPage(pdfPageIndex)?.use { pageWrapper ->

                    // 1. Extract Links (Method 1: Annotations)
                    try {
                        val annotationLinks = pageWrapper.getLinks()
                        if (annotationLinks.isNotEmpty()) {
                            val mappedAnnotationLinks = annotationLinks.mapNotNull { link ->
                                val uri = link.uri
                                val destPageIdx = link.destPageIdx
                                val bounds = link.bounds

                                if (isActionablePdfLinkTarget(uri, destPageIdx)) {
                                    val deviceRect = pageWrapper.mapRectToDevice(
                                        startX = 0, startY = 0,
                                        sizeX = actualBitmapWidthPx, sizeY = actualBitmapHeightPx,
                                        rotate = currentPageRotation, coords = bounds
                                    )
                                    buildPdfPageLink(
                                        highlightBounds = deviceRect.toPdfIntBounds(),
                                        verticalTapPaddingPx = linkVerticalPaddingPx,
                                        url = uri,
                                        destPageIdx = destPageIdx,
                                        source = LinkSource.ANNOTATION,
                                    )
                                } else null
                            }
                            allLinks.addAll(mappedAnnotationLinks)
                        }
                    } catch (e: Exception) {
                        Timber.e(e, "Error fetching annotation links")
                    }

                    // 2. Extract Links (Method 2: Text)
                    try {
                        pageWrapper.openTextPage().use { textPage ->
                            textPage.loadWebLink()?.use { webLinks ->
                                val webLinkCount = webLinks.countWebLinks()
                                for (linkIndex in 0 until webLinkCount) {
                                    val rawUrl = webLinks.getURL(linkIndex, 2048)
                                    val url = rawUrl?.substringBefore('\u0000')
                                    if (url.isNullOrBlank()) continue

                                    val rectCount = webLinks.countRects(linkIndex)
                                    for (rectIndex in 0 until rectCount) {
                                        val pdfRect = webLinks.getRect(linkIndex, rectIndex)
                                        val deviceRect = pageWrapper.mapRectToDevice(
                                            0, 0, actualBitmapWidthPx, actualBitmapHeightPx,
                                            currentPageRotation, pdfRect
                                        )
                                        buildPdfPageLink(
                                            highlightBounds = deviceRect.toPdfIntBounds(),
                                            verticalTapPaddingPx = linkVerticalPaddingPx,
                                            url = url,
                                            destPageIdx = null,
                                            source = LinkSource.TEXT_CONTENT,
                                        )?.let(allLinks::add)
                                    }
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Timber.e(e, "Error fetching web links")
                    }

                    val nativeExtraction = (pageWrapper as? PdfPageWrapper)?.extractNativePageOverlays(
                        bitmapWidthPx = actualBitmapWidthPx,
                        bitmapHeightPx = actualBitmapHeightPx,
                        pageRotation = currentPageRotation,
                        pageIndex = pageIndex,
                        linkAnnotationSubtype = annotLink
                    )

                    if (nativeExtraction == null) {
                        Timber.tag("PdfCommentDebug").w("Page $pageIndex: Native overlay extraction unavailable for ${pageWrapper::class.java.simpleName}.")
                    } else {
                        if (!nativeExtraction.resolvedNativePointer) {
                            Timber.tag("PdfCommentDebug").w("Page $pageIndex: Failed to resolve native page pointer.")
                        }
                        mappedImageRects = nativeExtraction.imageScreenRects
                        mappedAnnots = nativeExtraction.annotationScreenRects
                    }
                }
            } catch (e: Exception) {
                if (e !is kotlinx.coroutines.CancellationException) {
                    Timber.e(e, "Failed to load links and annotations for page $pdfPageIndex")
                }
            }

            withContext(Dispatchers.Main) {
                pageLinks = allLinks
                standardAnnotScreenRects = mappedAnnots
                imageScreenRects = mappedImageRects
            }
        }
    }
}

@Composable
internal fun PdfPageMarks.SearchEffect(
    raster: PdfPageRaster,
    pdfDocumentItem: ReaderDocument,
    pageIndex: Int,
    virtualPage: VirtualPage?,
    isPdfPage: Boolean,
    pdfPageIndex: Int,
    searchQuery: String,
    searchResultToHighlight: SearchResult?,
    onSearchHighlightCenterCalculated: ((Float) -> Unit)?,
) = with(raster) {
    LaunchedEffect(
        raster,
        searchQuery, searchResultToHighlight, actualBitmapWidthPx, actualBitmapHeightPx, virtualPage
    ) {
        if (!isPdfPage) {
            searchFocusedRects = emptyList()
            searchAllRects = emptyList()
            return@LaunchedEffect
        }

        if (actualBitmapWidthPx == 0 || searchQuery.isBlank()) {
            searchFocusedRects = emptyList()
            searchAllRects = emptyList()
            return@LaunchedEffect
        }

        val isTargetOnPage = searchResultToHighlight?.locationInSource == pageIndex
        var foundAll: List<Rect> = emptyList()
        var foundFocused: List<Rect> = emptyList()

        withContext(Dispatchers.IO) {
            try {
                pdfDocumentItem.openPage(pdfPageIndex)?.use { page ->
                    page.openTextPage().use { textPage ->
                        val charCount = textPage.textPageCountChars()
                        if (charCount > 0) {
                            val fullText = textPage.textPageGetText(0, charCount)
                            if (!fullText.isNullOrBlank()) {
                                val occurrences = mutableListOf<Int>()
                                try {
                                    val regex = Regex("(?i)\\b${Regex.escape(searchQuery)}")
                                    val matches = regex.findAll(fullText)
                                    matches.forEach { matchResult ->
                                        occurrences.add(matchResult.range.first)
                                    }
                                } catch (_: Exception) {
                                    var lastIndex = -1
                                    while (true) {
                                        lastIndex = fullText.indexOf(
                                            searchQuery, lastIndex + 1, ignoreCase = true
                                        )
                                        if (lastIndex == -1) break
                                        occurrences.add(lastIndex)
                                    }
                                }

                                if (occurrences.isNotEmpty()) {
                                    val queryLen = searchQuery.length
                                    val allRectsRaw = occurrences.flatMap { startIndex ->
                                        textPage.textPageGetRectsForRanges(
                                            intArrayOf(startIndex, queryLen)
                                        )?.map { it.rect } ?: emptyList()
                                    }

                                    foundAll = allRectsRaw.mapNotNull { pdfRectF ->
                                        page.mapRectToDevice(
                                            startX = 0,
                                            startY = 0,
                                            sizeX = actualBitmapWidthPx,
                                            sizeY = actualBitmapHeightPx,
                                            rotate = currentPageRotation,
                                            coords = pdfRectF
                                        ).takeIf {
                                            it.width() > 0 && it.height() > 0
                                        }
                                    }

                                    if (isTargetOnPage) {
                                        val targetIdx =
                                            searchResultToHighlight.occurrenceIndexInLocation
                                        if (targetIdx >= 0 && targetIdx < occurrences.size) {
                                            val startIndex = occurrences[targetIdx]
                                            val focusedRectsRaw =
                                                textPage.textPageGetRectsForRanges(
                                                    intArrayOf(startIndex, queryLen)
                                                )?.map { it.rect } ?: emptyList()

                                            foundFocused = focusedRectsRaw.mapNotNull { pdfRectF ->
                                                page.mapRectToDevice(
                                                    startX = 0,
                                                    startY = 0,
                                                    sizeX = actualBitmapWidthPx,
                                                    sizeY = actualBitmapHeightPx,
                                                    rotate = currentPageRotation,
                                                    coords = pdfRectF
                                                ).takeIf {
                                                    it.width() > 0 && it.height() > 0
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Timber.e(e, "Search Highlight: Failed to get rects for page $pageIndex")
            }
        }

        searchAllRects = foundAll
        searchFocusedRects = foundFocused

        if (foundFocused.isNotEmpty() && onSearchHighlightCenterCalculated != null) {
            val unionRect = RectF()
            if (foundFocused.isNotEmpty()) {
                unionRect.set(foundFocused[0])
                for (i in 1 until foundFocused.size) {
                    unionRect.union(RectF(foundFocused[i]))
                }
                onSearchHighlightCenterCalculated(unionRect.centerY())
            }
        }
    }
}

internal suspend fun PdfPageWordSelection.updateSelectionVisuals(
    doc: ReaderDocument,
    pageIdx: Int,
    charRange: Pair<Int, Int>?,
    currentBitmapWidth: Int,
    currentBitmapHeight: Int,
    rotation: Int,
    providedPage: ReaderPage? = null,
    providedTextPage: ReaderTextPage? = null
) {
    if (charRange == null || currentBitmapWidth == 0 || currentBitmapHeight == 0) {
        withContext(Dispatchers.Main) {
            selectedWordScreenRects = emptyList()
            startHandleContentPosition.value = null
            endHandleContentPosition.value = null
        }
        return
    }

    withContext(Dispatchers.IO) {
        var localPage: ReaderPage? = null
        var localTextPage: ReaderTextPage? = null
        val mappedScreenRects = try {
            PdfiumEngineProvider.withPdfium {
                val pageToUse: ReaderPage
                val textPageToUse: ReaderTextPage

                if (providedPage != null && providedTextPage != null) {
                    pageToUse = providedPage
                    textPageToUse = providedTextPage
                } else {
                    val openedPage = doc.openPage(pageIdx)
                    localPage = openedPage
                    val openedTextPage = openedPage?.openTextPage()
                    localTextPage = openedTextPage
                    if (openedPage == null || openedTextPage == null) {
                        return@withPdfium emptyList()
                    }
                    pageToUse = openedPage
                    textPageToUse = openedTextPage
                }

                computePdfSelectionScreenRects(
                    page = pageToUse,
                    textPage = textPageToUse,
                    charRange = charRange,
                    bitmapWidth = currentBitmapWidth,
                    bitmapHeight = currentBitmapHeight,
                    rotation = rotation
                )
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Timber.e(e, "Error updating selection visuals for page $pageIdx, range $charRange: $e")
            emptyList()
        } finally {
            if (localTextPage != null || localPage != null) {
                withContext(NonCancellable) {
                    try {
                        localTextPage?.close()
                    } catch (_: Exception) {
                    }
                    try {
                        localPage?.close()
                    } catch (_: Exception) {
                    }
                }
            }
        }

        withContext(Dispatchers.Main) {
            selectedWordScreenRects = mappedScreenRects
            if (mappedScreenRects.isNotEmpty()) {
                val firstRect = mappedScreenRects.first()
                val lastRect = mappedScreenRects.last()
                startHandleContentPosition.value =
                    Offset(firstRect.left.toFloat(), firstRect.bottom.toFloat())
                endHandleContentPosition.value =
                    Offset(lastRect.right.toFloat(), lastRect.bottom.toFloat())
            } else {
                startHandleContentPosition.value = null
                endHandleContentPosition.value = null
            }
        }
    }
}
