package io.github.fpqc.doxa.epubreader

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Structural guard. There must be no switch read, subscription or new viewport on the vertical path. */
class VerticalRenderIsolationTest {
    @Test fun verticalBranchDoesNotDependOnTheExperiment() {
        val sources = File("src/main/kotlin")
        val host = sources.resolve("epubreader/EpubReaderRenderSurfaces.kt").readText()
        val vertical = host.substringAfter("RenderMode.VERTICAL_SCROLL -> {")
            .substringBefore("RenderMode.PAGINATED -> {")
        assertTrue("NativeVerticalReaderScreen(" in vertical)
        val screen = sources.resolve("paginatedreader/NativeVerticalReaderScreen.kt").readText()
        for (name in listOf("ReaderExperiments", "composeContent", "ResidentViewport",
            "io.github.fpqc.composecontent", "EpubOverviewPager(")) {
            assertFalse(name, name in vertical || name in screen)
        }
    }
}
