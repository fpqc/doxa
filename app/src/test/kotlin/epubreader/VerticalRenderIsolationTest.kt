package io.github.fpqc.doxa.epubreader

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Structural guard. There must be no switch read, subscription or new viewport on the vertical path. */
class VerticalRenderIsolationTest {
    @Test fun verticalBranchDoesNotDependOnTheExperiment() {
        val sources = listOf(File("src/main/kotlin"), File("app/src/main/kotlin")).first { it.isDirectory }
        val host = sources.resolve("epubreader/EpubReaderRenderSurfaces.kt").readText()
        assertTrue("RenderMode.VERTICAL_SCROLL -> EpubVerticalSurface(" in host)
        assertTrue("RenderMode.PAGINATED -> EpubPaginatedSurface(" in host)
        val vertical = sources.resolve("epubreader/EpubVerticalSurface.kt").readText()
        val pages = sources.resolve("epubreader/EpubPaginatedSurface.kt").readText()
        assertTrue("PaginatedReaderScreen(" in pages)
        assertFalse("NativeVerticalReaderScreen(" in pages)
        assertFalse("PaginatedReaderScreen(" in vertical)
        assertFalse("rememberPageTurnHint(" in vertical)
        assertTrue("NativeVerticalReaderScreen(" in vertical)
        val screen = sources.resolve("paginatedreader/NativeVerticalReaderScreen.kt").readText()
        for (name in listOf("ReaderExperiments", "composeContent", "ResidentViewport",
            "io.github.fpqc.composecontent", "EpubOverviewPager(")) {
            assertFalse(name, name in host || name in vertical || name in screen)
        }
    }

    @Test fun verticalPaginationFollowsTextMeasurementAndIgnoresPageCacheTraffic() {
        val root = listOf(File("src/main/kotlin"), File("app/src/main/kotlin")).first { it.isDirectory }
        val screen = root.resolve("paginatedreader/NativeVerticalReaderScreen.kt").readText()
        val keys = screen.substringAfter("val (paginator, opening) = remember(").substringBefore(") {")
        for (key in listOf("LocalFontFamilyResolver.current", "LocalLayoutDirection.current", "density",
            "textConstraints", "layoutTextStyle", "typography", "bookReplacementSignature")) {
            assertTrue(key, key in keys)
        }
        assertFalse("paginator.generation" in screen)
        assertFalse("snapshotFlow { paginator.totalPageCount }" in screen)
        assertTrue("snapshotFlow { paginator.isLoading }.filter { !it }.first()" in screen)
    }
}
