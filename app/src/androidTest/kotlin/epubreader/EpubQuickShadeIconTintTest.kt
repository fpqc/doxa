package io.github.fpqc.doxa.epubreader

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.R
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class EpubQuickShadeIconTintTest {
    @get:Rule val ui = createComposeRule()

    @Test fun editIconUsesThemeTintInsteadOfTheBlackVectorFill() {
        val edit = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.qs_edit)
        ui.setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                surfaceContainer = Color.Black,
                onSurface = Color.Red,
                onSurfaceVariant = Color.Red,
            )) {
                ShadeContent(ControlPanel(ControlLayout.recommended(), emptyMap()),
                    emptyList(), 0.dp, 0, {}, {}, {})
            }
        }
        // Isolate the actual edit button so the settings icon cannot mask a regression.
        val bitmap = ui.onNodeWithContentDescription(edit).captureToImage().asAndroidBitmap()
        var tintedPixels = 0
        for (x in 0 until bitmap.width) {
            for (y in 0 until bitmap.height) {
                val pixel = bitmap.getPixel(x, y)
                val red = (pixel shr 16) and 0xFF
                val green = (pixel shr 8) and 0xFF
                val blue = pixel and 0xFF
                if (red > 180 && green < 90 && blue < 90) tintedPixels++
            }
        }

        assertTrue("Missing themed edit icon", tintedPixels > 20)
    }
}
