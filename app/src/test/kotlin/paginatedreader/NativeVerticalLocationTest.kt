package io.github.fpqc.doxa.paginatedreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeVerticalLocationTest {

    @Test
    fun autoScrollWaitsForTheFinalFileToLoadAndBeMeasured() {
        val chapters = listOf(
            NativeVerticalFlowChapter(0, null, emptyList()),
            NativeVerticalFlowChapter(1, null, emptyList(), isLoaded = false)
        )
        val loading = buildNativeVerticalFlowItems(chapters)
        val placeholderKey = loading.last().key
        assertFalse(isSettledVerticalItem(loading.last(), placeholderKey))

        val loaded = buildNativeVerticalFlowItems(chapters.map { it.copy(isLoaded = true) })
        assertEquals(loading.size, loaded.size)
        assertFalse(isSettledVerticalItem(loaded.last(), placeholderKey))
        assertTrue(isSettledVerticalItem(loaded.last(), loaded.last().key))
    }

    @Test
    fun aShortLastFileCanStillHaveAPendingFileAboveIt() {
        val chapters = List(3) { NativeVerticalFlowChapter(it, null, emptyList(), isLoaded = it != 1) }
        val items = buildNativeVerticalFlowItems(chapters)
        assertTrue(isSettledVerticalItem(items.last(), items.last().key))
        assertFalse(items.all { isSettledVerticalItem(it, it.key) })
        assertTrue(items.filter { it.chapterIndex == 2 }.all { isSettledVerticalItem(it, it.key) })
    }

    @Test
    fun largePrecedingLoadKeepsTheSameBlockAndDoesNotShiftForGaps() {
        assertEquals(628, indexAfterBackfill(251, 12, 11, 378))
        assertEquals(null, indexAfterBackfill(251, 12, 12, 378))
        assertEquals(null, indexAfterBackfill(251, 12, 13, 378))
        assertEquals(null, indexAfterBackfill(251, 12, 11, 0))
        assertEquals(null, indexAfterBackfill(251, 12, 11, 1))
    }

    @Test
    fun shortFinalDocumentWaitsOnlyForVisibleEarlierPlaceholders() {
        val chapters = List(5) { NativeVerticalFlowChapter(it, null, emptyList(), isLoaded = it == 3) }
        val items = buildNativeVerticalFlowItems(chapters)
        assertEquals(2, precedingPlaceholder(items, 3))
        assertEquals(null, precedingPlaceholder(items.filter { it.chapterIndex >= 3 }, 3))
        assertEquals(null, precedingPlaceholder(items, 0))
        val filled = buildNativeVerticalFlowItems(chapters.map { it.copy(isLoaded = true) })
        assertEquals(null, precedingPlaceholder(filled, 3))
    }

    @Test
    fun `compat page follows native progress`() {
        assertEquals(0, nativeVerticalCompatPageForProgress(0f, 101))
        assertEquals(50, nativeVerticalCompatPageForProgress(50f, 101))
        assertEquals(100, nativeVerticalCompatPageForProgress(100f, 101))
    }

    @Test
    fun `progress follows compat page`() {
        assertEquals(0f, nativeVerticalProgressForCompatPage(0, 101), 0.001f)
        assertEquals(50f, nativeVerticalProgressForCompatPage(50, 101), 0.001f)
        assertEquals(100f, nativeVerticalProgressForCompatPage(100, 101), 0.001f)
    }

    @Test
    fun `progress target skips zero weight chapter gaps`() {
        val weights = listOf(0, 100, 300, 600)

        assertEquals(1, nativeVerticalProgressToItemIndex(weights, 0f))
        assertEquals(2, nativeVerticalProgressToItemIndex(weights, 25f))
        assertEquals(3, nativeVerticalProgressToItemIndex(weights, 100f))
    }

    private fun sample(index: Int, offset: Int, size: Int) = NativeVerticalViewportSample(
        firstVisiblePageIndex = index,
        firstVisiblePageScrollOffset = offset,
        firstVisibleItemSize = size,
        isAtStart = false,
        isAtEnd = false,
        totalPageCount = 100,
        layoutTick = 0,
        initialScrollComplete = true
    )

    @Test
    fun indexedScrollMatchesProgressAndChapterMathAcrossGapsAndBackfill() {
        val paragraph = ParagraphBlock(androidx.compose.ui.text.AnnotatedString("a".repeat(100)), blockIndex = 0)
        val loading = NativeVerticalFlowChapter(1, null, emptyList(), isLoaded = false, estimatedLocationWeight = 300)
        val empty = NativeVerticalFlowChapter(0, null, emptyList())
        val last = NativeVerticalFlowChapter(2, null, listOf(paragraph))
        val loaded = loading.copy(isLoaded = true, blocks = listOf(paragraph, paragraph.copy(blockIndex = 1)))
        for (chapters in listOf(emptyList(), listOf(empty), listOf(empty, loading, last, empty.copy(chapterIndex = 3)),
            listOf(empty, loaded, last, empty.copy(chapterIndex = 3)))) {
            val items = buildNativeVerticalFlowItems(chapters)
            val index = NativeVerticalScrollIndex(items)
            val weights = items.map { it.locationWeight }
            val ids = items.map { it.chapterIndex }
            for (i in -1..items.size) for (offset in listOf(-4, 0, 1, 123, 500, 1000, 2000)) {
                val size = if (offset == 1) 0 else 1000
                val sample = sample(i, offset, size)
                assertEquals(estimateNativeVerticalWeightedScrollProgressPercent(weights, i, offset, size),
                    index.progressPercent(sample))
                for (pages in listOf(null, 0, 1, 19)) {
                    assertEquals(nativeVerticalChapterPageInfoForScroll(ids, weights, i, offset, size, pages),
                        index.chapterPageInfo(sample, pages))
                }
            }
            for (percent in -1..101) {
                assertEquals(nativeVerticalProgressToItemIndex(weights, percent.toFloat()),
                    index.itemIndexForProgress(percent.toFloat()))
            }
        }
    }

    @Test
    fun viewportUpdatesAndSeeksDoNotRescanTheFlow() {
        var reads = 0
        val item = NativeVerticalFlowItem("block", 0, 0, null, NativeVerticalFlowItemKind.BLOCK, 100)
        val items = object : AbstractList<NativeVerticalFlowItem>() {
            override val size = 20_000
            override fun get(index: Int): NativeVerticalFlowItem {
                reads++
                return item
            }
        }
        val index = NativeVerticalScrollIndex(items)
        assertEquals(items.size, reads)
        repeat(100) { step ->
            val viewport = sample(19_999, step, 100)
            assertNotNull(index.progressPercent(viewport))
            assertEquals(20, index.chapterPageInfo(viewport, 20)?.currentPage)
            assertNotNull(index.itemIndexForProgress(step.toFloat()))
        }
        assertEquals(items.size, reads)
    }

    @Test
    fun `scroll progress updates within visible item offset`() {
        val weights = listOf(100, 300, 600)
        val halfScrolled = estimateNativeVerticalWeightedScrollProgressPercent(
            itemWeights = weights,
            firstVisibleItemIndex = 1,
            firstVisibleItemScrollOffset = 500,
            firstVisibleItemSize = 1000
        )
        val fullyScrolled = estimateNativeVerticalWeightedScrollProgressPercent(
            itemWeights = weights,
            firstVisibleItemIndex = 1,
            firstVisibleItemScrollOffset = 1000,
            firstVisibleItemSize = 1000
        )

        assertNotNull(halfScrolled)
        assertEquals(25f, halfScrolled!!, 0.001f)
        assertNotNull(fullyScrolled)
        assertEquals(40f, fullyScrolled!!, 0.001f)
    }

    @Test
    fun `chapter page info uses chapter local locator offset`() {
        val pageInfo = nativeVerticalChapterPageInfo(
            chapterCharOffset = 500,
            chapterLengthChars = 1000,
            chapterPageCount = 11,
            compatPageIndex = 900,
            chapterStartPageIndex = 850
        )

        assertEquals(6, pageInfo?.currentPage)
        assertEquals(11, pageInfo?.totalPages)
    }

    @Test
    fun `chapter page info falls back to absolute page within chapter`() {
        val pageInfo = nativeVerticalChapterPageInfo(
            chapterCharOffset = null,
            chapterLengthChars = 0,
            chapterPageCount = 7,
            compatPageIndex = 24,
            chapterStartPageIndex = 20
        )

        assertEquals(5, pageInfo?.currentPage)
        assertEquals(7, pageInfo?.totalPages)
    }

    @Test
    fun `chapter page info follows scroll weight within current chapter`() {
        val pageInfo = nativeVerticalChapterPageInfoForScroll(
            itemChapterIndices = listOf(0, 0, 1, 1),
            itemWeights = listOf(100, 300, 100, 300),
            firstVisibleItemIndex = 1,
            firstVisibleItemScrollOffset = 500,
            firstVisibleItemSize = 1000,
            chapterPageCount = 9
        )

        assertEquals(6, pageInfo?.currentPage)
        assertEquals(9, pageInfo?.totalPages)
    }

    @Test
    fun `native vertical image model decodes svg data uris for coil svg fetcher`() {
        val model = nativeVerticalImageModelData(
            "data:image/svg+xml,%3Csvg%20viewBox%3D%220%200%2010%2010%22%3E%3Ccircle%20r%3D%225%22%2F%3E%3C%2Fsvg%3E"
        )

        assertTrue(model is SvgData)
        assertEquals("""<svg viewBox="0 0 10 10"><circle r="5"/></svg>""", (model as SvgData).content)
    }

    @Test
    fun `native vertical svg data uri decoding preserves plus signs`() {
        assertEquals(
            """<svg><path d="M1+2"/></svg>""",
            nativeVerticalSvgContentFromDataUri(
                "data:image/svg+xml,%3Csvg%3E%3Cpath%20d%3D%22M1+2%22%2F%3E%3C%2Fsvg%3E"
            )
        )
    }

    @Test
    fun `native vertical persistence locator prefers visible text range`() {
        val location = NativeVerticalLocation(
            locator = Locator(chapterIndex = 2, blockIndex = 10, charOffset = 100),
            chapterIndex = 2,
            progressPercent = 42f,
            compatPageIndex = 20,
            compatTotalPages = 100,
            firstVisibleItemIndex = 4,
            firstVisibleItemScrollOffset = 250,
            firstVisibleItemSize = 1000,
            isAtStart = false,
            isAtEnd = false,
            visibleTextRanges = listOf(
                NativeVerticalVisibleTextRange(
                    chapterIndex = 2,
                    blockIndex = 10,
                    startCharOffset = 380,
                    endCharOffset = 520
                )
            )
        )

        assertEquals(Locator(chapterIndex = 2, blockIndex = 10, charOffset = 380), location.locatorForPersistence())
    }

    @Test
    fun `native vertical initial restore does not fallback to compat page when locator exists`() {
        assertEquals(
            false,
            shouldFallbackNativeVerticalInitialScrollToCompatPage(
                hasInitialLocator = true,
                didLocatorScroll = false
            )
        )
        assertEquals(
            true,
            shouldFallbackNativeVerticalInitialScrollToCompatPage(
                hasInitialLocator = false,
                didLocatorScroll = false
            )
        )
    }

    @Test
    fun `native vertical tts follow centers target offset in viewport`() {
        assertEquals(
            100f,
            nativeVerticalCenteredScrollDelta(
                targetOffsetInViewport = 500f,
                viewportHeight = 800f
            ),
            0.001f
        )
        assertEquals(
            -200f,
            nativeVerticalCenteredScrollDelta(
                targetOffsetInViewport = 200f,
                viewportHeight = 800f
            ),
            0.001f
        )
    }
}
