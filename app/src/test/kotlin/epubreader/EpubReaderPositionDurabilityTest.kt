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
    fun drawerStripAndPickerUseOneCapturePath() {
        val source = readEpubReaderScreenSource()
        assertTrue(source.contains("::captureLiveReadingPosition, viewModel::switchTab"))
        assertTrue(source.substringAfter("onTextTabSelected =").substringBefore("onTextTabClosed =")
            .contains("selectReaderTab(tabBookId)"))
        assertTrue(source.substringAfter("val textTabStrip:").substringBefore("onClose =")
            .contains("selectReaderTab(it)"))
        assertTrue(source.substringAfter("EpubNewTabSheet(").substringBefore("if (showFontSelectionSheet)")
            .contains("selectReaderTab(target)"))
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

        val converted = switch.indexOf("annotationWrites.drain()")
        val drained = switch.indexOf("readerWrites.awaitAll()")
        assertTrue(converted >= 0 && converted < drained)
        assertTrue(drained >= 0)
        assertTrue(switch.indexOf("projectedState.selectedBookId?.let { bookStore.mirrorReadingProgressToRecentFiles(it) }") > drained)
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
