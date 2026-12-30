package io.github.fpqc.doxa.paginatedreader.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkerImageScanTest {
    @Test
    fun ignoresLazyChaptersProseAndImageMarkupInsideComments() {
        for (html in listOf("", "<p>Images &amp; text</p>", "<!-- <img src='unused'> -->")) {
            assertTrue(imageDimensionCandidates(html).isEmpty())
        }
    }

    @Test
    fun preservesHtmlAndSvgImageCandidatesInSourceOrder() {
        val html = "<IMG src='one'><svg><image xlink:href='two'/></svg><Img src='three'>"
        val candidates = imageDimensionCandidates(html)
        assertEquals(listOf("one", "two", "three"), candidates.map {
            it.attr("src").ifBlank { it.attr("xlink:href") }
        })
    }
}
