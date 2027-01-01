package io.github.fpqc.doxa.epubreader

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EpubReaderPositionDurabilityTest {

    @Test
    fun screenBindsCurrentPositionAndSpeechToTheReaderLifecycle() {
        val screen = readEpubReaderScreenSource()
        val binding = screen.substringAfter("ReaderPositionEffects(").substringBefore("LaunchedEffect(currentChapterIndex, bookReplacementSignature)")
        assertTrue(binding.contains("flush = pages::flush"))
        assertTrue(binding.contains("followsSpeech = speechSurface.followingCurrentBook"))
        val speech = readSource("epubreader/EpubSpeechSurface.kt")
        assertTrue(speech.contains("followingCurrentBook get() = speechFollow.follows && ownsPlayback"))
        assertTrue(speech.contains("ownsPlayback get() = ttsState.isReaderSpeechFor(speechSession.bookId, title)"))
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
        val tabs = readSource("epubreader/EpubReaderTabs.kt")
        assertTrue(tabs.contains("::capture, viewModel::switchTab"))
        assertTrue(source.substringAfter("onTextTabSelected =").substringBefore("onTextTabClosed =")
            .contains("tabs.select(tabBookId)"))
        assertTrue(source.substringAfter("val textTabStrip:").substringBefore("val navigationLayers")
            .contains("tabs.Strip()"))
        assertTrue(tabs.contains("onSelect = { select(it) }"))
        assertTrue(source.substringAfter("sheets.Present(").contains("tabs = tabs"))
        val picker = readSource("epubreader/EpubReaderSheets.kt").substringAfter("EpubNewTabSheet(")
            .substringBefore("request(EpubSheet.Font)")
        assertTrue(picker.contains("tabs.select(target)"))
        assertTrue(picker.contains("newTabSheetState.hide()"))
    }

    @Test
    fun tabSwitchDrainsAnnotationsBeforeTakingThePositionAndExitUsesTheSameTracker() {
        val screen = readEpubReaderScreenSource()
        val capture = readSource("epubreader/EpubReaderTabs.kt").substringAfter("private suspend fun capture(").substringBefore("fun Strip")
        assertTrue(capture.substringAfter("annotations.capture()", "")
            .substringAfter("viewModel.annotationWrites.drain()", "").contains("pages.capture(reason)"))
        assertTrue(screen.contains("readerExit.request(scope, onNavigateBack) { pages.saveForExit(pageWaitState) }"))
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
        assertTrue(callback.contains("location.viewportAnchor()?.let { lastKnownLocator = it }"))
    }

    private fun readEpubReaderScreenSource(): String =
        readSource("epubreader/EpubReaderScreen.kt") + readSource("epubreader/EpubReaderFrame.kt")

    private fun readVerticalSurfaceSource(): String =
        readSource("epubreader/EpubVerticalSurface.kt")

    private fun readSource(relativePath: String): String {
        return listOf(
            File("src/main/kotlin/$relativePath"),
            File("app/src/main/kotlin/$relativePath")
        ).first { it.isFile }.readText()
    }
}
