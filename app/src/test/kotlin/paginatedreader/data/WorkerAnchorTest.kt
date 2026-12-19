package io.github.fpqc.doxa.paginatedreader.data

import io.github.fpqc.doxa.paginatedreader.*
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
class WorkerAnchorTest {
    @Test fun anchorsMatchTheFormerSerializedPassIncludingDuplicateIds() {
        val paragraph = SemanticParagraph(
            text = "one two",
            spans = listOf(SemanticSpan(4, 7, CssStyle(), tag = "span", elementId = "word")),
            style = CssStyle(), elementId = "title", cfi = null, blockIndex = 1
        )
        val blocks = listOf<SemanticBlock>(paragraph, paragraph.copy(blockIndex = 8))
        val proto = ProtoBuf { serializersModule = semanticBlockModule }
        val decoded = proto.decodeFromByteArray<List<SemanticBlock>>(proto.encodeToByteArray(blocks))
        val direct = extractAnchorsFromBlocks("book", 3, blocks)
        assertEquals(extractAnchorsFromBlocks("book", 3, decoded), direct)
        assertEquals(listOf(1, 8).flatMap { index ->
            listOf("title", "word").map { AnchorIndexEntry("book", it, 3, index) }
        }, direct)
    }
}
