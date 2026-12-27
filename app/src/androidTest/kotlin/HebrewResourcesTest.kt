package io.github.fpqc.doxa

import android.content.res.Configuration
import android.view.View
import androidx.test.platform.app.InstrumentationRegistry
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class HebrewResourcesTest {
    @Test
    fun hebrewLocaleLoadsRtlResourcesWithoutChangingTheDeviceLanguage() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val config = Configuration(app.resources.configuration).apply {
            setLocale(Locale.forLanguageTag("he-IL"))
        }
        val resources = app.createConfigurationContext(config).resources

        assertEquals(View.LAYOUT_DIRECTION_RTL, resources.configuration.layoutDirection)
        assertEquals("עברית", resources.getString(R.string.language_hebrew))
        assertEquals("הוספת סימנייה", resources.getString(R.string.audiobooks_add_bookmark))
        assertEquals("ספר", resources.getQuantityString(R.plurals.book_word, 1))
        assertEquals("ספרים", resources.getQuantityString(R.plurals.book_word, 2))
    }
}
