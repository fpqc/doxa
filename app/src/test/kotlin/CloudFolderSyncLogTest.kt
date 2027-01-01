package io.github.fpqc.doxa

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CloudFolderSyncLogTest {
    @Test
    fun safeIdIsTheLowercaseSha256HexOfTheTrimmedValue() {
        assertEquals("ba7816bf8f01", cloudFolderSafeId("  abc  "))

        assertEquals(
            "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
            cloudFolderSafeId("hello", length = 64),
        )
    }

    @Test
    fun operationIdIsTheCorrelationIdWithOperationPrefix() {
        val correlation = cloudFolderSyncCorrelationId("reader-close", "book-1", "content://books/1")

        assertEquals(
            "op_$correlation",
            cloudFolderOperationId("reader-close", "book-1", "content://books/1"),
        )
    }

    /**
     * Regression pin: the OOM's failing allocation was the `StringBuilder`
     * `String.format("%02x", byte)` created per digest byte. The per-byte
     * formatter idiom is still widespread elsewhere in the tree, so this file
     * must not drift back to it.
     */
    @Test
    fun digestHexUsesTheAllocationLightEncoder() {
        val source = sourceFile("CloudFolderSyncLog.kt").readText()

        assertFalse(
            "cloud folder log helpers must not hex-format per byte via String.format",
            source.contains("%02x"),
        )
    }

    private fun sourceFile(relativePath: String): File {
        val candidates = listOf(
            File("src/main/kotlin/$relativePath"),
            File("app/src/main/kotlin/$relativePath"),
        )
        return candidates.firstOrNull(File::isFile)
            ?: error("Unable to locate $relativePath from ${File(".").absolutePath}")
    }
}
