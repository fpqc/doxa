package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.readerMathLiteral
import io.github.fpqc.doxa.shared.reader.READER_NO_SCRIPT_META
import org.json.JSONTokener
import org.junit.Assert.*
import org.junit.Test

class EpubScriptPolicyTest {
    @Test
    fun chapterPolicyRejectsScriptsHandlersAndNestedDocuments() {
        for (directive in listOf("script-src", "script-src-attr", "frame-src", "object-src", "worker-src", "base-uri", "form-action")) {
            assertTrue(READER_NO_SCRIPT_META.contains("$directive 'none'"))
        }
        assertFalse(READER_NO_SCRIPT_META.contains("unsafe-"))
    }

    @Test
    fun mathInputIsPlainDataEvenWithTemplateExpressionsAndQuotes() {
        val input = "x = `\${1 + 2}` + '\\alpha'\n\"β\"\u2028"
        val literal = readerMathLiteral(input)
        assertTrue(literal.startsWith("'"))
        assertEquals(input, JSONTokener(literal).nextValue())
    }
}
