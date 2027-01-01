package io.github.fpqc.doxa.tts

import io.github.fpqc.doxa.PlaybackHost
import io.github.fpqc.doxa.PlaybackPriority

internal const val KEY_SPEECH_COMMAND = "speech_command"

/** The service can connect after a different surface has already won playback. */
internal fun PlaybackPriority.speechCommand(
    readerRequest: Long?,
    continuation: Boolean,
    paused: Boolean,
): Long? {
    // Popup speech has no earlier reader gesture. An automatic continuation must never reclaim.
    if (readerRequest == null && !continuation && !paused) claim(PlaybackHost.SPEECH)
    return version.takeIf { canPublish(PlaybackHost.SPEECH) }
}

internal fun PlaybackPriority.acceptsSpeechCommand(command: Long): Boolean =
    command == version && canPublish(PlaybackHost.SPEECH)
