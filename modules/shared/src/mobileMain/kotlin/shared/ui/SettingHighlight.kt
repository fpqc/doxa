package io.github.fpqc.doxa.shared.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** One destination cue per opening, after sheet expansion and any scrolling. */
@Composable
fun Modifier.highlightSetting(requested: Boolean, expanded: Boolean): Modifier {
    if (!requested) return this
    val target = remember { BringIntoViewRequester() }
    val strength = remember { Animatable(0f) }
    val tint = MaterialTheme.colorScheme.primary
    val animate = rememberReaderMotionPolicy().animationsEnabled
    LaunchedEffect(expanded) {
        if (!expanded) return@LaunchedEffect
        withFrameNanos { }
        target.bringIntoView()
        if (animate) strength.animateTo(.22f, tween(120)) else strength.snapTo(.22f)
        delay(450)
        if (animate) strength.animateTo(0f, tween(520)) else strength.snapTo(0f)
    }
    return bringIntoViewRequester(target).drawBehind {
        if (strength.value > 0f) drawRoundRect(tint.copy(alpha = strength.value), cornerRadius = CornerRadius(12.dp.toPx()))
    }
}
