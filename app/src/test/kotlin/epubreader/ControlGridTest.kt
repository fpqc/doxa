package io.github.fpqc.doxa.epubreader

import org.junit.Assert.*
import org.junit.Test

class ControlGridTest {
    @Test fun expansionLeavesGapsAndNeverReorders() {
        val items = listOf("a", "b", "c", "d")
        assertEquals(listOf(listOf("a"), listOf("b"), listOf("c","d")),
            packedRows(items, false) { it == "b" })
        assertEquals(items.chunked(2), packedRows(items, false) { false })
        assertEquals(items.chunked(1), packedRows(items, true) { false })
    }
}
