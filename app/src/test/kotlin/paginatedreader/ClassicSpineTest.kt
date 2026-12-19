package io.github.fpqc.doxa.paginatedreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassicSpineTest {
    @Test fun creaseFadesOutAtTheSpineAndStaysHidden() {
        assertEquals(0f, classicSpineVisibility(0f), 0f)
        assertEquals(1f, classicSpineVisibility(.25f), .0001f)
        for (step in 26..50) {
            assertTrue(classicSpineVisibility(step / 100f) < classicSpineVisibility((step - 1) / 100f))
        }
        for (step in 50..100) assertEquals(0f, classicSpineVisibility(step / 100f), 0f)
    }
}
