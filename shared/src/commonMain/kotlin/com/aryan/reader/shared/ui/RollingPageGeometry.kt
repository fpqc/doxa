package com.aryan.reader.shared.ui

/** In canonical coordinates the leaf starts on the right. Mirror only at draw time. */
internal class RollingPageGeometry {
    private val profile = FloatArray(202)
    val x = FloatArray(101)
    val scale = FloatArray(101)
    var fold = 0
        private set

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
