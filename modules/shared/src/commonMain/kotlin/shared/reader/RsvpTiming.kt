package io.github.fpqc.doxa.shared.reader

import kotlin.math.round

private val TIMING_CLOSING_WRAPPERS = setOf('"', '\'', '”', '’', ')', ']', '}', '»', '」', '』', '》')
private val TRAILING_CLAUSE_PAUSES = setOf(',', ';', ':', '—', '–')

data class RsvpRampState(
    val startWpm: Int,
    val targetWpm: Int,
    val durationMs: Long,
    val elapsedActiveMs: Long = 0L,
    val enabled: Boolean = false,
) {
    fun effectiveWpm(): Double {
        if (!enabled || targetWpm <= startWpm || durationMs <= 0L) return startWpm.toDouble()
        val progress = (elapsedActiveMs.toDouble() / durationMs.toDouble()).coerceIn(0.0, 1.0)
        val interpolated = startWpm + (targetWpm - startWpm) * progress
        return interpolated.coerceIn(RsvpSettings.MIN_WPM.toDouble(), RsvpSettings.MAX_WPM.toDouble())
    }

    fun displayWpm(): Int =
        round(effectiveWpm()).toInt().coerceIn(RsvpSettings.MIN_WPM, RsvpSettings.MAX_WPM)

    fun rampProgress(): Float {
        if (!enabled || targetWpm <= startWpm || durationMs <= 0L) return 0f
        return (elapsedActiveMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }

    fun isRamping(): Boolean = enabled && targetWpm > startWpm && elapsedActiveMs < durationMs

    fun advance(deltaMs: Long): RsvpRampState {
        if (!enabled || deltaMs <= 0L) return this
        return copy(
            elapsedActiveMs = (elapsedActiveMs + deltaMs)
                .coerceIn(0L, durationMs.coerceAtLeast(0L)),
        )
    }

    fun rebaseAtCurrentSpeed(newWpm: Int): RsvpRampState {
        val clamped = newWpm.coerceIn(RsvpSettings.MIN_WPM, RsvpSettings.MAX_WPM)
        val target = maxOf(clamped, targetWpm)
        return copy(
            startWpm = clamped,
            targetWpm = target,
            elapsedActiveMs = 0L,
            enabled = enabled && target > clamped,
        )
    }

    fun reset(): RsvpRampState = copy(elapsedActiveMs = 0L)

    fun wpmPerMinuteRate(): Int {
        if (!enabled || targetWpm <= startWpm || durationMs <= 0L) return 0
        val rate = (targetWpm - startWpm) * 60_000.0 / durationMs.toDouble()
        return round(rate).toInt().coerceAtLeast(0)
    }

    companion object {
        fun fromSettings(settings: RsvpSettings): RsvpRampState {
            val startWpm = settings.wpm.coerceIn(RsvpSettings.MIN_WPM, RsvpSettings.MAX_WPM)
            val targetWpm = maxOf(
                startWpm,
                settings.rampTargetWpm.coerceIn(RsvpSettings.MIN_WPM, RsvpSettings.MAX_WPM),
            )
            val durationMs = settings.rampDurationSeconds
                .coerceIn(RsvpSettings.MIN_RAMP_DURATION_SEC, RsvpSettings.MAX_RAMP_DURATION_SEC) * 1000L
            return RsvpRampState(
                startWpm = startWpm,
                targetWpm = targetWpm,
                durationMs = durationMs,
                enabled = settings.rampEnabled && targetWpm > startWpm,
            )
        }
    }
}

fun computeWordDurationMs(
    word: RsvpWord,
    effectiveWpm: Double,
    smartPunctuationPause: Boolean,
): Long {
    val baseMs = 60_000.0 / effectiveWpm.coerceIn(
        RsvpSettings.MIN_WPM.toDouble(),
        RsvpSettings.MAX_WPM.toDouble(),
    )
    if (!smartPunctuationPause) {
        return round(baseMs).toLong().coerceAtLeast(40L)
    }
    var multiplier = 1.0
    if (word.isSentenceEnd) {
        multiplier = 2.2
    } else {
        val stripped = trimTimingWrappers(word.text)
        if (stripped.isNotEmpty() && stripped.last() in TRAILING_CLAUSE_PAUSES) {
            multiplier = 1.45
        }
    }
    if (word.isParagraphEnd) {
        multiplier = maxOf(multiplier, 2.5)
    }
    val coreLength = word.text.count { it.isLetterOrDigit() }
    if (coreLength >= 12) {
        multiplier += 0.35
    } else if (coreLength >= 8) {
        multiplier += 0.2
    }
    return round(baseMs * multiplier).toLong().coerceAtLeast(40L)
}

fun computeParagraphBeatMs(
    effectiveWpm: Double,
    smartPunctuationPause: Boolean,
): Long {
    val baseMs = 60_000.0 / effectiveWpm.coerceIn(
        RsvpSettings.MIN_WPM.toDouble(),
        RsvpSettings.MAX_WPM.toDouble(),
    )
    val factor = if (smartPunctuationPause) 0.55 else 0.35
    return round(baseMs * factor).toLong().coerceIn(50L, 450L)
}

private fun trimTimingWrappers(token: String): String {
    var end = token.length
    while (end > 0 && token[end - 1] in TIMING_CLOSING_WRAPPERS) end--
    return token.substring(0, end)
}
