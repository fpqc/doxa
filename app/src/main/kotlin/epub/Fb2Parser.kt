package io.github.fpqc.doxa.epub

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import timber.log.Timber
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

class Fb2Parser(private val context: Context) {

    suspend fun createFb2Book(
        inputStream: InputStream,
        bookId: String,
        originalBookNameHint: String,
        parseContent: Boolean = true,
        extractionDirOverride: File? = null
    ): EpubBook = withContext(Dispatchers.IO) {
        val extractionDir = extractionDirOverride?.let(ImportedFileCache::prepareDirectory)
            ?: if (parseContent) {
                ImportedFileCache.prepareActiveBookDir(context, bookId)
            } else {
                ImportedFileCache.createTemporaryBookDir(context, bookId, "metadata")
            }

        val zip = if (originalBookNameHint.endsWith(".zip", ignoreCase = true)) ZipInputStream(inputStream) else null
        val stream = zip ?: inputStream
        try {
            if (zip != null) {
                while (true) {
                    val entry = zip.nextEntry ?: throw Exception("No .fb2 file found inside the ZIP archive.")
                    if (!entry.isDirectory && entry.name.endsWith(".fb2", ignoreCase = true)) break
                }
            }
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(stream, null)

            val images = Fb2Images(extractionDir, parseContent)
            val writer = if (parseContent) Fb2Chapters(extractionDir, bookId) else null
            val metadata = readBook(parser, images, writer)
            val chapters = writer?.chapters.orEmpty()
            if (parseContent && chapters.isEmpty()) throw Exception("No valid content found in FB2 file.")

            return@withContext EpubBook(
                fileName = originalBookNameHint,
                title = metadata.title.ifBlank { originalBookNameHint.substringBeforeLast(".") },
                author = metadata.authors.joinToString(", ").ifBlank { "Unknown" },
                language = "en",
                coverImage = images.coverBitmap(),
                chapters = chapters,
                chaptersForPagination = chapters,
                sourceSpine = chapters.structuralSpine(),
                images = images.files,
                pageList = emptyList(),
                tableOfContents = emptyList(),
                extractionBasePath = extractionDir.absolutePath,
                css = emptyMap()
            )
        } finally {
            try {
                stream.close()
            } catch (e: Exception) {
                Timber.e(e, "Error closing FB2 stream")
            }
        }
    }

    private class Metadata {
        var title = ""
        val authors = mutableListOf<String>()
    }

    private suspend fun readBook(parser: XmlPullParser, images: Fb2Images, writer: Fb2Chapters?): Metadata {
        val metadata = Metadata()
        var inBody = false
        var titleInfo = false
        var inCover = false
        var author: MutableList<String>? = null
        val context = currentCoroutineContext()
        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            context.ensureActive()
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    val name = parser.name.lowercase()
                    when {
                        name == "binary" -> images.read(parser)
                        name == "body" -> inBody = true
                        inBody -> writer?.open(name, parser)
                        name == "title-info" -> titleInfo = true
                        titleInfo -> when (name) {
                            "book-title" -> metadata.title = parser.nextText().trim()
                            "author" -> author = mutableListOf()
                            "first-name", "last-name", "middle-name" -> {
                                val part = parser.nextText().trim()
                                if (part.isNotBlank()) author?.add(part)
                            }
                            "coverpage" -> inCover = true
                            "image" -> if (inCover) images.coverId = parser.fb2Href()?.removePrefix("#")
                        }
                    }
                }
                XmlPullParser.TEXT -> if (inBody) writer?.text(parser.text)
                XmlPullParser.END_TAG -> {
                    val name = parser.name.lowercase()
                    when {
                        name == "body" -> {
                            writer?.flush()
                            inBody = false
                        }
                        inBody -> writer?.close(name)
                        name == "title-info" -> titleInfo = false
                        name == "coverpage" -> inCover = false
                        name == "author" -> {
                            author?.joinToString(" ")?.takeIf { it.isNotBlank() }?.let(metadata.authors::add)
                            author = null
                        }
                    }
                }
            }
            parser.next()
        }
        return metadata
    }
}

internal fun XmlPullParser.fb2Href(): String? =
    getAttributeValue(null, "l:href")
        ?: getAttributeValue(null, "xlink:href")
        ?: getAttributeValue("http://www.w3.org/1999/xlink", "href")
        ?: getAttributeValue(null, "href")

private class Fb2Images(private val directory: File, private val parseContent: Boolean) {
    val files = mutableListOf<EpubImage>()
    var coverId: String? = null
    private var coverBytes: ByteArray? = null

    fun read(parser: XmlPullParser) {
        val id = parser.getAttributeValue(null, "id") ?: return
        val isCover = id == coverId || (coverId == null && id.contains("cover", ignoreCase = true))
        if (!parseContent && !isCover) return
        val data = parser.nextText()
        try {
            val bytes = Base64.decode(data, Base64.DEFAULT)
            if (isCover) {
                coverBytes = bytes
                coverId = id
            }
            val name = fb2ResourceFileName(id) ?: return
            if (parseContent) {
                val target = safeFileInRoot(directory, name) ?: return
                target.writeBytes(bytes)
            }
            files.add(EpubImage(absPath = name))
        } catch (e: Exception) {
            Timber.e(e, "Failed to decode binary image $id")
        }
    }

    fun coverBitmap() = coverBytes?.let {
        try {
            BitmapFactory.decodeByteArray(it, 0, it.size)
        } catch (e: Exception) {
            Timber.e(e, "Failed to decode cover bitmap for FB2")
            null
        }
    }
}

internal fun fb2ResourceFileName(id: String): String? {
    val rawName = id.substringAfterLast('/').substringAfterLast('\\').trim()
    if (rawName.isBlank() || rawName == "." || rawName == "..") return null

    val extension = rawName.substringAfterLast('.', missingDelimiterValue = "")
        .takeIf { it.isNotBlank() && it.length <= 12 }
        ?.replace(Regex("[^A-Za-z0-9]"), "")
        .orEmpty()
    val baseName = rawName.substringBeforeLast('.', rawName)
        .replace(Regex("[^A-Za-z0-9._-]+"), "_")
        .trim('.', '_', '-')
        .ifBlank { "image" }
        .take(48)
    val suffix = sha256Hex(id).take(12)
    return if (extension.isBlank()) {
        "${baseName}_$suffix"
    } else {
        "${baseName}_$suffix.$extension"
    }
}

private fun sha256Hex(value: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}
