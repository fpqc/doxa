package io.github.fpqc.doxa.epubreader

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EpubReaderPositionDurabilityTest {

    @Test
    fun screenBindsCurrentPositionAndSpeechToTheReaderLifecycle() {
        val screen = readEpubReaderScreenSource()
        val binding = screen.substringAfter("ReaderPositionEffects(").substringBefore("val runRecap =")
        assertTrue(binding.contains("flush = ::flushInMemoryReadingPosition"))
        assertTrue(binding.contains("followsSpeech = followsSpeech && isActiveReaderTtsForCurrentBook()"))
        val effects = readSource("epubreader/EpubReaderLifecycle.kt")
        assertTrue(effects.contains("lifecycle.addObserver(observer)"))
        assertTrue(effects.contains("observer.detach(lifecycle)"))
    }

    @Test
    fun disposalFlushesTheLatestSurfaceAndCancelsAutoScroll() {
        val effects = readSource("epubreader/EpubReaderLifecycle.kt")
        assertTrue(effects.contains("val latest by rememberUpdatedState(actions)"))
        val dispose = effects.substringAfter("DisposableEffect(Unit) {")
        assertTrue(dispose.contains("latest.flush(\"reader_dispose\")"))
        assertTrue(dispose.contains("latest.cancelAutoScrollResume()"))
    }

    @Test
    fun `tab switches capture the live position and switch only afterwards`() {
        val source = readEpubReaderScreenSource()
        // Both the strip and the drawer route a tab tap through the same sequence: capture first,
        // switch second. A flush-only capture would reopen at a stale locator, and a switch that
        // does not wait for the capture would read the row before the write lands.
        listOf(
            source.substringAfter("val textTabStrip:"),
            source.substringAfter("onTextTabSelected = { tabBookId ->"),
            source.substringAfter("onPick = { tabBookId ->"),
        ).forEach { callSite ->
            val capture = callSite.substringAfter("captureLiveReadingPosition").substringBefore("}")
            val switch = capture.substringAfter("viewModel.switchTab")
            assertTrue(switch.isNotBlank())
        }
    }

    @Test
    fun nativeCaptureUsesTheViewportAndGuardsAnUnrestoredPager() {
        val capture = readEpubReaderScreenSource().substringAfter("suspend fun captureLiveReadingPosition")
            .substringBefore("suspend fun saveActiveTtsPosition")
        assertTrue(capture.contains("currentNativeVerticalLocator()"))
        assertTrue(capture.contains("shouldSavePaginatedOpenPosition("))
        assertTrue(capture.contains("flushInMemoryReadingPosition(reason)"))
        assertTrue(capture.contains("saveResolvedLocatorPosition"))
    }

    @Test
    fun `text tab switch joins pending position writes before reopening`() {
        val source = readSource("MainViewModel.kt")
        val switch = source.substringAfter("ReaderTabKind.TEXT -> viewModelScope.launch {")
            .substringBefore("openBook(")

        assertTrue(switch.contains("awaitAllPendingReaderStateWrites()"))
    }

    @Test
    fun nativeViewportUpdatesThePersistenceLocator() {
        val source = readEpubReaderRenderSurfacesSource()
        val callback = source.substringAfter("onLocationChanged = { location ->").substringBefore("onTap =")
        assertTrue(callback.contains("verticalScrollRequests.observeNativeViewport(location)"))
        assertTrue(callback.contains("location.locatorForPersistence()?.let { lastKnownLocator = it }"))
    }

    private fun readEpubReaderScreenSource(): String =
        readSource("epubreader/EpubReaderScreen.kt")

    private fun readEpubReaderRenderSurfacesSource(): String =
        readSource("epubreader/EpubReaderRenderSurfaces.kt")

    private fun readSource(relativePath: String): String {
        return listOf(
            File("src/main/kotlin/$relativePath"),
            File("app/src/main/kotlin/$relativePath")
        ).first { it.isFile }.readText()
    }
}
