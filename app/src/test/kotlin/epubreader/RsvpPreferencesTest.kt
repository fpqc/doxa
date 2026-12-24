package io.github.fpqc.doxa.epubreader

import android.content.Context
import androidx.core.content.edit
import io.github.fpqc.doxa.shared.reader.RsvpDisplayStyle
import io.github.fpqc.doxa.shared.reader.RsvpFontMode
import io.github.fpqc.doxa.shared.reader.RsvpSettings
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class RsvpPreferencesTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val prefs get() = context.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)

    @Before fun resetPreferences() {
        prefs.edit { clear() }
    }

    @Test fun defaults() {
        val loaded = loadRsvpSettings(context)
        assertEquals(RsvpSettings(), loaded)
        assertEquals(0.25f, loaded.backgroundTransparency, 0f)
        assertEquals(false, loaded.keepControlsVisible)
        assertEquals(true, loaded.trackWordInBackground)
        assertEquals(0f, loaded.headerVerticalFraction, 0f)
    }

    @Test fun roundTrip() {
        val settings = RsvpSettings(
            wpm = 340,
            rampEnabled = true,
            rampTargetWpm = 750,
            rampDurationSeconds = 240,
            displayStyle = RsvpDisplayStyle.NORMAL,
            fontSizeSp = 50f,
            smartPunctuationPause = false,
            darkFocusBackdrop = true,
            fontMode = RsvpFontMode.READER_SERIF,
            backgroundTransparency = 0.6f,
            keepControlsVisible = true,
            trackWordInBackground = false,
            headerVerticalFraction = 0.4f,
        )
        saveRsvpSettings(context, settings)
        assertEquals(settings, loadRsvpSettings(context))
    }

    @Test fun loadAndSaveClampWpm() {
        prefs.edit {
            putInt("rsvp_wpm", 99)
            putInt("rsvp_ramp_target_wpm", 901)
        }
        assertEquals(100, loadRsvpSettings(context).wpm)
        assertEquals(900, loadRsvpSettings(context).rampTargetWpm)
        saveRsvpSettings(context, RsvpSettings(wpm = 901, rampTargetWpm = 99))
        assertEquals(900, prefs.getInt("rsvp_wpm", 0))
        assertEquals(100, prefs.getInt("rsvp_ramp_target_wpm", 0))
    }

    @Test fun unknownEnumsUseDefaults() {
        prefs.edit {
            putString("rsvp_display_style", "future_style")
            putString("rsvp_font_mode", "future_font")
        }
        assertEquals(RsvpSettings().displayStyle, loadRsvpSettings(context).displayStyle)
        assertEquals(RsvpSettings().fontMode, loadRsvpSettings(context).fontMode)
    }

    @Test fun loadClampsBackgroundTransparency() {
        prefs.edit { putFloat("rsvp_background_transparency", -0.5f) }
        assertEquals(0f, loadRsvpSettings(context).backgroundTransparency, 0f)

        prefs.edit { putFloat("rsvp_background_transparency", 1.5f) }
        assertEquals(1f, loadRsvpSettings(context).backgroundTransparency, 0f)

        prefs.edit { putFloat("rsvp_background_transparency", Float.NaN) }
        assertEquals(0.25f, loadRsvpSettings(context).backgroundTransparency, 0f)

        prefs.edit { putFloat("rsvp_header_vertical_fraction", -0.5f) }
        assertEquals(0f, loadRsvpSettings(context).headerVerticalFraction, 0f)

        prefs.edit { putFloat("rsvp_header_vertical_fraction", 1.5f) }
        assertEquals(1f, loadRsvpSettings(context).headerVerticalFraction, 0f)

        prefs.edit { putFloat("rsvp_header_vertical_fraction", Float.NaN) }
        assertEquals(0f, loadRsvpSettings(context).headerVerticalFraction, 0f)
    }
}
