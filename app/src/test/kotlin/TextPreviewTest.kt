package io.github.fpqc.doxa

import io.github.fpqc.doxa.shared.reader.SharedTextDecoding
import io.github.fpqc.doxa.shared.reader.decodeTextPreview
import org.junit.Assert.assertEquals
import org.junit.Test

class TextPreviewTest {
    @Test fun truncatedUtf8CannotChangeTheEncodingOfEarlierText() {
        val limit = 256_000
        for (symbol in listOf("é", "漢", "🌊")) {
            for (cut in 1 until symbol.encodeToByteArray().size) {
                val title = "# 雪 — café 🍎"
                val prefix = title + "a".repeat(limit - cut - title.encodeToByteArray().size)
                val input = (prefix + symbol + " more").byteInputStream()
                assertEquals(prefix, decodeTextPreview(input, limit))
                assertEquals(limit + 1, (prefix + symbol + " more").encodeToByteArray().size - input.available())
            }
        }
    }

    @Test fun wholeFilesAndUtf16UseTheOrdinaryDecoder() {
        for (data in listOf("naïve".encodeToByteArray(), byteArrayOf(65, 66, 0xe9.toByte()))) {
            assertEquals(SharedTextDecoding.decode(data), decodeTextPreview(data.inputStream(), data.size))
        }
        val marked = "Àé中語".toByteArray(Charsets.UTF_16)
        assertEquals("Àé", decodeTextPreview(marked.inputStream(), 6))
    }
}
