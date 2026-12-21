package io.github.fpqc.doxa.shared.ui

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

class RollingPageGeometryTest {
    @Test
    fun normalizedProjectionMatchesDeviceLayersAtEveryDensity() {
        val normalized = RollingPageGeometry()
        val device = RollingPageGeometry()
        for (spread in listOf(false, true)) {
            for (frame in 0..100) {
                val progress = frame / 100f
                normalized.project(progress, spread, 1f)
                for (width in listOf(360f, 1008f, 1344f, 2244f, 2992f)) {
                    device.project(progress, spread, width)
                    assertTrue(normalized.fold == device.fold)
                    for (column in normalized.x.indices) {
                        assertTrue(abs(device.x[column] / width - normalized.x[column]) < 0.000001f)
                        assertTrue(device.scale[column] == normalized.scale[column])
                    }
                }
            }
        }
    }

    @Test
    fun projectedReferenceFrame() {
        val sheet = RollingPageGeometry()
        sheet.project(0.43815684f, true, 2244f)
        assertTrue(abs(sheet.x[100] - 1333f) < 0.01f)
        assertTrue(abs(sheet.x[sheet.fold] - 744.7916f) < 0.01f)
        assertTrue(abs(sheet.scale.max() - 1.2424293f) < 0.00001f)
    }

    @Test
    fun sheetHasFixedBindingAndBoundedFold() {
        val sheet = RollingPageGeometry()
        for (spread in listOf(false, true)) {
            for (t in 0..1000) {
                sheet.project(t / 1000f, spread, 1f)
                assertTrue(sheet.x[0] == if (spread) 0.5f else 0f)
                for (i in 1..100) {
                    assertTrue(sheet.scale[i] in 1f..1.4f)
                    val dx = sheet.x[i] - sheet.x[i - 1]
                    // Around pose 8.55 the very tip curves back a second time.
                    // Each such strip reverses by less than half a pixel at 2244 px.
                    val reversal = if (i <= sheet.fold) dx else -dx
                    assertTrue(reversal <= 0.00022f)
                    if (reversal > 0.00001f) assertTrue(t in 840..860 && i >= 94)
                }
            }
        }
    }

    @Test
    fun fingerResistanceAndReleaseAreContinuous() {
        val motion = RollingPageMotion()
        for (spread in listOf(false, true)) {
            for (backward in listOf(false, true)) {
                val scene = if (spread || backward) 0.75f else 0.25f
                val expected = when {
                    spread && backward -> 0.25f
                    spread -> 0.7f
                    backward -> 0.45f
                    else -> 0.15f
                }
                val drag = motion.progress(scene, backward, spread, true)
                assertTrue(abs(expected - drag) < 0.00001f)
                assertTrue(drag == motion.progress(scene, backward, spread, false))
                val flat = if (spread && backward) 1f else 0f
                val turned = when {
                    spread -> 1f - flat
                    backward -> 0.6f
                    else -> 0.5f
                }
                assertTrue(abs(motion.progress(0f, backward, spread, false) - flat) < 0.00001f)
                assertTrue(abs(motion.progress(1f, backward, spread, false) - turned) < 0.00001f)
                motion.reset()
            }
        }
    }

    @Test
    fun reverseSinglePageUsesOffsetBeforeReversal() {
        val motion = RollingPageMotion()
        val sheet = RollingPageGeometry()
        // Pixel 8 Pro, 44% rightward drag less the initial 2% touch slop.
        val pose = motion.progress(0.58f, backward = true, spread = false, dragging = true)
        assertTrue(abs(pose - 0.348f) < 0.00001f)
        sheet.project(pose, false, 1008f)
        assertTrue(abs(sheet.x[100] - 340f) < 1f)
        val earlier = motion.progress(0.77f, backward = true, spread = false, dragging = true)
        sheet.project(earlier, false, 1008f)
        // At 23% travel the tip is already visible. At 20% it is still offscreen.
        assertTrue(abs(sheet.x[100] - 41f) < 1f)
        val hidden = motion.progress(0.80f, backward = true, spread = false, dragging = true)
        sheet.project(hidden, false, 1008f)
        assertTrue(sheet.x[100] <= 0f)
    }

    @Test
    fun mergedStripsStayWithinPixelBudget() {
        val sheet = RollingPageGeometry()
        for (spread in listOf(false, true)) {
            val width = if (spread) 2244f else 1008f
            val height = if (spread) 1008f else 2244f
            var total = 0
            for (t in 0..1000) {
                sheet.project(t / (if (spread) 1000f else 2000f), spread, width)
                var i = 0
                while (i < 100) {
                    val limit = if (i < sheet.fold) sheet.fold else 100
                    val j = sheet.stripEnd(i, limit, height)
                    assertTrue(j in i + 1..limit)
                    for (k in i + 1 until j) {
                        val a = (j - k) / sheet.scale[i]
                        val b = (k - i) / sheet.scale[j]
                        val dx = (sheet.x[i] * a + sheet.x[j] * b) / (a + b) - sheet.x[k]
                        val dy = ((j - i) / (a + b) - sheet.scale[k]) * height * 0.5f
                        assertTrue(dx * dx + dy * dy < 0.565f)
                    }
                    total++
                    i = j
                }
            }
            assertTrue(total < 50050)
        }
    }

    @Test
    fun committedSpreadKeepsBothFacesDuringSnap() {
        for (backward in listOf(false, true)) {
            val lower = RollingPageMotion()
            val upper = RollingPageMotion()
            fun draw(travel: Float, dragging: Boolean): Float {
                val scene = if (backward) 1f - travel else travel
                // settledPage changes at release, even though the offsets have not.
                val hint = if (dragging) backward else !backward
                val a = lower.frame(-scene, hint, true, dragging)
                val b = upper.frame(1f - scene, hint, true, dragging)
                assertTrue(lower.reverseSpread == backward && upper.reverseSpread == backward)
                assertTrue(lower.front != backward && upper.front == backward)
                assertTrue(abs(a - b) < 0.00001f)
                return a
            }
            draw(0.2f, true)
            val held = draw(0.59f, true)
            assertTrue(abs(held - draw(0.59f, false)) < 0.00001f)
            var previous = held
            for (step in 60..99) {
                val next = draw(step / 100f, false)
                assertTrue(next > previous)
                previous = next
            }
        }
    }

    @Test
    fun cancelledAndReversedTurnsReleaseTheDirection() {
        val slot = RollingPageMotion()
        slot.frame(-0.34f, false, true, true)
        assertTrue(abs(slot.frame(-0.1f, false, true, false) - 0.1f) < 0.00001f)
        // The next drag crosses the origin between two frames.
        slot.frame(0.03f, true, true, true)
        assertTrue(slot.front && slot.reverseSpread)
        slot.reset()
        // The same slot is now the next spread, underneath a forward turn.
        val next = slot.frame(0.8f, false, true, false)
        assertTrue(!slot.front && !slot.reverseSpread)
        assertTrue(abs(next - 0.2f) < 0.00001f)
    }
}
