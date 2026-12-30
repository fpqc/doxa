package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset

/** One readout per logical spread, inside both the turn and the overview transform.
 * Only a permanent readout reserves paper. Chrome visibility must never repaginate. */
internal class SpreadReadout(
    val reserve: Dp = 0.dp,
    val top: Boolean = false,
    val overview: OverviewChrome? = null,
    val label: (@Composable (Int, Dp) -> Unit)? = null,
) {
    fun bodyConstraints(page: Constraints, density: Density): Constraints =
        page.offset(vertical = -with(density) { reserve.roundToPx() })

    @Composable
    fun Frame(index: Int, textMargin: Dp, paper: Modifier = Modifier, content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().padding(
                top = if (top) reserve else 0.dp,
                bottom = if (top) 0.dp else reserve,
            )) { content() }
            val edge = Modifier.align(if (top) Alignment.TopCenter else Alignment.BottomCenter)
            if (label != null) {
                Box(edge) { label(index, textMargin) }
            } else if (reserve > 0.dp) {
                // Until counts settle, the reserved strip is still part of the moving paper.
                Spacer(edge.fillMaxWidth().height(reserve).then(paper))
            }
        }
    }
}
