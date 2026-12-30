package io.github.fpqc.doxa.epubreader

import androidx.compose.ui.test.junit4.ComposeTestRule
import com.google.common.truth.Truth.assertThat
import io.github.fpqc.doxa.paginatedreader.ConditionalSource
import io.github.fpqc.doxa.shared.UserHighlight
import java.io.File
import java.util.zip.ZipFile

/** The persisted range is in the authored source. Only a live page has a block and character. */
internal fun ComposeTestRule.assertRepairedFixtureHighlight(
    epub: File,
    id: String,
    quote: String,
    persisted: () -> UserHighlight?
) {
    val source = ZipFile(epub).use { zip ->
        fun read(path: String) = zip.getInputStream(requireNotNull(zip.getEntry(path)))
            .bufferedReader().use { it.readText() }

        ConditionalSource.compile(
            read("OEBPS/chapters/chapter-01.xhtml"),
            listOf(read("OEBPS/styles/reader-test.css")),
            language = "en"
        ).text
    }
    val start = source.indexOf(quote)
    check(start > 0 && start == source.lastIndexOf(quote)) { "Expected one unique quote after the opening" }

    // The preferences import can reach Room before the paginator repairs the legacy range.
    var stored: UserHighlight? = null
    waitUntil(timeoutMillis = 90_000) {
        stored = persisted()
        stored?.locator?.sourceAddress == true
    }
    val repaired = requireNotNull(stored)
    assertThat(repaired.id).isEqualTo(id)
    assertThat(repaired.text).isEqualTo(quote)
    with(repaired.locator) {
        assertThat(chapterIndex).isEqualTo(0)
        assertThat(cfi).isEqualTo("doxa-source-v1:range:0:0")
        assertThat(blockIndex).isNull()
        assertThat(charOffset).isNull()
        assertThat(startOffset).isEqualTo(start)
        assertThat(endOffset).isEqualTo(start + quote.length)
        assertThat(source.substring(requireNotNull(startOffset), requireNotNull(endOffset))).isEqualTo(quote)
    }
}
