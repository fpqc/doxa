package io.github.fpqc.doxa.shared.reader

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.paginatedreader.BlockStyle
import kotlin.test.Test
import kotlin.test.assertEquals

class SharedMeasureImageSizeTest {
    private fun width(intrinsic: Float, cssWidth: Dp = Dp.Unspecified): Float =
        sharedNativeImageBaseWidthPx(intrinsic, BlockStyle(width = cssWidth), Density(1f), 804f)

    @Test
    fun imageBaseWidthUsesPublishedWidthOrContainedIntrinsicWidth() {
        assertEquals(60f, width(60f))
        assertEquals(804f, width(1200f))
        assertEquals(300f, width(60f, 300.dp))
    }
}
