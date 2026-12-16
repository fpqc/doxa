package com.aryan.reader.epubreader

import android.webkit.WebView
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Test

class EpubWebReleaseTest {
    @Test
    fun releasesSelectionBridgeAndDestroysWithoutNavigating() {
        val view = mockk<WebView>(relaxed = true)
        val calls = mutableListOf<String>()
        view.releaseReaderResources({ calls += "menu" }, { calls += "detach" })

        assertEquals(listOf("menu", "detach"), calls)
        verify(exactly = 1) { view.removeJavascriptInterface("ReaderSelectionBridge") }
        verify(exactly = 1) { view.destroy() }
        verify(exactly = 0) { view.loadDataWithBaseURL(any(), any(), any(), any(), any()) }
    }

    @Test
    fun exceptionsDoNotStrandHostOrPreventDestruction() {
        val view = mockk<WebView>(relaxed = true)
        every { view.stopLoading() } throws IllegalStateException()
        every { view.removeJavascriptInterface("ContentBridge") } throws IllegalStateException()
        var detached = false
        view.releaseReaderResources({ error("menu") }, { detached = true; error("host") })

        assertEquals(true, detached)
        verify(exactly = 1) { view.removeJavascriptInterface("ReaderSelectionBridge") }
        verify(exactly = 1) { view.destroy() }
    }
}
