package io.github.fpqc.doxa.paginatedreader

import io.github.fpqc.doxa.epub.EpubChapter
import io.github.fpqc.doxa.epub.contentFilePath
import io.github.fpqc.doxa.epub.plainTextCharacterCount
import java.util.zip.CRC32

internal fun chapterContentVersion(chapter: EpubChapter, extractionBasePath: String): Int {
    val backingFile = java.io.File(extractionBasePath, chapter.contentFilePath())
    val backingContentCrc = backingFile.crc32OrZero()
    return sharedPaginationChapterContentVersion(
        chapterPath = chapter.absPath,
        htmlFilePath = chapter.htmlFilePath,
        htmlContent = chapter.htmlContent,
        plainTextCharacterCount = chapter.plainTextCharacterCount(),
        plainTextHash = chapter.plainTextContent.hashCode(),
        backingFileLength = backingFile.takeIf { it.isFile }?.length() ?: 0L,
        backingFileCrc32 = backingContentCrc,
    )
}

internal fun java.io.File.crc32OrZero(): Long {
    if (!isFile) return 0L
    return runCatching {
        val crc = CRC32()
        inputStream().buffered().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                crc.update(buffer, 0, read)
            }
        }
        crc.value
    }.getOrDefault(0L)
}
