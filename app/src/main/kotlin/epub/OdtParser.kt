package io.github.fpqc.doxa.epub

import io.github.fpqc.doxa.epub.source.SourceDocumentWriter
import android.content.Context
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import timber.log.Timber
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream
import io.github.fpqc.doxa.shared.parseSharedDocumentXmlMetadata
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

class OdtParser(private val context: Context) {

    suspend fun createOdtBook(
        inputStream: InputStream,
        bookId: String,
        originalBookNameHint: String,
        isFlat: Boolean,
        parseContent: Boolean = true,
        extractionDirOverride: File? = null
    ): EpubBook = inputStream.use {
        withContext(Dispatchers.IO) {
            val extractionDir = extractionDirOverride?.let(ImportedFileCache::prepareDirectory)
                ?: if (parseContent) {
                    ImportedFileCache.prepareActiveBookDir(context, bookId)
                } else {
                    ImportedFileCache.createTemporaryBookDir(context, bookId, "metadata")
                }
            val reader = OdtXmlReader(extractionDir, isFlat, originalBookNameHint.substringBeforeLast("."))
            val archive = if (isFlat) null else unpack(inputStream, extractionDir, parseContent, reader)
            val writer = if (parseContent) SourceDocumentWriter(extractionDir) else null
            writer.use { source ->
                val output = source?.let { OdtChapters(bookId, extractionDir, it) }
                reader.read(archive?.inputStream() ?: inputStream, output)
                currentCoroutineContext().ensureActive()
                output?.flush()
                val chapters = output?.chapters.orEmpty()
                if (parseContent && chapters.isEmpty()) throw Exception("No valid content found in ODT file.")
                val finalCoverBitmap = reader.coverBytes?.let {
                    try {
                        BitmapFactory.decodeByteArray(it, 0, it.size)
                    } catch (e: Exception) {
                        Timber.e(e, "Failed to decode thumbnail bitmap")
                        null
                    }
                }
                currentCoroutineContext().ensureActive()
                EpubBook(
                    fileName = originalBookNameHint,
                    title = reader.title,
                    author = reader.author,
                    language = "en",
                    coverImage = finalCoverBitmap,
                    chapters = chapters,
                    sourceSpine = source?.finish(reader.title),
                    chaptersForPagination = chapters,
                    images = emptyList(),
                    pageList = emptyList(),
                    extractionBasePath = extractionDir.absolutePath,
                    css = emptyMap()
                )
            }
        }
    }

    private suspend fun unpack(
        inputStream: InputStream,
        extractionDir: File,
        parseContent: Boolean,
        reader: OdtXmlReader,
    ): ByteArray {
        val importContext = currentCoroutineContext()
        var contentXmlBytes: ByteArray? = null
        var stylesXmlBytes: ByteArray? = null
        val ignoredFiles = setOf("settings.xml", "META-INF/manifest.xml")

        ZipInputStream(inputStream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                importContext.ensureActive()
                if (!entry.isDirectory) {
                    when (entry.name) {
                        "meta.xml" -> {
                            val meta = parseSharedDocumentXmlMetadata(zis.readBytes().decodeToString())
                            reader.title = meta.title ?: reader.title
                            reader.author = meta.author ?: reader.author
                        }
                        "content.xml" -> contentXmlBytes = zis.readBytes()
                        "styles.xml" -> if (parseContent) stylesXmlBytes = zis.readBytes()
                        "Thumbnails/thumbnail.png" -> reader.coverBytes = zis.readBytes()
                        else -> {
                            if (parseContent && entry.name !in ignoredFiles) {
                                val extractedFile = safeFileInRoot(extractionDir, entry.name)
                                if (extractedFile != null) {
                                    extractedFile.parentFile?.mkdirs()
                                    extractedFile.outputStream().use { out -> zis.copyTo(out) }
                                } else {
                                    Timber.w("Skipping unsafe ODT entry outside extraction root: ${entry.name}")
                                }
                            }
                        }
                    }
                }
                entry = zis.nextEntry
            }
        }

        stylesXmlBytes?.let { reader.readStyles(it.inputStream()) }
        return contentXmlBytes ?: throw Exception("content.xml not found in ODT archive.")
    }
}

internal class OdtChapters(
    private val bookId: String,
    private val extractionDir: File,
    private val source: SourceDocumentWriter,
) {
    val chapters = mutableListOf<EpubChapter>()
    val html = StringBuilder()
    init { source.begin(cssStyle) }

    fun flush() {
        if (html.isEmpty()) return
        source.append(html)
        val chapterCount = chapters.size + 1
        val chapterTitle = "Part $chapterCount"
        val fileName = "chapter_$chapterCount.html"
        val file = File(extractionDir, fileName)

        val fullHtml = """
            <!DOCTYPE html>
            <html>
            <head>
                <meta charset="utf-8">
                <title>${chapterTitle}</title>
                <style>${cssStyle}</style>
            </head>
            <body>
            $html
            </body>
            </html>
        """.trimIndent()

        file.writeText(fullHtml)
        val plainText = Jsoup.parse(fullHtml).text()

        chapters.add(
            EpubChapter(
                chapterId = "${bookId}_${chapterCount}",
                absPath = fileName,
                title = chapterTitle,
                htmlFilePath = fileName,
                plainTextContent = plainText,
                htmlContent = "",
                depth = 0,
                isInToc = true
            )
        )
        html.clear()
    }
}

private val cssStyle = """
    body { font-family: sans-serif; line-height: 1.6; padding: 1em; max-width: 800px; margin: 0 auto; }
    p { margin-bottom: 1em; text-align: justify; }
    h1, h2, h3, h4, h5, h6 { text-align: center; margin-top: 1.5em; margin-bottom: 1em; }
    ul, ol { margin-bottom: 1em; padding-left: 2em; }
    img { max-width: 100%; height: auto; display: block; margin: 1em auto; }
    table { border-collapse: collapse; width: 100%; margin-bottom: 1em; }
    th, td { border: 1px solid #ccc; padding: 8px; text-align: left; }
    .footnote { font-size: 0.85em; background-color: #f9f9f9; padding: 0 4px; border: 1px solid #ddd; border-radius: 3px; }
""".trimIndent()
