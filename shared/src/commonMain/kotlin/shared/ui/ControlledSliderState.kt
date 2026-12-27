package io.github.fpqc.doxa.shared.ui

import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/** Keep the setting authoritative after resets and step-button changes, including during a drag. */
@Composable
fun rememberControlledSliderState(
    value: Float,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
): SliderState {
    val state = remember(steps, range) { SliderState(value, steps, range) }
    state.value = value
    return state
}
