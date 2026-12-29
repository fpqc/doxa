package io.github.fpqc.doxa.shared.ui

/** In canonical coordinates the leaf starts on the right. Mirror only at draw time. */
internal class RollingPageGeometry {
    private val profile = FloatArray(202)
    val x = FloatArray(101)
    val scale = FloatArray(101)
    var fold = 0
        private set

    /**
     * Merge columns only when one homography reproduces every interior sample.
     * Interpolate homogeneous x and w before dividing, just like the draw matrix.
     * The vertical error is greatest at the top and bottom of the sheet.
     */
    fun stripEnd(first: Int, limit: Int, height: Float): Int {
        val w0 = 1f / scale[first]
        val x0 = x[first] * w0
        for (last in first + 2..limit) {
            val w1 = 1f / scale[last]
            val dw = (w1 - w0) / (last - first)
            val dx = (x[last] * w1 - x0) / (last - first)
            for (i in first + 1 until last) {
                val invW = 1f / (w0 + dw * (i - first))
                val errorX = (x0 + dx * (i - first)) * invW - x[i]
                val errorY = (invW - scale[i]) * height * 0.5f
                if (errorX * errorX + errorY * errorY > 0.5625f) return last - 1
            }
        }
        return limit
    }

    fun project(progress: Float, spread: Boolean, width: Float) {
        RollingPageProfiles.writeProfile(progress, profile)
        fold = 0
        for (i in 0..100) {
            val horizontal = profile[2 * i]
            val w = 1f - profile[2 * i + 1] * 0.5f
            val offset = if (spread) horizontal * 0.5f else horizontal - 0.5f
            scale[i] = 1f / w
            x[i] = width * (0.5f + offset / w)
            if (x[i] < x[fold]) fold = i
        }
    }
}

/**
 * Pager displacement is already relative to the touch origin, minus touch slop,
 * and normalized to a slot. Remember the last drag sample so snapping or
 * cancelling can continue from that pose without reapplying finger resistance.
 */
internal class RollingPageMotion {
    private var anchor = 0f
    private var pose = 0f
    private var slotSide = 0
    private var backward = false
    var reverseSpread = false
        private set
    var front = true
        private set

    /**
     * The pager can report the destination as settled between drag and snap.
     * Keep the direction of this leaf until it lies flat. Crossing the origin
     * changes the adjacent slot even if no frame was drawn at exactly zero.
     */
    fun frame(offset: Float, backwardHint: Boolean, spread: Boolean, dragging: Boolean): Float {
        val side = if (offset < 0f) -1 else 1
        if (side != slotSide) {
            anchor = 0f
            slotSide = side
            backward = backwardHint
        }
        reverseSpread = spread && backward
        front = (offset < 0f) != reverseSpread
        val scene = if (offset < 0f) -offset else 1f - offset
        return progress(scene, backward, spread, dragging)
    }

    fun progress(scene: Float, backward: Boolean, spread: Boolean, dragging: Boolean): Float {
        val distance = if (backward) 1f - scene else scene
        // Apply the single-page grab offset in travel space before reversing the pose.
        val grab = if (!spread && backward) 0.4f else 0f
        val start = if (!spread && backward) 1f - grab else 0f
        val end = when {
            spread -> 1f
            backward -> 0f
            else -> 0.5f
        }
        if (dragging) {
            val raw = distance * if (spread) 1f else 0.6f
            val scaled = if (!backward && raw > 0.5f) 0.5f + (raw - 0.5f) * 0.8f else raw
            // At a full slot the pager swaps owners, so close the remaining
            // spread gap smoothly over the last tenth of a full-width drag.
            val finish = ((distance - 0.9f) * 10f).coerceIn(0f, 1f)
            val drag = when {
                spread -> scaled
                backward -> 1f - (grab + scaled).coerceAtMost(1f)
                else -> scaled.coerceAtMost(end)
            }
            anchor = distance
            pose = drag + (end - drag) * finish
            return pose
        }
        if (anchor <= 0f || anchor >= 1f) return start + (end - start) * distance
        return if (distance < anchor) {
            start + (pose - start) * (distance / anchor)
        } else {
            pose + (end - pose) * ((distance - anchor) / (1f - anchor))
        }
    }

    fun reset() {
        slotSide = 0
        anchor = 0f
    }
}
