package io.github.fpqc.doxa.shared.reader

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RsvpTimingTest {

    private fun word(
        text: String,
        isSentenceEnd: Boolean = false,
        isParagraphEnd: Boolean = false,
    ): RsvpWord = RsvpWord(
        text = text,
        orpIndex = computeOrpIndex(text),
        spineIndex = 0,
        blockIndex = 0,
        charOffset = 0,
        charEnd = text.length,
        isSentenceEnd = isSentenceEnd,
        isParagraphEnd = isParagraphEnd,
    )

    @Test
    fun settingsDefaultsAndClamping() {
        val defaults = RsvpSettings()
        assertEquals(300, defaults.wpm)
        assertEquals(600, defaults.effectiveTargetWpm)
        assertEquals(RsvpDisplayStyle.LETTER_LOCK, defaults.displayStyle)
        assertEquals(RsvpFontMode.MONOSPACE, defaults.fontMode)
        assertTrue(defaults.smartPunctuationPause)
        assertFalse(defaults.rampEnabled)

        val clampedLow = RsvpSettings(
            wpm = 20,
            rampTargetWpm = 5000,
            rampDurationSeconds = 1,
            fontSizeSp = 5f,
        ).normalized()
        assertEquals(RsvpSettings.MIN_WPM, clampedLow.wpm)
        assertEquals(RsvpSettings.MAX_WPM, clampedLow.rampTargetWpm)
        assertEquals(RsvpSettings.MIN_RAMP_DURATION_SEC, clampedLow.rampDurationSeconds)
        assertEquals(RsvpSettings.MIN_FONT_SIZE_SP, clampedLow.fontSizeSp)

        val clampedHigh = RsvpSettings(
            wpm = 5000,
            rampTargetWpm = 20,
            rampDurationSeconds = 5000,
            fontSizeSp = 200f,
        ).normalized()
        assertEquals(RsvpSettings.MAX_WPM, clampedHigh.wpm)
        assertEquals(RsvpSettings.MIN_WPM, clampedHigh.rampTargetWpm)
        assertEquals(RsvpSettings.MAX_RAMP_DURATION_SEC, clampedHigh.rampDurationSeconds)
        assertEquals(RsvpSettings.MAX_FONT_SIZE_SP, clampedHigh.fontSizeSp)

        assertEquals(900, RsvpSettings(wpm = 900, rampTargetWpm = 100).effectiveTargetWpm)
        assertEquals(600, RsvpSettings(wpm = 100, rampTargetWpm = 600).effectiveTargetWpm)
    }

    @Test
    fun backgroundTransparencyDefaultsAndNormalization() {
        val defaults = RsvpSettings()
        assertEquals(0.25f, defaults.backgroundTransparency)
        assertFalse(defaults.keepControlsVisible)
        assertTrue(defaults.trackWordInBackground)
        assertEquals(0f, defaults.headerVerticalFraction)

        assertEquals(0f, RsvpSettings(backgroundTransparency = -0.5f).normalized().backgroundTransparency)
        assertEquals(1f, RsvpSettings(backgroundTransparency = 2f).normalized().backgroundTransparency)
        assertEquals(0.25f, RsvpSettings(backgroundTransparency = Float.NaN).normalized().backgroundTransparency)

        assertEquals(0f, RsvpSettings(headerVerticalFraction = -0.5f).normalized().headerVerticalFraction)
        assertEquals(1f, RsvpSettings(headerVerticalFraction = 1.5f).normalized().headerVerticalFraction)
        assertEquals(0f, RsvpSettings(headerVerticalFraction = Float.NaN).normalized().headerVerticalFraction)

        val preserved = RsvpSettings(
            backgroundTransparency = 0.45f,
            keepControlsVisible = true,
            trackWordInBackground = false,
            headerVerticalFraction = 0.35f,
        ).normalized()
        assertEquals(0.45f, preserved.backgroundTransparency)
        assertTrue(preserved.keepControlsVisible)
        assertFalse(preserved.trackWordInBackground)
        assertEquals(0.35f, preserved.headerVerticalFraction)
    }

    @Test
    fun fromSettingsClampsAndEnablesOnlyForAHigherTarget() {
        val ramp = RsvpRampState.fromSettings(
            RsvpSettings(wpm = 300, rampEnabled = true, rampTargetWpm = 600, rampDurationSeconds = 180)
        )
        assertEquals(300, ramp.startWpm)
        assertEquals(600, ramp.targetWpm)
        assertEquals(180_000L, ramp.durationMs)
        assertTrue(ramp.enabled)
        assertTrue(ramp.isRamping())

        val disabled = RsvpRampState.fromSettings(
            RsvpSettings(wpm = 300, rampEnabled = false, rampTargetWpm = 600, rampDurationSeconds = 180)
        )
        assertFalse(disabled.enabled)
        assertFalse(disabled.isRamping())

        val downward = RsvpRampState.fromSettings(
            RsvpSettings(wpm = 700, rampEnabled = true, rampTargetWpm = 600, rampDurationSeconds = 60)
        )
        assertEquals(700, downward.startWpm)
        assertEquals(700, downward.targetWpm)
        assertFalse(downward.enabled)
        assertEquals(700.0, downward.effectiveWpm())

        val clamped = RsvpRampState.fromSettings(
            RsvpSettings(wpm = 10, rampEnabled = true, rampTargetWpm = 5000, rampDurationSeconds = 5)
        )
        assertEquals(100, clamped.startWpm)
        assertEquals(900, clamped.targetWpm)
        assertEquals(30_000L, clamped.durationMs)
        assertTrue(clamped.enabled)
    }

    @Test
    fun rampInterpolatesLinearlyToTheTarget() {
        val start = RsvpRampState(
            startWpm = 300,
            targetWpm = 600,
            durationMs = 60_000L,
            enabled = true,
        )
        assertEquals(300.0, start.effectiveWpm())
        assertEquals(300, start.displayWpm())
        assertEquals(0f, start.rampProgress())
        assertEquals(300, start.wpmPerMinuteRate())
        assertTrue(start.isRamping())

        val quarter = start.advance(15_000L)
        assertEquals(15_000L, quarter.elapsedActiveMs)
        assertEquals(375.0, quarter.effectiveWpm())
        assertEquals(375, quarter.displayWpm())
        assertEquals(0.25f, quarter.rampProgress())
        assertEquals(300, quarter.wpmPerMinuteRate())
        assertTrue(quarter.isRamping())

        val half = quarter.advance(15_000L)
        assertEquals(450.0, half.effectiveWpm())
        assertEquals(450, half.displayWpm())

        val threeQuarters = half.advance(15_000L)
        assertEquals(525.0, threeQuarters.effectiveWpm())
        assertEquals(525, threeQuarters.displayWpm())

        val done = threeQuarters.advance(15_000L)
        assertEquals(60_000L, done.elapsedActiveMs)
        assertEquals(600.0, done.effectiveWpm())
        assertEquals(600, done.displayWpm())
        assertEquals(1f, done.rampProgress())
        assertFalse(done.isRamping())

        val beyond = done.advance(10_000L)
        assertEquals(60_000L, beyond.elapsedActiveMs)
        assertEquals(600.0, beyond.effectiveWpm())
    }

    @Test
    fun pauseAndDisabledStatesDoNotAdvance() {
        val disabled = RsvpRampState(
            startWpm = 300,
            targetWpm = 600,
            durationMs = 60_000L,
            enabled = false,
        )
        assertEquals(300.0, disabled.effectiveWpm())
        assertEquals(300, disabled.displayWpm())
        assertEquals(0f, disabled.rampProgress())
        assertFalse(disabled.isRamping())
        assertEquals(0, disabled.wpmPerMinuteRate())
        assertEquals(disabled, disabled.advance(5_000L))
        assertEquals(0L, disabled.advance(5_000L).elapsedActiveMs)

        val rebasedDisabled = disabled.rebaseAtCurrentSpeed(400)
        assertEquals(400, rebasedDisabled.startWpm)
        assertEquals(600, rebasedDisabled.targetWpm)
        assertEquals(0L, rebasedDisabled.elapsedActiveMs)
        assertFalse(rebasedDisabled.enabled)
        assertEquals(400.0, rebasedDisabled.effectiveWpm())

        val enabled = RsvpRampState(
            startWpm = 300,
            targetWpm = 600,
            durationMs = 60_000L,
            enabled = true,
        )
        assertEquals(enabled, enabled.advance(0L))
        assertEquals(enabled, enabled.advance(-1_000L))
        assertEquals(0L, enabled.elapsedActiveMs)

        val zeroDuration = RsvpRampState(
            startWpm = 300,
            targetWpm = 600,
            durationMs = 0L,
            enabled = true,
        )
        assertEquals(300.0, zeroDuration.effectiveWpm())
        assertEquals(0f, zeroDuration.rampProgress())
        assertFalse(zeroDuration.isRamping())
        assertEquals(0, zeroDuration.wpmPerMinuteRate())
        assertEquals(0L, zeroDuration.advance(5_000L).elapsedActiveMs)
    }

    @Test
    fun manualRebaseResetsTheRampOriginAndKeepsTheTarget() {
        val ramping = RsvpRampState(
            startWpm = 300,
            targetWpm = 600,
            durationMs = 60_000L,
            enabled = true,
        ).advance(15_000L)
        assertEquals(375.0, ramping.effectiveWpm())

        val rebased = ramping.rebaseAtCurrentSpeed(400)
        assertEquals(400, rebased.startWpm)
        assertEquals(600, rebased.targetWpm)
        assertEquals(0L, rebased.elapsedActiveMs)
        assertTrue(rebased.enabled)
        assertEquals(400.0, rebased.effectiveWpm())
        assertEquals(0f, rebased.rampProgress())
        assertEquals(200, rebased.wpmPerMinuteRate())

        val aboveTarget = ramping.rebaseAtCurrentSpeed(700)
        assertEquals(700, aboveTarget.startWpm)
        assertEquals(700, aboveTarget.targetWpm)
        assertEquals(0L, aboveTarget.elapsedActiveMs)
        assertFalse(aboveTarget.enabled)

        val clampedHigh = ramping.rebaseAtCurrentSpeed(10_000)
        assertEquals(900, clampedHigh.startWpm)
        assertEquals(900, clampedHigh.targetWpm)
        assertFalse(clampedHigh.enabled)

        val clampedLow = ramping.rebaseAtCurrentSpeed(-50)
        assertEquals(100, clampedLow.startWpm)
        assertEquals(600, clampedLow.targetWpm)
        assertTrue(clampedLow.enabled)
    }

    @Test
    fun resetRestartsElapsedButKeepsTheRamp() {
        val ramping = RsvpRampState(
            startWpm = 300,
            targetWpm = 600,
            durationMs = 60_000L,
            enabled = true,
        ).advance(45_000L)
        assertEquals(525.0, ramping.effectiveWpm())

        val reset = ramping.reset()
        assertEquals(0L, reset.elapsedActiveMs)
        assertEquals(300, reset.startWpm)
        assertEquals(600, reset.targetWpm)
        assertTrue(reset.enabled)
        assertEquals(300.0, reset.effectiveWpm())
        assertTrue(reset.isRamping())

        val flat = RsvpRampState(
            startWpm = 300,
            targetWpm = 300,
            durationMs = 60_000L,
            enabled = true,
        )
        assertEquals(0, flat.wpmPerMinuteRate())
        assertEquals(0f, flat.rampProgress())
        assertFalse(flat.isRamping())
        assertEquals(300.0, flat.advance(5_000L).effectiveWpm())
    }

    @Test
    fun smartPunctuationAndParagraphPausesExtendWordDurations() {
        assertEquals(200L, computeWordDurationMs(word("hello"), 300.0, smartPunctuationPause = false))
        assertEquals(200L, computeWordDurationMs(word("hello"), 300.0, smartPunctuationPause = true))
        assertEquals(440L, computeWordDurationMs(word("done.", isSentenceEnd = true), 300.0, true))
        assertEquals(290L, computeWordDurationMs(word("hello,"), 300.0, true))
        assertEquals(290L, computeWordDurationMs(word("hello;"), 300.0, true))
        assertEquals(290L, computeWordDurationMs(word("hello:"), 300.0, true))
        assertEquals(290L, computeWordDurationMs(word("hello—"), 300.0, true))
        assertEquals(290L, computeWordDurationMs(word("hello–"), 300.0, true))
        assertEquals(290L, computeWordDurationMs(word("hello,\""), 300.0, true))
        assertEquals(290L, computeWordDurationMs(word("hello,”"), 300.0, true))
        assertEquals(500L, computeWordDurationMs(word("last", isParagraphEnd = true), 300.0, true))
        assertEquals(
            500L,
            computeWordDurationMs(word("Done.", isSentenceEnd = true, isParagraphEnd = true), 300.0, true),
        )
        assertEquals(
            200L,
            computeWordDurationMs(word("Done.", isSentenceEnd = true, isParagraphEnd = true), 300.0, false),
        )

        assertEquals(220L, computeWordDurationMs(word("done.", isSentenceEnd = true), 600.0, true))
        assertEquals(600L, computeWordDurationMs(word("hello"), 10.0, true))
        assertEquals(67L, computeWordDurationMs(word("hello"), 10_000.0, true))
    }

    @Test
    fun longWordBonusAddsAfterTheParagraphFloor() {
        assertEquals(240L, computeWordDurationMs(word("register"), 300.0, true))
        assertEquals(270L, computeWordDurationMs(word("extraordinary"), 300.0, true))
        assertEquals(330L, computeWordDurationMs(word("abcdefgh,"), 300.0, true))
        assertEquals(510L, computeWordDurationMs(word("extraordinary.", isSentenceEnd = true), 300.0, true))
        assertEquals(570L, computeWordDurationMs(word("extraordinary", isParagraphEnd = true), 300.0, true))
        assertEquals(200L, computeWordDurationMs(word("extraordinary"), 300.0, false))
    }

    @Test
    fun paragraphBeatClampsBetweenMeasuredBounds() {
        assertEquals(110L, computeParagraphBeatMs(300.0, true))
        assertEquals(70L, computeParagraphBeatMs(300.0, false))
        assertEquals(50L, computeParagraphBeatMs(900.0, true))
        assertEquals(50L, computeParagraphBeatMs(900.0, false))
        assertEquals(330L, computeParagraphBeatMs(100.0, true))
        assertEquals(210L, computeParagraphBeatMs(100.0, false))
        assertEquals(330L, computeParagraphBeatMs(10.0, true))
        assertEquals(50L, computeParagraphBeatMs(10_000.0, true))
    }
}
