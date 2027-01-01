package io.github.fpqc.doxa.epubreader

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.shared.ReaderTextureFilePrefix
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test

class EpubPaperTextureTest {
    @get:Rule val ui = createComposeRule()

    @Test fun changingAlphaReusesDecodedTileAndRepeatsItOnBothAxes() {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val file = File.createTempFile("reader-tile", ".png", cache)
        try {
            // Only the upper-left quadrant is white. A clamped or mirrored tile fails on repeat.
            val pixels = IntArray(16 * 16) { if (it % 16 < 8 && it / 16 < 8) -1 else 0xff000000.toInt() }
            val tile = Bitmap.createBitmap(pixels, 16, 16, Bitmap.Config.ARGB_8888)
            file.outputStream().use { check(tile.compress(Bitmap.CompressFormat.PNG, 100, it)) }

            val id = ReaderTextureFilePrefix + file.absolutePath
            val alpha = mutableFloatStateOf(1f)
            lateinit var painted: PageTexture
            ui.setContent {
                val paper = EpubPaper(Color.Black, Color.White, true, id, alpha.floatValue)
                val texture = requireNotNull(paper.rememberTexture())
                SideEffect { painted = texture }
                Box(Modifier.size(64.dp).testTag("paper").background(Color.Black).then(texture.modifier))
            }

            fun assertPattern(white: Int) {
                val image = ui.onNodeWithTag("paper").captureToImage().asAndroidBitmap()
                for (y in listOf(4, 20)) for (x in listOf(4, 20)) {
                    fun sample(dx: Int, dy: Int) = android.graphics.Color.red(image.getPixel(x + dx, y + dy))
                    assertEquals(white.toFloat(), sample(0, 0).toFloat(), 2f)
                    assertEquals(0, sample(8, 0))
                    assertEquals(0, sample(0, 8))
                }
            }

            assertPattern(255)
            val original = ui.runOnIdle { painted.bitmap }
            ui.runOnIdle { alpha.floatValue = .5f }
            assertPattern(128)
            ui.runOnIdle { assertSame(original, painted.bitmap) }
        } finally {
            file.delete()
        }
    }
}
