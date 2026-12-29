@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")
package lab.turn

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

// Branch counts only. Read Foundation's own test counters synchronously around scrollBy.
@Composable
internal fun GeometryCheck(record: (String) -> Unit) {
    var shape by remember { mutableIntStateOf(0) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        key(shape) {
            val pager = rememberPagerState(initialPage = 10) { 21 }
            HorizontalPager(
                pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1,
                contentPadding = PaddingValues(horizontal = if (shape == 2) maxWidth * .15f else 0.dp),
                pageSpacing = if (shape == 0) 0.dp else 8.dp
            ) { Box(Modifier.fillMaxSize()) }
            LaunchedEffect(pager) {
                withFrameNanos { }
                val stride = pager.layoutInfo.run { pageSize + pageSpacing }
                check(stride > 0)
                for (sign in listOf(1, -1)) for (drag in listOf(0, 4)) {
                    fun px(i: Int) = (stride * i / 16f).roundToInt()
                    suspend fun reset() {
                        pager.scrollToPage(10)
                        if (drag > 0) pager.scroll { check(scrollBy(sign * px(drag).toFloat()) == sign * px(drag).toFloat()) }
                        withFrameNanos { }
                    }
                    suspend fun route(deltas: List<Float>): String {
                        reset()
                        val path = StringBuilder()
                        pager.scroll {
                            for (d in deltas) {
                                val before = pager.layoutWithMeasurement
                                val total = pager.numMeasurePasses
                                check(scrollBy(sign * d) == sign * d)
                                check(pager.numMeasurePasses == total + 1)
                                path.append(if (pager.layoutWithMeasurement == before) '.' else 'M')
                                withFrameNanos { }
                            }
                        }
                        return path.toString()
                    }
                    val small = route(listOf(.31f, .69f, 1f))
                    val path = route((drag until drag + 64).map { (px(it + 1) - px(it)).toFloat() })
                    check(pager.currentPage == 10 + sign * 4)
                    check((pager.currentPageOffsetFraction * stride).roundToInt() == sign * px(drag))
                    record("$shape,$stride,$sign,$drag,$small,$path")
                }
                if (shape < 2) shape++
            }
        }
    }
}
