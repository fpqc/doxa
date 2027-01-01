package io.github.fpqc.doxa.pdf

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LegacyPdfSidecarsTest {
    @get:Rule val temp = TemporaryFolder()

    private fun file(name: String, text: String, time: Long = 10000) =
        temp.newFile(name).apply { writeText(text); check(setLastModified(time)) }

    @Test fun rawAndSanitizedIdsMayNameTheSameLayout() {
        fun layout(id: String) = File(temp.root, "layout_${id.replace('/', '_')}.json")
        val source = layout("a/b")
        source.writeText("[]")
        migrateLegacySidecar(source, layout("a_b"), layout = true)
        assertEquals("[]", source.readText())
        migrateLegacySidecar(source, source)
        assertEquals("[]", source.readText())
    }

    @Test fun unavailableDestinationLeavesInkAlone() {
        val ink = file("ink", "drawing")
        migrateLegacySidecar(ink, null)
        assertEquals("drawing", ink.readText())
    }

    @Test fun missingTargetReceivesFileButFailedMoveLeavesSource() {
        val source = file("source", "abc")
        val missing = File(temp.root, "missing/path")
        migrateLegacySidecar(source, missing)
        assertEquals("abc", source.readText())
        val target = File(temp.root, "new")
        migrateLegacySidecar(source, target)
        assertFalse(source.exists())
        assertEquals("abc", target.readText())
    }

    @Test fun regularSidecarsPreferNewestAndLegacyWinsTies() {
        val newer = file("newer", "current", 20000)
        val old = file("old", "old")
        migrateLegacySidecar(old, newer)
        assertFalse(old.exists())
        assertEquals("current", newer.readText())
        migrateLegacySidecar(file("tie", "legacy", 20000), newer)
        assertEquals("legacy", newer.readText())
    }

    @Test fun layoutPrioritizesManualThenTotalBlanksThenDateAndKeepsTargetOnTie() {
        val manual = """[{"type":"blank","manual":true}]"""
        val two = """[{"type":"blank"},{"type":"blank"}]"""
        val destination = file("layout", "[]", 30000)
        migrateLegacySidecar(file("two", two, 20000), destination, layout = true)
        assertEquals(two, destination.readText())
        migrateLegacySidecar(file("manual", manual), destination, layout = true)
        assertEquals(manual, destination.readText())
        migrateLegacySidecar(file("tie", " $manual"), destination, layout = true)
        assertEquals(manual, destination.readText())
        migrateLegacySidecar(file("newer", " $manual", 20000), destination, layout = true)
        assertEquals(" $manual", destination.readText())
    }
}
