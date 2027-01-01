package io.github.fpqc.doxa.epubreader

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EpubReaderPositionDurabilityTest {

    @Test
    fun screenBindsCurrentPositionAndSpeechToTheReaderLifecycle() {
        val screen = readEpubReaderScreenSource()
        val binding = screen.substringAfter("ReaderPositionEffects(").substringBefore("LaunchedEffect(currentChapterIndex, bookReplacementSignature)")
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
        assertTrue(source.substringAfter("sheets.Present(").contains("selectReaderTab = ::selectReaderTab"))
        val picker = readSource("epubreader/EpubReaderSheets.kt").substringAfter("EpubNewTabSheet(")
            .substringBefore("request(EpubSheet.Font)")
        assertTrue(picker.contains("selectReaderTab(target)"))
        assertTrue(picker.contains("newTabSheetState.hide()"))
    }

    @Test
    fun nativeCaptureUsesTheViewportAndGuardsAnUnrestoredPager() {
        val capture = readEpubReaderScreenSource().substringAfter("suspend fun captureLiveReadingPosition")
            .substringBefore("suspend fun saveActiveTtsPosition")
        assertTrue(capture.contains("currentNativeVerticalLocator()"))
        assertTrue(capture.contains("if (!pages.saveCurrent()) flushInMemoryReadingPosition(reason)"))
        val save = readSource("epubreader/EpubPageTracking.kt").substringAfter("fun saveCurrent()")
        assertTrue(save.substringBefore("position.savePage(").contains("shouldSavePaginatedOpenPosition("))
        assertTrue(capture.contains("flushInMemoryReadingPosition(reason)"))
        assertTrue(capture.contains("saveResolvedLocatorPosition"))
    }

    @Test
    fun `text tab switch joins pending position writes before reopening`() {
        val source = readSource("MainViewModel.kt")
        val switch = source.substringAfter("fun switchTab(bookId: String)", "")
            .substringBefore("private fun switchFixedLayoutTab(")
            .substringAfter("ReaderTabKind.TEXT ->", "")
        val ordered = listOf(
            "pendingOpens.begin(textTab = bookId)",
            "annotationWrites.drain()",
            "readerWrites.awaitAll()",
            "bookStore.mirrorReadingProgressToRecentFiles(outgoing)",
            "if (!lookup.finishLookup()) return@launch",
            "openBook(",
        )
        var previous = -1
        for (step in ordered) {
            val position = switch.indexOf(step)
            assertTrue("Missing or out-of-order text tab step: $step", position > previous)
            previous = position
        }
    }

    @Test
    fun nativeViewportUpdatesThePersistenceLocator() {
        val source = readVerticalSurfaceSource()
        val callback = source.substringAfter("onLocationChanged = { location ->").substringBefore("onTap =")
        assertTrue(callback.contains("verticalScrollRequests.observeNativeViewport(location)"))
        assertTrue(callback.contains("location.locatorForPersistence()?.let { lastKnownLocator = it }"))
    }

    private fun readEpubReaderScreenSource(): String =
        readSource("epubreader/EpubReaderScreen.kt")

    private fun readVerticalSurfaceSource(): String =
        readSource("epubreader/EpubVerticalSurface.kt")

    private fun readSource(relativePath: String): String {
        return listOf(
            File("src/main/kotlin/$relativePath"),
            File("app/src/main/kotlin/$relativePath")
        ).first { it.isFile }.readText()
    }
}
