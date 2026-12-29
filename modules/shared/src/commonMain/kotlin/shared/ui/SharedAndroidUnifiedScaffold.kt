package io.github.fpqc.doxa.shared.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharedAndroidUnifiedScaffold(
    section: MobileUnifiedLibrarySection,
    showingShelf: Boolean,
    importDescription: String,
    addAudiobookDescription: String,
    newShelfLabel: String,
    onImport: () -> Unit,
    onAddAudiobook: () -> Unit,
    onNewShelf: () -> Unit,
    topBar: @Composable () -> Unit,
    bottomBar: @Composable () -> Unit,
    sectionContent: @Composable (MobileUnifiedLibrarySection, PaddingValues) -> Unit,
    showFloatingActionButton: Boolean = true,
    /** Pull-to-sync is only offered when a sync mechanism can do real work. */
    canPullToSync: Boolean = false,
    isRefreshing: Boolean = false,
    onRefresh: () -> Unit = {},
    /** Platforms that expose a reduce-motion setting swap sections without spatial movement. */
    reduceMotion: Boolean = false,
    /**
     * Floats over the content, bottom centre. Selection uses it for its action toolbar: the content
     * must not reflow every time a book is selected or deselected.
     */
    selectionToolbar: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        // The top bar draws its own status-bar padding, so only the top inset is zeroed.
        // The bottom inset must stay live: Material3 offsets the FAB by it solely when no
        // bottom bar is present, which is what keeps the FAB clear of the system navigation
        // bar while the optional audiobook mini-player is hidden.
        contentWindowInsets = WindowInsets.systemBars.only(WindowInsetsSides.Bottom),
        bottomBar = bottomBar,
        topBar = topBar,
        // A selection toolbar takes the bottom-end corner for itself: leaving the FAB there too put
        // two floating controls on top of each other, and the FAB does not act on a selection.
        floatingActionButton = if (showFloatingActionButton && selectionToolbar == null) {
            {
                // The library's book grid is inset from the content edge, so on a foldable
                // iPhone the default 16dp end margin left the button straddling the grid
                // card's edge. Nudge it in so it sits inside the card on that display only.
                val fabEndPadding = if (LocalSharedDeviceLayout.current.isDuoDevice) 12.dp else 0.dp
                Box(Modifier.padding(end = fabEndPadding)) {
                    when (section) {
                        MobileUnifiedLibrarySection.HOME,
                        MobileUnifiedLibrarySection.LIBRARY -> FloatingActionButton(onClick = onImport, modifier = Modifier.testTag("UnifiedLibraryImport")) {
                            Icon(Icons.Default.Add, importDescription)
                        }
                        MobileUnifiedLibrarySection.AUDIOBOOKS -> FloatingActionButton(onClick = onAddAudiobook, modifier = Modifier.testTag("UnifiedLibraryAddAudiobook")) {
                            Icon(Icons.Default.Add, addAudiobookDescription)
                        }
                        MobileUnifiedLibrarySection.SHELVES -> if (!showingShelf) {
                            ExtendedFloatingActionButton(
                                onClick = onNewShelf,
                                modifier = Modifier.testTag("UnifiedLibraryNewShelf"),
                                icon = { Icon(Icons.Default.Add, null) },
                                text = { Text(newShelfLabel) },
                            )
                        }
                        MobileUnifiedLibrarySection.FOLDERS,
                        MobileUnifiedLibrarySection.CATALOGS,
                        MobileUnifiedLibrarySection.TAGS -> Unit
                    }
                }
            }
        } else {
            { }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
        // Section changes are a hierarchical move inside one surface, so they use the same
        // shared-axis tokens as the settings hub instead of Compose's default fade/slide spec.
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        AnimatedContent(
            targetState = section,
            transitionSpec = {
                if (reduceMotion) {
                    sharedReducedMotionSwap()
                } else {
                    sharedAxisSlide(
                        rtl = rtl,
                        forward = targetState.persistedValue >= initialState.persistedValue,
                    )
                }
            },
            label = "UnifiedLibrarySharedAxis",
        ) { displayedSection ->
            if (canPullToSync) {
                val state = rememberPullToRefreshState()
                // A cached response can finish before the next frame. Let the pull
                // settle before retracting, without delaying the refresh itself.
                var settling by remember { mutableStateOf(false) }
                LaunchedEffect(settling) {
                    if (settling) {
                        delay(350)
                        settling = false
                    }
                }
                val refreshing = isRefreshing || settling
                PullToRefreshBox(
                    state = state,
                    isRefreshing = refreshing,
                    onRefresh = {
                        if (!refreshing) {
                            settling = !reduceMotion
                            onRefresh()
                        }
                    },
                    modifier = Modifier.fillMaxSize().testTag("UnifiedLibraryPullToRefresh"),
                    indicator = {
                        // Section content owns the insets. The overlay would otherwise
                        // animate behind the app bar and only peek out on overscroll.
                        PullToRefreshDefaults.Indicator(
                            state = state,
                            isRefreshing = refreshing,
                            modifier = Modifier.align(Alignment.TopCenter)
                                .padding(top = padding.calculateTopPadding())
                                .testTag("UnifiedLibraryRefreshIndicator"),
                        )
                    },
                ) { sectionContent(displayedSection, padding) }
            } else {
                sectionContent(displayedSection, padding)
            }
        }
        selectionToolbar?.let { toolbar ->
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = SharedSpacing.Lg),
            ) { toolbar() }
        }
        }
    }
}
