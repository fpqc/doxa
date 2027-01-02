package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.MAX_CUSTOM_SLEEP_TIMERS
import io.github.fpqc.doxa.shared.addCustomSleepTimer
import io.github.fpqc.doxa.shared.removeCustomSleepTimer
import io.github.fpqc.doxa.shared.sanitizeCustomSleepTimerMinutes

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SharedMobileAudiobookSleepTimerDialog(
    onDurationSelected: (Int) -> Unit,
    onDismiss: () -> Unit,
    customDurations: List<Int> = emptyList(),
    onCustomDurationsChange: (List<Int>) -> Unit = {},
) {
    val durations = listOf(1, 15, 30, 45, 60)
    val savedDurations = sanitizeCustomSleepTimerMinutes(customDurations)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(readerString("audiobooks_sleep_timer", "Sleep timer")) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SavedTimerChoices(onDurationSelected, onCustomDurationsChange, savedDurations)
                Text(
                    readerString("audiobooks_quick_timers", "Quick timers"),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    durations.forEach { minutes ->
                        AssistChip(
                            onClick = { onDurationSelected(minutes) },
                            label = { Text(durationLabel(minutes)) },
                        )
                    }
                }
                CustomTimerEditor(onCustomDurationsChange, savedDurations)
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(readerString("action_cancel", "Cancel"))
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavedTimerChoices(
    onDurationSelected: (Int) -> Unit,
    onCustomDurationsChange: (List<Int>) -> Unit,
    savedDurations: List<Int>,
) {
    if (savedDurations.isNotEmpty()) {
        Text(
            readerString("audiobooks_your_timers", "Your timers"),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            savedDurations.forEach { minutes ->
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            durationLabel(minutes),
                            modifier = Modifier.clickable { onDurationSelected(minutes) }
                                .padding(start = 14.dp, end = 6.dp, top = 9.dp, bottom = 9.dp),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        IconButton(
                            onClick = { onCustomDurationsChange(removeCustomSleepTimer(savedDurations, minutes)) },
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = readerString("audiobooks_remove_custom_timer", "Remove custom timer"),
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomTimerEditor(
    onCustomDurationsChange: (List<Int>) -> Unit,
    savedDurations: List<Int>,
) {
    var addingCustom by remember { mutableStateOf(false) }
    var hoursText by remember { mutableStateOf("") }
    var minutesText by remember { mutableStateOf("") }
    val enteredHours = hoursText.toIntOrNull() ?: 0
    val enteredMinutes = minutesText.toIntOrNull() ?: 0
    val enteredTotal = enteredHours * 60 + enteredMinutes
    val customTimerValid = enteredHours >= 0 && enteredMinutes in 0..59 &&
        enteredTotal in 1..(24 * 60) && enteredTotal !in savedDurations
    if (addingCustom) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(readerString("audiobooks_custom_timer", "Custom timer"), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = hoursText,
                    onValueChange = { value -> hoursText = value.filter(Char::isDigit).take(2) },
                    modifier = Modifier.weight(1f),
                    label = { Text(readerString("audiobooks_timer_hours", "Hours")) },
                    placeholder = { Text("0") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = minutesText,
                    onValueChange = { value -> minutesText = value.filter(Char::isDigit).take(2) },
                    modifier = Modifier.weight(1f),
                    label = { Text(readerString("audiobooks_timer_minutes", "Minutes")) },
                    placeholder = { Text("00") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    isError = minutesText.toIntOrNull()?.let { it !in 0..59 } == true,
                )
                Button(
                    enabled = customTimerValid,
                    onClick = {
                        onCustomDurationsChange(addCustomSleepTimer(savedDurations, enteredHours, enteredMinutes))
                        hoursText = ""
                        minutesText = ""
                        addingCustom = false
                    },
                ) {
                    Text(readerString("action_save", "Save"))
                }
            }
        }
    } else {
        TextButton(
            onClick = { addingCustom = true },
            enabled = savedDurations.size < MAX_CUSTOM_SLEEP_TIMERS,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(
                if (savedDurations.size < MAX_CUSTOM_SLEEP_TIMERS) {
                    readerString("audiobooks_add_custom_timer", "Add custom timer")
                } else {
                    readerString("audiobooks_custom_timer_limit", "Up to 3 custom timers")
                }
            )
        }
    }
}

@Composable
private fun durationLabel(totalMinutes: Int): String {
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 && minutes > 0 -> readerString(
            "audiobooks_hours_minutes",
            "%1\$d hr %2\$d min",
            hours,
            minutes,
        )
        hours == 1 -> readerString("audiobooks_one_hour", "1 hour")
        hours > 1 -> readerString("audiobooks_hours", "%1\$d hours", hours)
        minutes == 1 -> readerString("audiobooks_one_minute", "1 minute")
        else -> readerString("audiobooks_minutes", "%1\$d minutes", minutes)
    }
}
