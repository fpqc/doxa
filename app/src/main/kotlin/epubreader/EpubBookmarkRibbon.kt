package io.github.fpqc.doxa.epubreader

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInQuad
import androidx.compose.animation.core.EaseOutQuad
import androidx.compose.animation.core.EaseInOutSine
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.R

@Composable
internal fun EpubBookmarkRibbon(marked: Boolean, reduceMotion: Boolean, onToggle: () -> Unit) {
    val target = if (marked) 16f else 0f
    val depth = remember { Animatable(target) }
    var tappedTarget by remember { mutableStateOf<Boolean?>(null) }
    val ribbon = remember { Path() }
    LaunchedEffect(marked, reduceMotion) {
        val animate = tappedTarget == marked
        tappedTarget = null
        if (reduceMotion || !animate) {
            depth.snapTo(target)
        } else if (depth.value != target) {
            // Both gestures pull the same ribbon down before it retracts.
            if (marked) {
                depth.animateTo(55f, tween(350, easing = EaseOutQuad))
                depth.animateTo(target, tween(620, easing = EaseInOutSine))
            } else {
                depth.animateTo(55f, tween(600, easing = EaseInOutSine))
                depth.animateTo(target, tween(350, easing = EaseInQuad))
            }
        }
    }
    val label = stringResource(if (marked) R.string.menu_remove_bookmark else R.string.menu_bookmark_this_page)
    val tint = MaterialTheme.colorScheme.primary
    Box(
        Modifier.size(72.dp, 56.dp).clipToBounds()
            .semantics { contentDescription = label }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = { tappedTarget = !marked; onToggle() },
            )
    ) {
        Canvas(Modifier.align(AbsoluteAlignment.TopRight).absoluteOffset(x = (-27).dp).size(35.dp, 55.dp)) {
            val tip = depth.value.dp.toPx()
            if (tip > 0f) {
                ribbon.apply {
                    reset()
                    moveTo(0f, -size.height)
                    lineTo(size.width, -size.height)
                    lineTo(size.width, tip)
                    lineTo(size.width / 2, tip - 10.5.dp.toPx())
                    lineTo(0f, tip)
                    close()
                }
                drawPath(ribbon, tint)
            }
        }
    }
}
