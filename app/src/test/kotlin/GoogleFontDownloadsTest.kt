package io.github.fpqc.doxa

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.HttpURLConnection
import java.net.URL

class GoogleFontDownloadsTest {
    @get:Rule val cache = TemporaryFolder()

    @Test
    fun failedCatalogReadCanRetryAndThePickerSharesTheSuccessfulResult() {
        val fonts = GoogleFontDownloads()
        assertTrue(fonts.catalog { "invalid" }.isEmpty())
        val catalog = fonts.catalog { """["Buda:300","Literata"]""" }
        assertEquals(listOf("Buda:300", "Literata"), catalog)
        assertSame(catalog, fonts.catalog { error("read twice") })
    }

    @Test
    fun overlappingImportsKeepSeparateFilesAndPreserveFamilyNames() = runTest {
        val calls = mutableListOf<Response>()
        val fonts = GoogleFontDownloads { url ->
            val body = if (url.host == "fonts.googleapis.com") "src: url(https://example.org/font.TTF?v=1)"
                else "face-${calls.size}"
            Response(url, body).also(calls::add)
        }
        val catalog = fonts.catalog { """["Buda:300"]""" }
        val first = fonts.download("Buda", catalog, cache.root) { outer ->
            assertEquals("Buda.ttf", outer.name)
            val second = fonts.download("Buda", catalog, cache.root) { inner ->
                assertEquals("Buda.ttf", inner.name)
                assertEquals("face-3", inner.readText())
                "Import failed"
            }
            assertEquals("Import failed", second.errorMessage)
            assertEquals("face-1", outer.readText())
            null
        }

        assertTrue(first.isSuccess)
        assertEquals("family=Buda%3A300", calls.first().url.query)
        assertEquals(listOf(15_000, 30_000, 15_000, 30_000), calls.map { it.readTimeout })
        assertTrue(calls.all { it.disconnected })
        assertTrue(cache.root.list().orEmpty().isEmpty())
    }

    @Test
    fun rejectedCssRequestsAndUnsupportedFacesNeverReachImport() = runTest {
        for ((status, body) in listOf(404 to "", 200 to "", 200 to "url(https://example.org/font.woff2)")) {
            val calls = mutableListOf<Response>()
            val fonts = GoogleFontDownloads { url -> Response(url, body, status).also(calls::add) }
            val result = fonts.download("Test", emptyList(), cache.root) { error("unexpected import") }
            assertFalse(result.isSuccess)
            assertTrue(calls.single().disconnected)
            assertTrue(cache.root.list().orEmpty().isEmpty())
        }
    }

    private class Response(url: URL, val body: String, val status: Int = 200) : HttpURLConnection(url) {
        var disconnected = false
        override fun getResponseCode() = status
        override fun getInputStream() = body.byteInputStream()
        override fun disconnect() { disconnected = true }
        override fun usingProxy() = false
        override fun connect() = Unit
    }
}
