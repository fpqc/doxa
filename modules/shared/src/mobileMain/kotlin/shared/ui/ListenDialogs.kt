package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

internal enum class ListenDialog { SPEED, TIMER }

@Composable
internal fun ListenMenu(
    isActive: Boolean,
    onStopPlayback: () -> Unit,
    onDismiss: () -> Unit,
    onOpenVoiceSettings: (() -> Unit)? = null,
) {
    var showMenu by remember(isActive) { mutableStateOf(false) }
    Box {
        IconButton(onClick = { showMenu = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = readerString("content_desc_more_options", "More options"))
        }
        SharedDropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
            if (onOpenVoiceSettings != null) {
                DropdownMenuItem(
                    text = { Text(readerString("menu_tts_voice_settings", "TTS Voice Settings")) },
                    leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    onClick = {
                        showMenu = false
                        onOpenVoiceSettings()
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(readerString("audiobooks_stop_playback", "Stop playback")) },
                leadingIcon = { Icon(Icons.Default.Close, contentDescription = null) },
                enabled = isActive,
                onClick = {
                    showMenu = false
                    onStopPlayback()
                    onDismiss()
                },
            )
        }
    }
}

@Composable
internal fun ListenDialogs(
    dialog: ListenDialog?,
    speed: Float,
    onSpeedChange: (Float) -> Unit,
    customSleepTimerMinutes: List<Int>,
    onCustomSleepTimerMinutesChange: (List<Int>) -> Unit,
    onSleepTimer: (Int?) -> Unit,
    dismiss: () -> Unit,
) {
    when (dialog) {
        null -> Unit
        ListenDialog.SPEED -> SharedMobileAudiobookSpeedDialog(
            currentSpeed = speed.takeIf { it > 0f } ?: 1f,
            onSpeedSelected = onSpeedChange,
            onDismiss = dismiss,
        )
        ListenDialog.TIMER -> SharedMobileAudiobookSleepTimerDialog(
            customDurations = customSleepTimerMinutes,
            onCustomDurationsChange = onCustomSleepTimerMinutesChange,
            onDurationSelected = { minutes ->
                onSleepTimer(minutes)
                dismiss()
            },
            onCancelSleep = {
                onSleepTimer(null)
                dismiss()
            },
            onDismiss = dismiss,
        )
    }
}
