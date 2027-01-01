package io.github.fpqc.doxa.shared

/**
 * Motion settings for the reader.
 *
 * The policy is intentionally small: a system setting can turn transitions
 * into an immediate state change, but it must not alter reading or formatting
 * semantics. User-facing animation preferences still decide normal behavior.
 */
data class ReaderMotionPolicy(
    /**
     * True on an e-ink panel. Turning motion off app-wide must also stop the reader's page
     * turns, highlights, and chrome, so the profile is part of the policy rather than a
     * second switch the reader has to know about.
     */
    val eInk: Boolean = false,
    val reduceMotion: Boolean = false,
) {
    val animationsEnabled: Boolean
        get() = !reduceMotion && !eInk

    fun shouldAnimate(requested: Boolean = true): Boolean = requested && animationsEnabled

    fun durationMillis(normalDurationMillis: Int): Int =
        if (animationsEnabled) normalDurationMillis else 0
}
