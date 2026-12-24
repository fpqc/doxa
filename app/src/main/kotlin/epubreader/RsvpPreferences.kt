package io.github.fpqc.doxa.epubreader

import android.content.Context
import androidx.core.content.edit
import io.github.fpqc.doxa.shared.reader.RsvpDisplayStyle
import io.github.fpqc.doxa.shared.reader.RsvpFontMode
import io.github.fpqc.doxa.shared.reader.RsvpSettings

private const val WPM = "rsvp_wpm"
private const val RAMP_ENABLED = "rsvp_ramp_enabled"
private const val RAMP_TARGET = "rsvp_ramp_target_wpm"
private const val RAMP_DURATION = "rsvp_ramp_duration_sec"
private const val DISPLAY_STYLE = "rsvp_display_style"
private const val FONT_SIZE = "rsvp_font_size_sp"
private const val SMART_PAUSE = "rsvp_smart_pause"
private const val DARK_FOCUS = "rsvp_dark_focus"
private const val FONT_MODE = "rsvp_font_mode"
private const val BACKGROUND_TRANSPARENCY = "rsvp_background_transparency"
private const val KEEP_CONTROLS_VISIBLE = "rsvp_keep_controls_visible"
private const val TRACK_WORD_BACKGROUND = "rsvp_track_word_background"
private const val HEADER_VERTICAL_FRACTION = "rsvp_header_vertical_fraction"

internal fun loadRsvpSettings(context: Context): RsvpSettings {
    val prefs = context.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)
    val defaults = RsvpSettings()
    val displayStyle = prefs.getString(DISPLAY_STYLE, null)
    val fontMode = prefs.getString(FONT_MODE, null)
    return RsvpSettings(
        wpm = prefs.getInt(WPM, defaults.wpm),
        rampEnabled = prefs.getBoolean(RAMP_ENABLED, defaults.rampEnabled),
        rampTargetWpm = prefs.getInt(RAMP_TARGET, defaults.rampTargetWpm),
        rampDurationSeconds = prefs.getInt(RAMP_DURATION, defaults.rampDurationSeconds),
        displayStyle = RsvpDisplayStyle.entries.firstOrNull { it.name == displayStyle } ?: defaults.displayStyle,
        fontSizeSp = prefs.getFloat(FONT_SIZE, defaults.fontSizeSp),
        smartPunctuationPause = prefs.getBoolean(SMART_PAUSE, defaults.smartPunctuationPause),
        darkFocusBackdrop = prefs.getBoolean(DARK_FOCUS, defaults.darkFocusBackdrop),
        fontMode = RsvpFontMode.entries.firstOrNull { it.name == fontMode } ?: defaults.fontMode,
        backgroundTransparency = prefs.getFloat(BACKGROUND_TRANSPARENCY, defaults.backgroundTransparency),
        keepControlsVisible = prefs.getBoolean(KEEP_CONTROLS_VISIBLE, defaults.keepControlsVisible),
        trackWordInBackground = prefs.getBoolean(TRACK_WORD_BACKGROUND, defaults.trackWordInBackground),
        headerVerticalFraction = prefs.getFloat(HEADER_VERTICAL_FRACTION, defaults.headerVerticalFraction),
    ).normalized()
}

internal fun saveRsvpSettings(context: Context, settings: RsvpSettings) {
    val normalized = settings.normalized()
    context.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE).edit {
        putInt(WPM, normalized.wpm)
        putBoolean(RAMP_ENABLED, normalized.rampEnabled)
        putInt(RAMP_TARGET, normalized.rampTargetWpm)
        putInt(RAMP_DURATION, normalized.rampDurationSeconds)
        putString(DISPLAY_STYLE, normalized.displayStyle.name)
        putFloat(FONT_SIZE, normalized.fontSizeSp)
        putBoolean(SMART_PAUSE, normalized.smartPunctuationPause)
        putBoolean(DARK_FOCUS, normalized.darkFocusBackdrop)
        putString(FONT_MODE, normalized.fontMode.name)
        putFloat(BACKGROUND_TRANSPARENCY, normalized.backgroundTransparency)
        putBoolean(KEEP_CONTROLS_VISIBLE, normalized.keepControlsVisible)
        putBoolean(TRACK_WORD_BACKGROUND, normalized.trackWordInBackground)
        putFloat(HEADER_VERTICAL_FRACTION, normalized.headerVerticalFraction)
    }
}
