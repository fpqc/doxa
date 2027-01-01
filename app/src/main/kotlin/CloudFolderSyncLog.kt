package io.github.fpqc.doxa

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import timber.log.Timber

/**
 * The single log tag for local folder and reader diagnostics.
 *
 * Folder names, provider URIs, account IDs, Drive object IDs, and exception
 * messages can contain user data. Callers should log only the derived values
 * exposed by this file rather than interpolating those values directly.
 */
internal const val CLOUD_FOLDER_SYNC_LOG_TAG = "EpistemeCloudFolderSync"

private val CLOUD_FOLDER_HEX_DIGITS = "0123456789abcdef".toCharArray()

/**
 * Lowercase hex without the per-byte `String.format` formatter.
 *
 * `String.format` builds a `java.util.Formatter` (and its `StringBuilder`) for
 * every call, so hex-formatting a 32-byte SHA-256 digest one byte at a time
 * allocated ~32 formatters plus their buffers per safe-id. The first
 * `StringBuilder` of one such call was the failing allocation in
 * crashlytics-triage #72. These tokens are generated per book/sidecar in folder
 * sync and on the main thread during reader close, so the churn landed exactly
 * in the memory-pressure paths it worsened. Bytes are formatted unsigned (two
 * digits for every value 0x00..0xFF), matching what the formatter produced.
 */
private fun ByteArray.toLowercaseHex(): String {
    val chars = CharArray(size * 2)
    var index = 0
    for (byte in this) {
        val value = byte.toInt() and 0xFF
        chars[index++] = CLOUD_FOLDER_HEX_DIGITS[value ushr 4]
        chars[index++] = CLOUD_FOLDER_HEX_DIGITS[value and 0x0F]
    }
    return chars.concatToString()
}

internal fun cloudFolderSafeId(value: String?, length: Int = 12): String {
    val normalized = value?.trim().orEmpty()
    if (normalized.isBlank()) return "none"
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(normalized.toByteArray(StandardCharsets.UTF_8))
        .toLowercaseHex()
    return digest.take(length.coerceIn(8, digest.length))
}

internal fun cloudFolderSafeUri(uri: android.net.Uri?, length: Int = 12): String =
    cloudFolderSafeId(uri?.toString(), length)

/**
 * A deterministic, privacy-safe correlation value for one logical cloud
 * operation.  The input is never logged; only its SHA-256-derived token is
 * returned.  Keeping this in the common logging helper makes it difficult for
 * a future call site to accidentally put an account, URI, path, or book ID in
 * logcat while still allowing two devices to correlate the same generation.
 */
internal fun cloudFolderSyncCorrelationId(vararg values: Any?): String =
    cloudFolderSafeId(
        values.joinToString("\u0000") { value -> value?.toString().orEmpty() },
        length = 16,
    )

internal fun cloudFolderOperationId(vararg values: Any?): String =
    "op_${cloudFolderSyncCorrelationId(*values)}"

internal fun cloudFolderLogD(message: String) {
    Timber.tag(CLOUD_FOLDER_SYNC_LOG_TAG).d(message)
}

internal fun cloudFolderLogW(message: String) {
    Timber.tag(CLOUD_FOLDER_SYNC_LOG_TAG).w(message)
}
