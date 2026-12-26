package io.github.fpqc.doxa

import io.github.fpqc.doxa.shared.docparse.SharedMarkdownParser
import io.github.fpqc.doxa.shared.docparse.SharedMarkdownFlags
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeMarkdownTest {
    @Test fun nativeHeadingsAndRepeatedFootnotes() {
        assertTrue(SharedMarkdownParser.isNative())
        val heading = requireNotNull(SharedMarkdownParser.toHtml("# Ordinary heading", SharedMarkdownFlags.DEFAULT))
        assertTrue(heading, "<h1>Ordinary heading</h1>" in heading)
        val notes = requireNotNull(SharedMarkdownParser.toHtml("See[^n] twice[^n].\n\n[^n]: Hello.", SharedMarkdownFlags.DEFAULT))
        for (id in listOf("fnref-1-1", "fnref-1-2", "fn-1")) {
            assertTrue(notes, """id="$id" role="doc-noteref">""" in notes)
        }
    }
}
