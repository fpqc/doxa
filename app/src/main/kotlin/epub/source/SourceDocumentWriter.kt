package io.github.fpqc.doxa.epub.source

import io.github.fpqc.doxa.epub.SourceDocument
import io.github.fpqc.doxa.epub.SourceSpine
import java.io.BufferedWriter
import java.io.Closeable
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** A single UTF-8 file with buffered physical writes. Neither the buffer
 * size nor the legacy reader's part numbers appear in its identity. */
internal class SourceDocumentWriter(
    directory: File, bufferSize: Int = 16384
) : Closeable {
    private val target = File(directory, "doxa-source.html")
    private val staging = File.createTempFile("source-", ".partial", directory)
    private val out = BufferedWriter(staging.outputStream().writer(Charsets.UTF_8), bufferSize)
    private var started = false

    fun begin(css: String) {
        check(!started)
        started = true
        out.append("<!DOCTYPE html><html><head><style>").append(css).append("</style></head><body>")
    }

    fun append(html: CharSequence) {
        check(started)
        var start = 0
        while (start < html.length) {
            val end = start + minOf(8192, html.length - start)
            out.append(html, start, end)
            start = end
        }
    }

    fun writeBody(body: org.jsoup.nodes.Element) {
        check(started)
        body.html(out)
    }

    fun finish(title: String): SourceSpine {
        append("</body></html>")
        out.close()
        Files.move(staging.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING)
        return SourceSpine(listOf(SourceDocument(0, target.name, title)), emptyList())
    }

    override fun close() {
        try { out.close() } finally { staging.delete() }
    }
}

/** The live importer may close and reopen a paragraph to bound a part.
 * Only actual blank lines and EOF close a source paragraph. */
internal class PlainTextSource(
    private val writer: SourceDocumentWriter, css: String, private val opening: String
) {
    init { writer.begin(css) }
    private var open = false
    private var empty = true

    fun line(value: String) {
        if (value.isBlank()) {
            if (open) writer.append("</p>\n")
            open = false
            return
        }
        writer.append(if (open) "\n" else opening)
        open = true
        empty = false
        var start = 0
        for (i in value.indices) {
            val entity = when (value[i]) {
                '&' -> "&amp;"
                '<' -> "&lt;"
                '>' -> "&gt;"
                else -> continue
            }
            if (start < i) writer.append(value.subSequence(start, i))
            writer.append(entity)
            start = i + 1
        }
        if (start < value.length) writer.append(value.subSequence(start, value.length))
    }

    fun finish(title: String): SourceSpine {
        if (empty) line("(Empty File)")
        line("")
        return writer.finish(title)
    }
}
