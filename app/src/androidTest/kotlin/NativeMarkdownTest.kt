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
        val notes = requireNotNull(
            SharedMarkdownParser.toHtml("See[^n] twice[^n] plus [^missing].\n\n[^n]: Hello.", SharedMarkdownFlags.DEFAULT),
        )
        for (ref in listOf("fnref-1-1", "fnref-1-2")) {
            assertTrue(notes, """<a href="#fn-1" id="$ref" role="doc-noteref">1</a>""" in notes)
            assertTrue(notes, """<a href="#$ref" class="footnote-backref">""" in notes)
        }
        assertTrue(notes, """<li id="fn-1" role="doc-noteref">""" in notes)
        assertTrue(notes, "[^missing]" in notes)
    }

    @Test fun nativeEmptyTableCellsKeepFollowingColumnsAligned() {
        assertTrue(SharedMarkdownParser.isNative())
        val table = "| A | B | C |\n|---|---|---|\n|x||y|"
        val html = requireNotNull(SharedMarkdownParser.toHtml(table, SharedMarkdownFlags.DEFAULT))
        assertTrue(html, "<td>x</td>\n<td></td>\n<td>y</td>" in html)
    }

    @Test fun nativeEmailAutolinksKeepAnExplicitSchemeExactlyOnce() {
        assertTrue(SharedMarkdownParser.isNative())
        val mail = "Mail mailto:foo@example.org or foo@example.org"
        val html = requireNotNull(SharedMarkdownParser.toHtml(mail, SharedMarkdownFlags.DEFAULT))
        assertTrue(html, """<a href="mailto:foo@example.org">mailto:foo@example.org</a>""" in html)
        assertTrue(html, """<a href="mailto:foo@example.org">foo@example.org</a>""" in html)
    }
}
