package io.github.fpqc.doxa.epubreader

import android.content.Context
import io.github.fpqc.doxa.loadGlobalTextureTransparency
import io.github.fpqc.doxa.loadEpubTextureTransparency
import io.github.fpqc.doxa.loadReaderThemeId
import io.github.fpqc.doxa.saveGlobalTextureTransparency
import io.github.fpqc.doxa.saveReaderThemeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class EpubThemeTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @Before fun setup() {
        saveReaderThemeId(context, "paper")
        saveGlobalTextureTransparency(context, 0.25f)
    }

    @Test fun libraryThemeCannotSwitchToOrOverwriteBookScope() {
        val book = EpubTheme(context, "scoped")
        book.select("night")
        val library = EpubTheme(context, "", globalOnly = true)
        library.useLocal(true)
        assertTrue(!library.local)
        library.select("sepia")
        assertEquals("night", EpubTheme(context, "scoped").id)
        assertEquals("sepia", EpubTheme(context, "new-book").id)
    }

    @Test fun defaultThemeEditsArePrivateToThisBook() {
        val state = EpubTheme(context, "new")
        assertTrue(state.local)
        state.select("night")
        assertEquals("paper", EpubTheme(context, "other").id)
    }

    @Test fun firstLocalSwitchCopiesBothPreferencesAndDoesNotChangeOtherBooks() {
        saveThemeIsLocal(context, "a", false)
        val state = EpubTheme(context, "a")
        state.useLocal(true)
        assertEquals("paper", loadLocalThemeId(context, "a"))
        assertEquals(0.25f, loadLocalThemeTransparency(context, "a"))
        state.select("night")
        state.changeTransparency(0.7f)
        val restored = EpubTheme(context, "a")
        assertTrue(restored.local)
        assertEquals("night", restored.id)
        assertEquals(0.7f, restored.textureTransparency)
        val other = EpubTheme(context, "b")
        assertTrue(other.local)
        assertEquals("paper", other.id)
        assertEquals(0.25f, other.textureTransparency)
    }

    @Test fun togglingRestoresEachScopesLastValues() {
        saveThemeIsLocal(context, "a", false)
        val state = EpubTheme(context, "a")
        state.useLocal(true)
        state.select("night")
        state.changeTransparency(0.4f)
        state.useLocal(false)
        assertEquals("paper", state.id)
        assertEquals(0.25f, state.textureTransparency)
        state.select("system")
        state.changeTransparency(0.8f)
        assertEquals("system", loadReaderThemeId(context))
        assertEquals(0.8f, loadEpubTextureTransparency(context))
        assertEquals(0.25f, loadGlobalTextureTransparency(context))
        state.useLocal(true)
        assertEquals("night", state.id)
        assertEquals(0.4f, state.textureTransparency)
    }

    @Test fun missingLocalPreferenceIsSeededIndependently() {
        saveLocalThemeId(context, "a", "night")
        saveThemeIsLocal(context, "a", false)
        val state = EpubTheme(context, "a")
        state.useLocal(true)
        assertEquals("night", state.id)
        assertEquals(0.25f, loadLocalThemeTransparency(context, "a"))
    }
}
