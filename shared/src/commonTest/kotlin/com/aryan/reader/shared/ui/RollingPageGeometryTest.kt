package com.aryan.reader.shared.ui

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

class RollingPageGeometryTest {
    @Test
    fun projectedReferenceFrame() {
        val sheet = RollingPageGeometry()
        sheet.project(0.43815684f, true, 2244f)
        assertTrue(abs(sheet.x[100] - 1333f) < 0.01f)
        assertTrue(abs(sheet.x[sheet.fold] - 744.7916f) < 0.01f)
        assertTrue(abs(sheet.scale.max() - 1.2424293f) < 0.00001f)
    }

    @Test
    fun sheetHasOneFoldAndFixedBinding() {
        val sheet = RollingPageGeometry()
        for (spread in listOf(false, true)) {
            for (t in 0..1000) {
                sheet.project(t / 1000f, spread, 1f)
                assertTrue(sheet.x[0] == if (spread) 0.5f else 0f)
                for (i in 1..100) {
                    assertTrue(sheet.scale[i] in 1f..1.4f)
                    val dx = sheet.x[i] - sheet.x[i - 1]
                    assertTrue(if (i <= sheet.fold) dx <= 0.00001f else dx >= -0.00001f)
                }
            }
        }
    }
}
