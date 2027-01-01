@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class
)

package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun androidx.compose.foundation.layout.RowScope.AutoScrollSpeedControls(
    labels: SharedMobileAutoScrollLabels,
    speed: Float,
    minSpeed: Float,
    maxSpeed: Float,
    useSlider: Boolean,
    onSpeedChange: (Float) -> Unit,
    onMinSpeedChange: (Float) -> Unit,
    onMaxSpeedChange: (Float) -> Unit,
) {
    val safeMax = maxSpeed.coerceAtLeast(minSpeed)
    val safeSpeed = speed.coerceIn(minSpeed, safeMax)
    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                SharedMobileAutoScrollSpeedMenu(
                    label = labels.min,
                    value = minSpeed,
                    onValueChange = onMinSpeedChange
                )
                SharedMobileAutoScrollSpeedMenu(
                    label = labels.max,
                    value = maxSpeed,
                    onValueChange = onMaxSpeedChange
                )
            }
            Spacer(Modifier.height(4.dp))
            if (useSlider) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = sharedMobileAutoScrollSpeedLabel(safeSpeed),
                        style = MaterialTheme.typography.titleMedium
                            .copy(fontFeatureSettings = "tnum"),
                        modifier = Modifier.width(45.dp),
                        textAlign = TextAlign.End
                    )
                    val steps = ((safeMax - minSpeed) / 0.1f).roundToInt() - 1
                    Slider(
                        state = rememberControlledSliderState(safeSpeed, minSpeed..safeMax, steps.coerceAtLeast(0)),
                        enabled = safeMax > minSpeed,
                        onValueChange = {
                            onSpeedChange(snapSharedMobileAutoScrollSpeed(it).coerceIn(minSpeed, safeMax))
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.height(48.dp).fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(
                            enabled = safeSpeed > minSpeed,
                            onClick = {
                                onSpeedChange(
                                    snapSharedMobileAutoScrollSpeed(safeSpeed - 0.1f)
                                        .coerceAtLeast(minSpeed)
                                )
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                Icons.Default.Remove,
                                labels.slower
                            )
                        }
                        Text(
                            text = sharedMobileAutoScrollSpeedLabel(safeSpeed),
                            style = MaterialTheme.typography.titleMedium
                                .copy(fontFeatureSettings = "tnum"),
                            textAlign = TextAlign.Center
                        )
                        IconButton(
                            enabled = safeSpeed < safeMax,
                            onClick = {
                                onSpeedChange(
                                    snapSharedMobileAutoScrollSpeed(safeSpeed + 0.1f)
                                        .coerceAtMost(safeMax)
                                )
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                Icons.Default.Add,
                                labels.faster
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Android `SpeedDropdown`: a small primary label that opens the speed options. */
@Composable
private fun SharedMobileAutoScrollSpeedMenu(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Text(
            text = "$label: ${sharedMobileAutoScrollSpeedLabel(value)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .clickable { expanded = true }
                .padding(4.dp)
        )
        SharedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            sharedMobileAutoScrollSpeedOptions.forEach { option ->
                DropdownMenuItem(
                    text = { Text(sharedMobileAutoScrollSpeedLabel(option)) },
                    onClick = {
                        onValueChange(option)
                        expanded = false
                    }
                )
            }
        }
    }
}
