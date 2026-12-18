package io.github.fpqc.doxa.paginatedreader

import io.github.fpqc.doxa.epub.EpubChapter
import io.github.fpqc.doxa.shared.reader.toMobileEpubExtractionCacheChapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MeasuredPageIdentityTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun firstReopenAndWorkerAgreeWithImportButChangedSourceInvalidatesPages() {
        val file = folder.newFile("one.xhtml")
        val text = "A sentence. ".repeat(90_000)
        file.writeText("<p>$text</p>")
        val fresh = EpubChapter("0", file.name, "Book", file.name, text, "")
        val reopened = fresh.toMobileEpubExtractionCacheChapter()
        fun version(chapter: EpubChapter) = chapterContentVersion(chapter, folder.root.path)

        val original = version(fresh)
        assertEquals(original, version(reopened))
        assertEquals(original, sharedPaginationChapterContentVersion(
            file.name, file.name, "", text.length, text.hashCode(), file.length(), file.crc32OrZero()
        ))
        file.writeText("<p>B${text.drop(1)}</p>")
        assertNotEquals(original, version(reopened))
    }

    @Test fun missingAndInlineSourcesKeepTheirContentChecks() {
        val chapter = EpubChapter("0", "a", "Book", "a", "cat", "")
        fun version(value: EpubChapter) = chapterContentVersion(value, folder.root.path)
        assertNotEquals(version(chapter), version(chapter.copy(plainTextContent = "dog")))
        folder.newFile("a").writeText("same")
        assertNotEquals(version(chapter.copy(htmlContent = "cat")), version(chapter.copy(htmlContent = "dog")))
    }
}
