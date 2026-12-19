package io.github.fpqc.doxa

import android.content.Context
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ReaderSliderVisibilityTest {
    @Test fun visibilityIsSharedAcrossActiveReadersAndReopens() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("reader_slider_chrome_prefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("reader_slider_toggle_oldBook", false)
            .putBoolean("reader_slider_toggle_secondBook", true).putInt("unrelated", 42).apply()
        val first = ReaderSliderVisibility(context)
        val second = ReaderSliderVisibility(context)
        var text by first
        var pdf by second
        first.attach()
        second.attach()
        try {
            assertTrue(text && pdf)
            text = false
            assertFalse(pdf)
            val reopened by ReaderSliderVisibility(context)
            assertFalse(reopened)
            pdf = true
            assertTrue(text)
            assertFalse(prefs.contains("reader_slider_toggle_oldBook"))
            assertFalse(prefs.contains("reader_slider_toggle_secondBook"))
            assertEquals(42, prefs.getInt("unrelated", 0))
        } finally {
            first.detach()
            second.detach()
        }
    }
}
