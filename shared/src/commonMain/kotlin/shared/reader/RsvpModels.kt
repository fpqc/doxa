package io.github.fpqc.doxa.shared.reader

enum class RsvpDisplayStyle { LETTER_LOCK, NORMAL }
enum class RsvpFontMode { MONOSPACE, READER_SANS, READER_SERIF }

data class RsvpSettings(
    val wpm: Int = DEFAULT_WPM,
    val rampEnabled: Boolean = false,
    val rampTargetWpm: Int = DEFAULT_RAMP_TARGET_WPM,
    val rampDurationSeconds: Int = DEFAULT_RAMP_DURATION_SEC,
    val displayStyle: RsvpDisplayStyle = RsvpDisplayStyle.LETTER_LOCK,
    val fontSizeSp: Float = DEFAULT_FONT_SIZE_SP,
    val smartPunctuationPause: Boolean = true,
    val darkFocusBackdrop: Boolean = false,
    val fontMode: RsvpFontMode = RsvpFontMode.MONOSPACE,
    val backgroundTransparency: Float = DEFAULT_BACKGROUND_TRANSPARENCY,
    val keepControlsVisible: Boolean = false,
    val trackWordInBackground: Boolean = true,
    val headerVerticalFraction: Float = DEFAULT_HEADER_VERTICAL_FRACTION,
) {
    val effectiveTargetWpm: Int
        get() = maxOf(wpm.coerceIn(MIN_WPM, MAX_WPM), rampTargetWpm.coerceIn(MIN_WPM, MAX_WPM))

    fun normalized(): RsvpSettings = copy(
        wpm = wpm.coerceIn(MIN_WPM, MAX_WPM),
        rampTargetWpm = rampTargetWpm.coerceIn(MIN_WPM, MAX_WPM),
        rampDurationSeconds = rampDurationSeconds.coerceIn(MIN_RAMP_DURATION_SEC, MAX_RAMP_DURATION_SEC),
        fontSizeSp = fontSizeSp.coerceIn(MIN_FONT_SIZE_SP, MAX_FONT_SIZE_SP),
        backgroundTransparency = if (backgroundTransparency.isNaN()) {
            DEFAULT_BACKGROUND_TRANSPARENCY
        } else {
            backgroundTransparency.coerceIn(MIN_BACKGROUND_TRANSPARENCY, MAX_BACKGROUND_TRANSPARENCY)
        },
        headerVerticalFraction = if (headerVerticalFraction.isNaN()) {
            DEFAULT_HEADER_VERTICAL_FRACTION
        } else {
            headerVerticalFraction.coerceIn(MIN_HEADER_VERTICAL_FRACTION, MAX_HEADER_VERTICAL_FRACTION)
        },
    )

    companion object {
        const val MIN_WPM = 100
        const val MAX_WPM = 900
        const val DEFAULT_WPM = 300
        const val DEFAULT_RAMP_TARGET_WPM = 600
        const val MIN_RAMP_DURATION_SEC = 30
        const val MAX_RAMP_DURATION_SEC = 900
        const val DEFAULT_RAMP_DURATION_SEC = 180
        const val MIN_FONT_SIZE_SP = 24f
        const val MAX_FONT_SIZE_SP = 68f
        const val DEFAULT_FONT_SIZE_SP = 42f
        const val MIN_BACKGROUND_TRANSPARENCY = 0f
        const val MAX_BACKGROUND_TRANSPARENCY = 1f
        const val DEFAULT_BACKGROUND_TRANSPARENCY = 0.25f
        const val MIN_HEADER_VERTICAL_FRACTION = 0f
        const val MAX_HEADER_VERTICAL_FRACTION = 1f
        const val DEFAULT_HEADER_VERTICAL_FRACTION = 0f
    }
}

data class RsvpSourceBlock(
    val blockIndex: Int,
    val text: String,
    val originOffset: Int,
    val authoredOffset: Int? = null,
)

data class RsvpWord(
    val text: String,
    val orpIndex: Int,
    val spineIndex: Int,
    val blockIndex: Int,
    val charOffset: Int,
    val charEnd: Int,
    val authoredOffset: Int? = null,
    val isSentenceStart: Boolean = false,
    val isSentenceEnd: Boolean = false,
    val isParagraphEnd: Boolean = false,
) {
    val safeOrpIndex: Int
        get() {
            if (text.isEmpty()) return 0
            val idx = orpIndex.coerceIn(0, text.lastIndex)
            return if (text[idx].isLowSurrogate() && idx > 0 && text[idx - 1].isHighSurrogate()) idx - 1 else idx
        }
    val safeOrpEndIndex: Int
        get() {
            if (text.isEmpty()) return 0
            val start = safeOrpIndex
            val isPair = text[start].isHighSurrogate() && start + 1 < text.length && text[start + 1].isLowSurrogate()
            return (start + if (isPair) 2 else 1).coerceAtMost(text.length)
        }
    val prefix: String get() = if (text.isEmpty()) "" else text.substring(0, safeOrpIndex)
    val pivot: String get() = if (text.isEmpty()) "" else text.substring(safeOrpIndex, safeOrpEndIndex)
    val suffix: String get() = if (text.isEmpty() || safeOrpEndIndex >= text.length) "" else text.substring(safeOrpEndIndex)
}
