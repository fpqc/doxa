package io.github.fpqc.doxa.desktop

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal fun importEpistemeDesktopData(
    data: File = desktopUserDataRoot(),
    config: File = desktopUserConfigRoot(),
    cache: File = desktopUserCacheRoot()
) {
    // The fallback cache lives inside the data root and needs no separate import.
    val roots = listOf(data, config, cache).distinct().filter { it.name != "cache" }
    for (root in roots) {
        val oldName = when (root.name) {
            "Doxa" -> "Episteme"
            ".doxa" -> ".episteme"
            else -> "episteme"
        }
        val source = File(root.parentFile, oldName)
        if (!source.isDirectory || root.exists()) continue
        val parent = root.parentFile.toPath()
        FileChannel.open(parent.resolve(".doxa-import.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { lockFile ->
            lockFile.lock().use {
                if (!root.exists()) {
                    val staging = Files.createTempDirectory(parent, ".doxa-import-").toFile()
                    try {
                        copyDesktopReaderData(source, staging, root)
                        Files.move(staging.toPath(), root.toPath(), StandardCopyOption.ATOMIC_MOVE)
                    } finally {
                        staging.deleteRecursively()
                    }
                }
            }
        }
    }
}

private fun copyDesktopReaderData(source: File, staging: File, destination: File) {
    // Import reader-owned state. Account sessions and pending cloud operations
    // belong to the original installation.
    val excluded = setOf("auth.properties", "account_profile.properties", "cloud-sync.properties",
        "cloud-book-delete-outbox.json", "installation.properties", "webview2")
    Files.walk(source.toPath()).use { entries ->
        entries.forEach { entry ->
            val relative = source.toPath().relativize(entry)
            if (relative.toString().isEmpty() || relative.first().toString() in excluded) return@forEach
            val target = staging.toPath().resolve(relative)
            if (Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
                Files.createDirectories(target)
            } else if (Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)) {
                if (relative.toString() in setOf("library.json", "library.json.bak")) {
                    val raw = entry.toFile().readText()
                    val parsed = runCatching { Json.parseToJsonElement(raw) }.getOrNull()
                    target.toFile().writeText(parsed?.let { relocateLibraryPaths(it, source, destination).toString() } ?: raw)
                } else {
                    Files.copy(entry, target)
                }
            }
        }
    }
}

private fun relocateLibraryPaths(value: JsonElement, source: File, destination: File): JsonElement = when (value) {
    is JsonObject -> JsonObject(value.mapValues { (key, item) ->
        if (key in libraryPathFields && item is JsonPrimitive && item.isString) {
            val old = item.content
            val path = runCatching { if (old.startsWith("file:")) File(java.net.URI(old)) else File(old) }.getOrNull()
            if (path != null && path.isAbsolute && path.toPath().normalize().startsWith(source.toPath())) {
                val copy = destination.resolve(path.relativeTo(source))
                JsonPrimitive(if (old.startsWith("file:")) copy.toURI().toString() else copy.path)
            } else item
        } else relocateLibraryPaths(item, source, destination)
    })
    is JsonArray -> JsonArray(value.map { relocateLibraryPaths(it, source, destination) })
    else -> value
}

private val libraryPathFields = setOf("path", "coverImagePath", "filePath", "coverPath",
    "uriString", "customFontPath", "sourceUri", "sourceFolder", "sourceFolderUri")
