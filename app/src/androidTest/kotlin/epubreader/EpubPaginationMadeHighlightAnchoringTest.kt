package io.github.fpqc.doxa.epubreader

import android.content.Context
import android.content.Intent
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
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Old paginated selections mixed element-relative offsets and chapter offsets, sometimes
 * painting several unrelated paragraphs. Verify the repaired source range exactly.
 */
@RunWith(AndroidJUnit4::class)
class EpubPaginationMadeHighlightAnchoringTest {

    @get:Rule
    val composeTestRule = createEmptyComposeRule()

    private val fixtureAssetName = "epub/reader_test_book.epub"
    private val sanitizedTitle = "ReaderAndroidUITestBook"
    private val targetContext: Context = ApplicationProvider.getApplicationContext()
    private val instrumentationContext: Context = InstrumentationRegistry.getInstrumentation().context
    private var scenario: ActivityScenario<MainActivity>? = null
    private var currentEpubFile: File? = null
    private var bookId: String = ""

    private val quote =
        "Chapter one filler paragraph 01 keeps the document tall enough for scroll and pagination tests"

    @Before
    fun setup() {
        listOf("epub_reader_settings", "epub_reader_bookmarks", "reader_prefs").forEach { name ->
            targetContext.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        targetContext.getSharedPreferences("reader_user_prefs", Context.MODE_PRIVATE).edit()
            .putString("render_mode", "PAGINATED").commit()
        bookId = requireNotNull(
            runBlocking { FileHasher.calculateSha256 { instrumentationContext.assets.open(fixtureAssetName) } }
        )
        runBlocking {
            AppDatabase.getDatabase(targetContext).recentFileDao().deleteFilePermanently(listOf(bookId))
        }
    }

    @After
    fun tearDown() {
        scenario?.close()
        currentEpubFile?.takeIf { it.exists() }?.delete()
    }

    /**
     * The stored shape a paginated-made highlight actually had: a small start added to an
     * element-relative base, and an end that ran on into unrelated blocks.
     */
    private fun madeInPagination() = UserHighlight(
        id = "made_in_pagination",
        cfi = "/4/2/6/4/2/8:300",
        text = quote,
        color = HighlightColor.BLUE,
        chapterIndex = 0,
        colorArgb = 0xFF1976D2.toInt(),
        locator = ReaderLocator(
            chapterIndex = 0,
            startOffset = 3,
            endOffset = 300,
            textQuote = quote,
            cfi = "/4/2/6/4/2/8:300"
        )
    )

    @Test
    fun aPaginationMadeHighlightIsRewrittenToCoverExactlyItsOwnText() {
        targetContext.getSharedPreferences("epub_reader_settings", Context.MODE_PRIVATE).edit()
            .putString(
                "highlights_data_$sanitizedTitle",
                EpubAnnotationSerializer.highlightsToJson(listOf(madeInPagination()))
            ).commit()

        scenario = ActivityScenario.launch<MainActivity>(createEpubViewIntent())
        composeTestRule.waitUntil(timeoutMillis = 60_000) {
            composeTestRule.onAllNodesWithTag("ReaderContainer").fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.assertRepairedFixtureHighlight(requireNotNull(currentEpubFile), "made_in_pagination", quote) {
            persisted().singleOrNull { it.id == "made_in_pagination" }
        }
    }

    /** The database is authoritative; an open reader clears the preferences copy. */
    private fun persisted(): List<UserHighlight> = runBlocking {
        AppDatabase.getDatabase(targetContext).recentFileDao().getFileByBookId(bookId)?.highlights
    }?.let { EpubAnnotationSerializer.parseHighlightsJson(it) } ?: emptyList()

    private fun createEpubViewIntent(): Intent =
        Intent(targetContext, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            setDataAndType(copyAssetToCache(), "application/epub+zip")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

    private fun copyAssetToCache() = shareableCacheUri(
        targetContext,
        currentEpubFile ?: copyAssetToShareableCache(instrumentationContext, targetContext, fixtureAssetName)
            .also { currentEpubFile = it }
    )
}
