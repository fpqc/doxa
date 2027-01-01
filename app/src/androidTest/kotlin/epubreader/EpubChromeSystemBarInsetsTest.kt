package io.github.fpqc.doxa.epubreader

import android.content.ContextWrapper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.shared.ReaderMotionPolicy
import io.github.fpqc.doxa.shared.ReaderSearchState as SearchState
import io.github.fpqc.doxa.shared.ui.SharedMobileEpubTopBar
import io.github.fpqc.doxa.shared.ui.SharedReaderEpubBottomBarHeight
import io.github.fpqc.doxa.shared.ui.SharedReaderEpubTopBarHeight
import com.google.common.truth.Truth.assertThat
import java.util.UUID
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Regression guard for the EPUB chrome's system-bar strips.
 *
 * The top bar used to receive the status-bar inset as padding *around* its Surface, so the
 * 55.dp surface started below the inset and the strip above it showed the reader background (the
 * PDF reader's bar painted it). The same held for Android's bottom bar: the inset lived outside
 * the Surface and the navigation-bar scrim had to hide the seam. These tests pin the fix: the bar's
 * own bounds grow by the inset and reach the screen edge, which only happens when the inset is
 * painted by the Surface.
 */
@RunWith(AndroidJUnit4::class)
class EpubChromeSystemBarInsetsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val inset = 24.dp
    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefix = "epub-chrome-${UUID.randomUUID()}-"
    private val files = mutableSetOf<String>()
    private val context = object : ContextWrapper(target) {
        override fun getSharedPreferences(name: String, mode: Int) =
            super.getSharedPreferences((prefix + name).also { files.add(it) }, mode)
    }

    @After
    fun discardTestPreferences() {
        for (file in files) target.deleteSharedPreferences(file)
    }

    @Test
    fun topBarSurfacePaintsTheStatusBarStripItself() {
        composeTestRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Box(Modifier.fillMaxSize()) {
                        SharedMobileEpubTopBar(
                            title = "Book",
                            barActions = {},
                            onOpenShade = {},
                            onBack = {},
                            onFileInfo = {},
                            topInset = inset,
                            modifier = Modifier.align(Alignment.TopCenter),
                        )
                    }
                }
            }
        }

        composeTestRule.waitForIdle()

        val bounds = composeTestRule
            .onNodeWithTag("EpubTopBar")
            .getUnclippedBoundsInRoot()
        assertThat(bounds.top.value).isWithin(0.5f).of(0f)
        assertThat((bounds.bottom - bounds.top).value)
            .isWithin(0.5f)
            .of((SharedReaderEpubTopBarHeight + inset).value)
    }

    @Test
    fun androidTopBarAdapterLiftsOutOfTheInsetChromeLayer() {
        val prefs = EpubReaderReadingPrefsState(context)
        val dictTools = EpubReaderDictionaryToolsState(context)
        val sheets = EpubReaderSheets()
        val hostInset = 20.dp
        composeTestRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalContext provides context, LocalLayoutDirection provides LayoutDirection.Ltr) {
                    val scope = rememberCoroutineScope()
                    Box(Modifier.fillMaxSize()) {
                        // Mimics EpubReaderHost: the chrome layer is inset by the status bar so its
                        // controls clear the system bar, and the bar is expected to lift itself out
                        // of that inset so its surface still covers the strip.
                        Box(
                            Modifier
                                .fillMaxSize()
                                .padding(top = hostInset)
                        ) {
                            EpubReaderTopBar(
                                isVisible = true,
                                searchState = remember {
                                    SearchState(scope) { emptyList() }
                                },
                                bookTitle = "Book",
                                currentRenderMode = RenderMode.PAGINATED,
                                isBookmarked = false,
                                isTtsActive = false,
                                prefs = prefs,
                                dictTools = dictTools,
                                sheets = sheets,
                                onNavigateBack = {},
                                onOpenAppSettings = {},
                                isKeepScreenOn = false,
                                onToggleKeepScreenOn = {},
                                onChangeRenderMode = {},
                                onToggleBookmark = {},
                                onStartAutoScroll = {},
                                onOpenDrawer = {},
                                onToggleFormat = {},
                                onToggleSearch = {},
                                onOpenAiHub = {},
                                onToggleTts = {},
                                controls = ControlLayout.recommended(),
                                bookSearch = {},
                                topInset = inset,
                                hostTopInset = hostInset,
                                modifier = Modifier.align(Alignment.TopCenter),
                            )
                        }
                    }
                }
            }
        }

        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Book").performClick()
        composeTestRule.runOnIdle {
            val request = sheets.request(EpubSheet.FileInfo)
            assertThat(request).isNotNull()
            request?.dismiss()
            assertThat(prefs.pageSpreadMode).isEqualTo(ReaderPageSpreadMode.AUTO)
        }
        val pageSpread = composeTestRule.onNodeWithContentDescription(
            context.getString(io.github.fpqc.doxa.R.string.visual_options_epub_page_spread))
        val more = composeTestRule.onNodeWithTag("EpubMore")
        more.performClick()
        pageSpread.performScrollTo().performClick()
        composeTestRule.onNodeWithText(context.getString(io.github.fpqc.doxa.R.string.visual_options_epub_spread_single))
            .performScrollTo().performClick()
        composeTestRule.runOnIdle {
            assertThat(prefs.pageSpreadMode).isEqualTo(ReaderPageSpreadMode.SINGLE)
            assertThat(loadPageSpreadMode(context)).isEqualTo(ReaderPageSpreadMode.SINGLE)
            assertThat(prefs.showSpreadSettings).isFalse()
        }
        more.performClick()
        pageSpread.performScrollTo().performTouchInput { longClick() }
        composeTestRule.runOnIdle { assertThat(prefs.showSpreadSettings).isTrue() }
        val bounds = composeTestRule
            .onNodeWithTag("EpubTopBar")
            .getUnclippedBoundsInRoot()
        assertThat(bounds.top.value).isWithin(0.5f).of(0f)
        assertThat((bounds.bottom - bounds.top).value)
            .isWithin(0.5f)
            .of((SharedReaderEpubTopBarHeight + inset).value)
    }

    @Test
    fun bottomBarSurfacePaintsTheNavigationBarStripItself() {
        val space = BarSpace(top = 3, bottom = 2)
        val layout = ControlLayout.recommended()
            .move(ReaderTool.TOC.control, Place.BOTTOM, 0, space)
            .move(ReaderTool.SEARCH.control, Place.BOTTOM, 1, space)
        val panel = settingsPanel(layout, aiAvailable = false) { context.getString(it) }
        composeTestRule.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize().testTag(HOST_TAG)) {
                    EpubReaderBottomBar(
                        isVisible = true,
                        panel = panel,
                        bottomInset = inset,
                        modifier = Modifier.align(Alignment.BottomCenter).testTag("EpubBottomBar"),
                        readerMotionPolicy = ReaderMotionPolicy(reduceMotion = true),
                    )
                }
            }
        }

        composeTestRule.waitForIdle()

        val hostBounds = composeTestRule
            .onNodeWithTag(HOST_TAG)
            .getUnclippedBoundsInRoot()
        val bounds = composeTestRule
            .onNodeWithTag("EpubBottomBar")
            .getUnclippedBoundsInRoot()
        assertThat(bounds.bottom.value).isWithin(0.5f).of(hostBounds.bottom.value)
        assertThat((bounds.bottom - bounds.top).value)
            .isWithin(0.5f)
            .of((SharedReaderEpubBottomBarHeight + inset).value)
    }

    private companion object {
        const val HOST_TAG = "EpubChromeHost"
    }
}
