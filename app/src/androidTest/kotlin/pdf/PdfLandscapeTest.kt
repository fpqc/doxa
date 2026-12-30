package io.github.fpqc.doxa.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.MainViewModel
import io.github.fpqc.doxa.shared.MobileStartupBehavior
import io.github.fpqc.doxa.shared.reader.ReaderPageSpreadMode
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
class PdfLandscapeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun spread() = exercise(DisplayMode.PAGINATION, ReaderPageSpreadMode.AUTO)
    @Test fun single() = exercise(DisplayMode.PAGINATION, ReaderPageSpreadMode.SINGLE)
    @Test fun scroll() = exercise(DisplayMode.VERTICAL_SCROLL, ReaderPageSpreadMode.AUTO)

    private fun exercise(mode: DisplayMode, spread: ReaderPageSpreadMode) {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = ctx.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)
        val before = prefs.all
        val userPrefs = ctx.getSharedPreferences("reader_user_prefs", Context.MODE_PRIVATE)
        val startup = userPrefs.getString("startup_behavior", null)
        val file = File.createTempFile("zoom-test", ".pdf", ctx.cacheDir)
        val show = mutableStateOf(true)
        try {
            val pdf = PdfDocument()
            try {
                for (index in 1..4) {
                    val page = pdf.startPage(PdfDocument.PageInfo.Builder(400, 460, index).create())
                    page.canvas.drawColor(android.graphics.Color.WHITE)
                    val ink = Paint().apply { color = android.graphics.Color.BLACK }
                    for (x in 20..380 step 40) for (y in 30..430 step 40) {
                        page.canvas.drawRect(x-5f, y-5f, x+5f, y+5f, ink)
                    }
                    pdf.finishPage(page)
                }
                file.outputStream().use { pdf.writeTo(it) }
            } finally { pdf.close() }
            // A restored PDF takes precedence over the URI supplied to the standalone viewer.
            // Keep the saved session intact, but stop it replacing the grid during this test.
            userPrefs.edit().putString("startup_behavior", MobileStartupBehavior.HOME.persistedValue).commit()
            savePdfThemeId(ctx, "oled")
            saveDisplayMode(ctx, mode)
            savePdfPageSpreadMode(ctx, spread)
            savePdfFirstPageStandaloneInSpread(ctx, false)
            val uri = Uri.fromFile(file)
            compose.setContent {
                if (show.value) MaterialTheme(colorScheme = darkColorScheme()) {
                    PdfViewerScreen(uri, 0, null, false, {}, { _, _, _, _, _ -> }, {}, viewModel<MainViewModel>())
                }
            }
            val root = compose.onRoot()
            fun capture(stage: String): Bitmap {
                val bmp = root.captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
                if (InstrumentationRegistry.getArguments().getString("inspect") == "true") {
                    File(ctx.cacheDir, "grid-${mode}-${spread}-$stage.png").outputStream().use {
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
                    }
                }
                return bmp
            }
            // Sample the grid away from system UI, zoom labels and page numbers.
            fun inkWidth(bmp: Bitmap, end: Int = bmp.width, requireGrid: Boolean = false): Int {
                val row = IntArray(end)
                var widest = 0
                for (y in bmp.height / 4 until bmp.height * 3 / 4 step 5) {
                    bmp.getPixels(row, 0, end, 0, y, end, 1)
                    var run = 0
                    var marks = 0
                    var rowMin = Int.MAX_VALUE
                    var rowMax = 0
                    for (pixel in row) {
                        if (android.graphics.Color.red(pixel) > 105) {
                            run++
                        } else {
                            if (run > 0) rowMin = minOf(rowMin, run)
                            run = 0
                        }
                        if (run == 1) marks++
                        rowMax = maxOf(rowMax, run)
                    }
                    // A fitted sheet has ten equal squares per row, a spread has twenty.
                    // Allow edge antialiasing, but never measure ordinary text as the grid.
                    if (requireGrid && (run != 0 || (marks != 10 && marks != 20) || rowMax - rowMin > 2)) continue
                    if (marks >= 3 || end < bmp.width) widest = maxOf(widest, rowMax)
                }
                return widest
            }
            fun checkBackground(bmp: Bitmap) {
                // A margin may contain ink after zoom. It must still contain black paper.
                val landscape = bmp.width > bmp.height
                val samples = (25..75).map {
                    if (landscape) bmp.getPixel(bmp.width / 20, bmp.height * it / 100)
                    else bmp.getPixel(bmp.width * it / 100, bmp.height / 8)
                }
                assertTrue("OLED margin is not black", android.graphics.Color.BLACK in samples)
            }
            lateinit var base: Bitmap
            var originalWidth = 0
            compose.waitUntil(10_000) {
                base = capture("base")
                originalWidth = inkWidth(base, requireGrid = true)
                // A square is 1/40 of a sheet's width, at least ~1/80 for two sheets.
                val shortEdge = minOf(base.width, base.height)
                originalWidth in (shortEdge / 100)..(shortEdge / 20)
            }
            checkBackground(base)
            root.performTouchInput { doubleClick(Offset(width * .34f, height * .47f)) }
            compose.waitUntil(5_000) { inkWidth(capture("zoom")) > originalWidth * 1.7 }
            val zoom = capture("zoom")
            checkBackground(zoom)
            if (spread == ReaderPageSpreadMode.SINGLE && zoom.width > zoom.height * 1.9) {
                assertTrue("Zoom clipped to fitted sheet", inkWidth(zoom, zoom.width / 4) > originalWidth)
            }
        } finally {
            show.value = false
            userPrefs.edit().putString("startup_behavior", startup).commit()
            compose.waitForIdle()
            file.delete()
            val edit = prefs.edit()
            for (k in listOf(DISPLAY_MODE_KEY, PDF_PAGE_SPREAD_MODE_KEY, PDF_FIRST_PAGE_STANDALONE_IN_SPREAD_KEY, "pdf_reader_theme")) {
                when (val v = before[k]) {
                    is Boolean -> edit.putBoolean(k, v)
                    is String -> edit.putString(k, v)
                    else -> edit.remove(k)
                }
            }
            edit.commit()
        }
    }
}
