package io.github.fpqc.doxa.epubreader

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.FileHasher
import io.github.fpqc.doxa.MainActivity
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.pdf.copyAssetToShareableCache
import io.github.fpqc.doxa.pdf.shareableCacheUri
import io.github.fpqc.doxa.shared.EpubAnnotationSerializer
import io.github.fpqc.doxa.shared.HighlightColor
import io.github.fpqc.doxa.shared.ReaderLocator
import io.github.fpqc.doxa.shared.UserHighlight
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * A legacy DOM locator and a chapter-relative range at zero must relocate to the original words.
 * Include the paragraph number in the quote because the rest repeats in eight paragraphs.
 */
@RunWith(AndroidJUnit4::class)
class EpubHighlightRepairInstrumentedTest {

    @get:Rule
    val composeTestRule = createEmptyComposeRule()

    private val fixtureAssetName = "epub/reader_test_book.epub"
    private val sanitizedTitle = "ReaderAndroidUITestBook"
    private val targetContext: Context = ApplicationProvider.getApplicationContext()
    private val instrumentationContext: Context = InstrumentationRegistry.getInstrumentation().context
    private var scenario: ActivityScenario<MainActivity>? = null
    private var currentEpubFile: File? = null
    private var bookId: String = ""

    private val quote = "01 keeps the document tall enough for scroll and pagination tests"
    private val legacyId = "legacy_broken_offsets"

    @Before
    fun setup() {
        listOf("epub_reader_settings", "epub_reader_bookmarks", "reader_prefs").forEach { name ->
            targetContext.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        targetContext.getSharedPreferences("reader_user_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("render_mode", "PAGINATED")
            .commit()
        this.bookId = requireNotNull(
            runBlocking {
                FileHasher.calculateSha256 { instrumentationContext.assets.open(fixtureAssetName) }
            }
        )
        runBlocking {
            AppDatabase.getDatabase(targetContext).recentFileDao()
                .deleteFilePermanently(listOf(this@EpubHighlightRepairInstrumentedTest.bookId))
        }
        seedLegacyHighlight()
    }

    @After
    fun tearDown() {
        scenario?.close()
        currentEpubFile?.takeIf { it.exists() }?.delete()
    }

    @Test
    fun legacyHighlightIsRepairedAndWrittenBack() {
        val seeded = seededHighlight()
        assertThat(seeded).isNotNull()
        // Precondition, so the test cannot pass by doing nothing: the seed really is unplaceable.
        assertThat(seeded!!.locator.blockIndex).isNull()

        scenario = ActivityScenario.launch<MainActivity>(createEpubViewIntent())
        composeTestRule.waitUntil(timeoutMillis = 60_000) {
            composeTestRule.onAllNodesWithTag("ReaderContainer").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.assertRepairedFixtureHighlight(requireNotNull(currentEpubFile), legacyId, quote) {
            persistedHighlight()
        }
    }

    private fun persistedHighlight(): UserHighlight? = runBlocking {
        AppDatabase.getDatabase(targetContext)
            .recentFileDao()
            .getFileByBookId(bookId)
            ?.highlights
    }?.let { EpubAnnotationSerializer.parseHighlightsJson(it) }
        ?.firstOrNull { it.id == legacyId }

    private fun seededHighlight(): UserHighlight? = EpubAnnotationSerializer
        .parseHighlightsJson(
            targetContext.getSharedPreferences("epub_reader_settings", Context.MODE_PRIVATE)
                .getString("highlights_data_$sanitizedTitle", "[]")
        )
        .firstOrNull { it.id == legacyId }

    private fun seedLegacyHighlight() {
        val highlight = UserHighlight(
            id = legacyId,
            cfi = "0:2:1:5:3",
            text = quote,
            color = HighlightColor.YELLOW,
            chapterIndex = 0,
            locator = ReaderLocator(
                chapterIndex = 0,
                startOffset = 0,
                endOffset = quote.length,
                textQuote = quote,
                cfi = "0:2:1:5:3"
            )
        )
        targetContext.getSharedPreferences("epub_reader_settings", Context.MODE_PRIVATE)
            .edit()
            .putString(
                "highlights_data_$sanitizedTitle",
                EpubAnnotationSerializer.highlightsToJson(listOf(highlight))
            )
            .commit()
    }

    private fun createEpubViewIntent(): Intent =
        Intent(targetContext, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            setDataAndType(copyAssetToCache(), "application/epub+zip")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

    private fun copyAssetToCache(): Uri {
        val file = copyAssetToShareableCache(instrumentationContext, targetContext, fixtureAssetName)
        currentEpubFile = file
        return shareableCacheUri(targetContext, file)
    }
}
