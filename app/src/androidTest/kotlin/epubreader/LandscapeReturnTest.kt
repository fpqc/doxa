package io.github.fpqc.doxa.epubreader

import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.FileHasher
import io.github.fpqc.doxa.MainActivity
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.pdf.shareableCacheUri
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class LandscapeReturnTest {
    @get:Rule val ui = createEmptyComposeRule()

    @Test fun returnToOpeningPage() {
        val mode = InstrumentationRegistry.getArguments().getString("landscapeSpread")
        org.junit.Assume.assumeTrue(mode in listOf("SINGLE", "TWO_PAGE"))
        checkChapterReturn(ReaderPageSpreadMode.valueOf(requireNotNull(mode)), "PAGINATED")
    }

    @Test fun verticalChapterReturn() {
        checkChapterReturn(ReaderPageSpreadMode.SINGLE, "VERTICAL_SCROLL")
    }

    private fun checkChapterReturn(spread: ReaderPageSpreadMode, renderMode: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val prefs = context.getSharedPreferences(SETTINGS_PREFS_NAME, 0)
        val saved = prefs.getString("reader_page_spread_mode", null)
        val reader = context.getSharedPreferences("reader_user_prefs", 0)
        val render = reader.getString("render_mode", null)
        val file = File.createTempFile("Return", ".epub", File(context.cacheDir, "shared_files").apply { mkdirs() })
        ZipInputStream(instrumentation.context.assets.open("epub/reader_test_book.epub")).use { input ->
            ZipOutputStream(file.outputStream()).use { out ->
                out.setComment(file.name)
                while (true) {
                    val entry = input.nextEntry ?: break
                    out.putNextEntry(ZipEntry(entry.name))
                    input.copyTo(out)
                    out.closeEntry()
                }
            }
        }
        val id = runBlocking { requireNotNull(FileHasher.calculateSha256 { file.inputStream() }) }
        try {
            savePageSpreadMode(context, spread)
            check(reader.edit().putString("render_mode", renderMode).commit())
            val intent = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                setDataAndType(shareableCacheUri(context, file), "application/epub+zip")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ActivityScenario.launch<MainActivity>(intent).use {
                val opening = ui.onAllNodesWithText("Chapter One: Stable Opening", substring = true, useUnmergedTree = true)
                fun visible() = opening.fetchSemanticsNodes().indices.any { opening[it].isDisplayed() }
                ui.waitUntil(30000) { visible() }
                Thread.sleep(1200)
                val root = ui.onNodeWithTag("ReaderContainer")
                val bounds = root.fetchSemanticsNode().boundsInRoot
                if (renderMode == "PAGINATED") check(bounds.width > bounds.height)
                else ui.onNodeWithTag("NativeVerticalReader").assertExists()
                val chapters = ui.onAllNodesWithContentDescription(context.getString(R.string.content_desc_chapters_menu))
                if (chapters.fetchSemanticsNodes().isEmpty()) root.performTouchInput { click(center) }
                ui.waitUntil(6000) { chapters.fetchSemanticsNodes().isNotEmpty() }
                chapters[0].performClick()
                ui.waitUntil(6000) { ui.onAllNodesWithText("Chapter Two").fetchSemanticsNodes().isNotEmpty() }
                ui.onAllNodesWithText("Chapter Two")[0].performClick()
                ui.waitUntil(15000) { !visible() }
                Thread.sleep(1000)
                if (chapters.fetchSemanticsNodes().isEmpty()) root.performTouchInput { click(center) }
                val back = ui.onAllNodesWithContentDescription("Return to page 1")
                ui.waitUntil(10000) { back.fetchSemanticsNodes().isNotEmpty() }
                back[0].assertIsDisplayed().performClick()
                ui.waitUntil(15000) { visible() }
            }
        } finally {
            check(reader.edit().putString("render_mode", render).commit())
            check(prefs.edit().putString("reader_page_spread_mode", saved).commit())
            runBlocking { AppDatabase.getDatabase(context).recentFileDao().deleteFilePermanently(listOf(id)) }
            file.delete()
        }
    }
}
