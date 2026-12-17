package com.aryan.reader.epub

import com.aryan.reader.paginatedreader.data.BookProcessingInput
import com.aryan.reader.paginatedreader.data.SourceArtifacts
import com.aryan.reader.shared.ReaderBookReplacementPreferences
import com.aryan.reader.shared.ReaderBookReplacementPreferencesJson
import com.aryan.reader.shared.ReaderWordReplacementRule
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SourceArtifactsTest {
    @get:Rule val temp = TemporaryFolder()
    private val spine = SourceSpine(
        listOf(SourceDocument(0,"a","A"), SourceDocument(1,"b","B"), SourceDocument(2,"a","A")),
        listOf(EpubTocEntry("Middle","a","here",0))
    )
    private val input = BookProcessingInput(
        emptyList(), "", mapOf("book.css" to "@media (max-width:400px) { p.x { display:none } }"),
        16f, 1f, 401, 800, bookLanguage = "en", sourceSpine = spine
    )

    private fun fixture(): File = temp.newFolder().apply {
        File(this, "a").writeText("""<p>First.</p><p class="x">Hidden.</p><p>At <span id="here">target</span>.</p>""")
        File(this, "b").writeText("<p>Second.</p>")
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Test fun originalInputRoundTripsThroughWorkerProtocol() {
        val restored = ProtoBuf.decodeFromByteArray<BookProcessingInput>(ProtoBuf.encodeToByteArray(input))
        assertEquals(spine, restored.sourceSpine)
        assertTrue(restored.chapters.isEmpty())
    }

    @Test fun changingLayoutReusesTextAndKeysVisibilityByOutcomes() = runBlocking {
        val directory = fixture()
        val cache = temp.newFolder()
        suspend fun load(spec: BookProcessingInput, workers: Int) = SourceArtifacts(cache, "book", spec).let { store ->
            val key = requireNotNull(store.prepare(spine, directory, workers) { true })
            requireNotNull(store.addresses(key)).mapIndexed { index, address ->
                requireNotNull(store.load(index, address))
            }
        }
        val wide = load(input, 1)
        assertEquals(listOf(0,1,2), wide.map { it.logical.sourceIndex })
        assertNotEquals(wide[0].logical.sentences.first().id, wide[2].logical.sentences.first().id)
        val reader = SourceArtifacts(cache, "book", input)
        assertNull(reader.load(2, wide[0].address))
        assertNull(reader.load(0, wide[0].address.copy(visible = wide[1].address.visible)))
        val files = cache.walk().filter { it.name.startsWith("text-") }.toList()
        assertEquals(3, files.size)
        files.forEach { assertTrue(it.setLastModified(10000)) }
        val reflow = load(input.copy(baseFontSizeSp = 24f, constraintsMaxWidth = 810), 3)
        assertEquals(wide.map { it.address }, reflow.map { it.address })
        val narrow = load(input.copy(constraintsMaxWidth = 400), 2)
        assertTrue(files.all { it.lastModified() == 10000L })
        val a = wide.first()
        val b = narrow.first()
        assertEquals(a.logical.sentences, b.logical.sentences)
        assertEquals(a.logical.text, b.logical.text)
        assertEquals(a.address.logical, b.address.logical)
        assertNotEquals(a.address.visible, b.address.visible)
        assertTrue("Hidden" in a.visible.text)
        assertFalse("Hidden" in b.visible.text)
        for (item in listOf(a,b)) {
            val start = item.anchors.getValue("here")
            val match = item.visible.runs.firstNotNullOf { it.displayed(start, start + 6) }
            assertEquals("target", item.visible.text.substring(match))
        }
        val rules = ReaderBookReplacementPreferences().withFileRules(
            "book", listOf(ReaderWordReplacementRule("r", "First", "Changed"))
        )
        val edited = load(input.copy(bookReplacementFileId = "book",
            bookReplacementPreferencesJson = ReaderBookReplacementPreferencesJson.encode(rules)), 1).first()
        assertNotEquals(a.address.logical, edited.address.logical)
        assertTrue("Changed" in edited.logical.text)
        assertNotEquals(a.address.logical, load(input.copy(bookLanguage = "fr"), 1).first().address.logical)
    }

    @Test fun staleGenerationDoesNotPublishBookManifest() = runBlocking {
        val cache = temp.newFolder()
        val store = SourceArtifacts(cache, "book", input)
        var checks = 0
        assertNull(store.prepare(spine, fixture(), 3) { ++checks == 1 })
        assertFalse(cache.walk().any { it.name.startsWith("book-") })
    }
}
