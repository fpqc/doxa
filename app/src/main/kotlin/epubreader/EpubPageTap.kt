package io.github.fpqc.doxa.epubreader

/** Zones are physical. Reading direction only changes the turn they request. */
internal enum class EpubPageTap(private val step: Int) {
    Controls(0), Previous(-1), Next(1);

    fun destination(current: Int, count: Int): Int? {
        if (this == Controls || current !in 0 until count) return null
        return (current + step).takeIf { it in 0 until count }
    }

    companion object {
        fun resolve(x: Float?, width: Int, enabled: Boolean, rightToLeft: Boolean): EpubPageTap {
            if (!enabled || x == null || width <= 0) return Controls
            val quarter = width / 4f
            return when {
                x < quarter -> if (rightToLeft) Next else Previous
                x > width - quarter -> if (rightToLeft) Previous else Next
                else -> Controls
            }
        }
    }
}
