package io.github.fpqc.doxa.data

import android.content.Context
import io.github.fpqc.doxa.READER_TEXTURE_DIR
import io.github.fpqc.doxa.shared.ReaderTextureFilePrefix
import java.io.File

internal const val FONTS_DIR = "custom_fonts"

/**
 * Android restores private appearance files relative to the destination profile.
 * Resolve at read time, so a missing or late file never causes a preference reset.
 * Only accept an exact path in this package, never another account's arbitrary file
 * with a matching basename. Only the destination is accessed on disk.
 */
private fun File.transferredAsset(path: String, folder: String): String {
    val root = File(this, folder)
    if (path.startsWith(root.path + "/")) return path
    if (name != "files") return path
    val packageName = parentFile?.name ?: return path
    val leaf = File(path).name
    if (leaf.isEmpty() || leaf == "." || leaf == "..") return path
    val sourceRoot = path.removeSuffix("/$packageName/files/$folder/$leaf")
    if (sourceRoot == path || !AndroidBackupRestoreCoordinator.androidUserRoot.matches(sourceRoot)) return path
    val destination = File(root, leaf)
    return runCatching {
        if (destination.isFile && destination.canonicalFile == File(canonicalFile, "$folder/$leaf")) {
            destination.absolutePath
        } else path
    }.getOrDefault(path)
}

internal fun File.transferredFont(font: CustomFontEntity): CustomFontEntity {
    if (font.isDeleted || font.fileName != File(font.path).name) return font
    val path = transferredAsset(font.path, FONTS_DIR)
    return if (path == font.path) font else font.copy(path = path)
}

internal fun File.transferredTypeface(value: String): String =
    if (value.startsWith("custom|")) "custom|" + transferredAsset(value.removePrefix("custom|"), FONTS_DIR)
    else value

internal fun File.transferredTexture(value: String): String =
    if (value.startsWith(ReaderTextureFilePrefix)) ReaderTextureFilePrefix +
        transferredAsset(value.removePrefix(ReaderTextureFilePrefix), READER_TEXTURE_DIR)
    else value

// Resolving filesDir can create a directory. External paths and built-in styles
// should round-trip as ordinary preference values without touching storage.
internal fun Context.transferredTypeface(value: String): String =
    if (value.startsWith("custom|/data/")) filesDir.transferredTypeface(value) else value

internal fun Context.transferredTexture(value: String): String =
    if (value.startsWith("${ReaderTextureFilePrefix}/data/")) filesDir.transferredTexture(value) else value
