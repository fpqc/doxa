package io.github.fpqc.doxa.tts

import java.io.File
import timber.log.Timber

private const val TTS_STREAM_WAV_HEADER_BYTES = 44L

internal fun resolveWavFileDurationMs(file: File): Long? {
    if (!file.exists() || file.length() <= TTS_STREAM_WAV_HEADER_BYTES) return null
    return try {
        val header = ByteArray(TTS_STREAM_WAV_HEADER_BYTES.toInt())
        val bytesRead = file.inputStream().use { it.read(header) }
        if (bytesRead < header.size) return null

        val riff = String(header, 0, 4, Charsets.US_ASCII)
        val wave = String(header, 8, 4, Charsets.US_ASCII)
        if (riff != "RIFF" || wave != "WAVE") return null

        val byteRate = java.nio.ByteBuffer.wrap(header, 28, 4)
            .order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .int
        if (byteRate <= 0) return null

        val headerDataSize = java.nio.ByteBuffer.wrap(header, 40, 4)
            .order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .int
            .toLong()
            .takeIf { it > 0L && it < file.length() }
        val audioBytes = headerDataSize ?: (file.length() - TTS_STREAM_WAV_HEADER_BYTES)
        ((audioBytes * 1_000L) / byteRate).coerceAtLeast(1L)
    } catch (e: Exception) {
        Timber.tag("TTS_CLOUD_DIAG").w(e, "Failed to read WAV duration for ${file.name}")
        null
    }
}
