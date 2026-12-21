package io.github.fpqc.doxa.cloudlibrary

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.security.MessageDigest

class TarReaderTest {
    @get:Rule val temp = TemporaryFolder()
    private val content = "a verified book".encodeToByteArray()
    private val book = RemoteBook(MessageDigest.getInstance("SHA-256").digest(content).hexDigest(),
        "book.epub", null, null, "EPUB", content.size.toLong())

    private fun member(
        path: String = book.objectPath(), kind: Char = '0', size: Long = book.size,
    ): ByteArray {
        val header = ByteArray(512)
        path.encodeToByteArray().copyInto(header)
        size.toString(8).encodeToByteArray().copyInto(header, 124)
        header[156] = kind.code.toByte()
        "ustar\u000000".encodeToByteArray().copyInto(header, 257)
        header.fill(32, 148, 156)
        header.sumOf { it.toInt() }.toString(8).encodeToByteArray().copyInto(header, 148)
        return header + content.copyOf(512)
    }

    @Test fun orderedFilesAreVerifiedAndExtraMembersFail() {
        val reader = TarReader((member() + member() + ByteArray(1024)).inputStream())
        val file = temp.newFile()
        reader.download(book, file) {}
        assertArrayEquals(content, file.readBytes())
        assertThrows(LibraryConflict::class.java) { reader.finish() }
        val valid = TarReader((member() + ByteArray(1024)).inputStream())
        valid.download(book, file) {}
        valid.finish()
    }

    @Test fun unsafeMembersNeverReplaceLocalFiles() {
        val file = temp.newFile().apply { writeText("keep") }
        for (bad in listOf(
            member("../book"), member("other"), member(kind = '1'), member(kind = '2'),
            member(kind = 'x'), member(size = 9), member().apply { this[120] = 1 },
            member().apply { this[512] = 1 }, member().apply { this[1000] = 1 },
            member().copyOf(514), member().copyOf(900),
        )) {
            assertThrows(IOException::class.java) { TarReader(bad.inputStream()).download(book, file) {} }
            assertEquals("keep", file.readText())
            assertEquals(1, temp.root.listFiles()!!.size)
        }
    }
}
