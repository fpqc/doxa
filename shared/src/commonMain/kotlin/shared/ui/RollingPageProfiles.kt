package io.github.fpqc.doxa.shared.ui

/** Page curl profiles evaluated from spine to tip. */
internal object RollingPageProfiles {
    /** Write x,depth pairs in page units, ordered by material column.
     * Canonical progress 0 = flat right, 1 = flat left. No frame allocations.
     */
    fun writeProfile(progress: Float, out: FloatArray) {
        require(progress.isFinite() && out.size >= 202)
        val t = progress.coerceIn(0f, 1f)
        val i = (t * 10f).toInt().coerceAtMost(9)
        val mix = ((t - i * 0.1f) * 10f).coerceIn(0f, 1f)
        val a = rollingPageSamples[i]
        val b = rollingPageSamples[i + 1]
        for (j in 0..201) {
            out[j] = a[j] * (1f - mix) + b[j] * mix
        }
    }
}
