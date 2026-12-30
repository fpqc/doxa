package io.github.fpqc.doxa

import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import io.github.fpqc.doxa.shared.ui.SharedAndroidUnifiedScaffold
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LibraryNavigationUiTest {
    @get:Rule val compose = createComposeRule()

    private val section = mutableStateOf(UnifiedLibrarySection.HOME)
    private val saved = mutableStateOf<String?>(null)

    private fun start(scale: Float = 1f, direction: LayoutDirection = LayoutDirection.Ltr) {
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale),
                    LocalLayoutDirection provides direction) {
                    LibraryNavigationContent(section.value, saved.value, { section.value = it }, {}) { updated ->
                        saved.value = updated.joinToString(",") { it.name }
                    }
                }
            }
        }
    }

    @Test fun importAndMiniPlayerClearNavigation() {
        var imports = 0
        compose.setContent {
            MaterialTheme {
                SharedAndroidUnifiedScaffold(
                    section = UnifiedLibrarySection.LIBRARY, showingShelf = false,
                    importDescription = "Import files", addAudiobookDescription = "Add", newShelfLabel = "Shelf",
                    onImport = { imports++ }, onAddAudiobook = {}, onNewShelf = {},
                    topBar = {
                        UnifiedLibraryTopBar(
                            section = UnifiedLibrarySection.LIBRARY, selectedShelf = null,
                            onBackFromShelf = {}, uiState = ReaderScreenState(),
                            onAccountClick = {}, searchQuery = "", onSearchQueryChange = {},
                        )
                    },
                    bottomBar = {
                        LibraryBottomArea(miniPlayer = {
                            AudiobookMiniPlayer(
                                AudiobookUiItem("id", "Example", "Author", "Reader", "One", .5f, "2 min"),
                                false, .5f, {}, {}, {},
                            )
                        }) {
                            LibraryNavigationContent(section.value, null, {}, {}) {}
                        }
                    },
                    sectionContent = { _, padding ->
                        Box(Modifier.fillMaxSize().padding(padding).testTag("books"))
                    },
                )
            }
        }
        val add = compose.onNodeWithContentDescription("Import files").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, imports) }
        val books = compose.onNodeWithTag("books").getUnclippedBoundsInRoot()
        val player = compose.onNodeWithTag("AudiobookMiniPlayer").getUnclippedBoundsInRoot()
        check(add.getUnclippedBoundsInRoot().top >= books.top)
        check(books.bottom <= player.top)
        check(add.getUnclippedBoundsInRoot().bottom <= player.top)
        compose.onNodeWithContentDescription("Cloud Library, disconnected").performClick()
        compose.onNodeWithText("Connect cloud provider").assertIsDisplayed()
        compose.onNodeWithText("SSH").assertIsEnabled()
        compose.onAllNodesWithText("Calibre", substring = true).assertCountEquals(0)
        check(player.bottom <= compose.onNodeWithText("Home").getUnclippedBoundsInRoot().top)
    }

    @Test fun largeTextKeepsShelvesAndOverflowReachable() {
        start(1.6f)
        compose.onNodeWithText("Shelves").assertIsDisplayed().performClick().assertIsSelected()
        compose.onNodeWithText("More").assertIsDisplayed().performClick()
        compose.onNodeWithText("Tags").performClick()
        compose.onNodeWithText("More").assertIsSelected().performClick()
        compose.onNodeWithText("Tags").assertIsSelected()
    }

    @Test fun rtlFirstSlotCanMoveLeftButNotRight() {
        start(direction = LayoutDirection.Rtl)
        compose.onNodeWithText("More").performClick()
        compose.onNodeWithText("Library settings").performClick()
        compose.onNodeWithText("Bottom navigation").performClick()
        compose.onAllNodesWithContentDescription("Move right")[0].assertIsNotEnabled()
        compose.onAllNodesWithContentDescription("Move left")[0].assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals("LIBRARY,HOME,SHELVES,AUDIOBOOKS", saved.value) }
    }

    @Test fun overflowRestoresHiddenDestinationAndEditorUpdatesOrder() {
        saved.value = "HOME,TAGS,SHELVES,AUDIOBOOKS"
        start()
        compose.onNodeWithText("Library").assertDoesNotExist()
        compose.onNodeWithText("More").performClick()
        compose.onNodeWithText("Library").performClick()
        compose.runOnIdle { assertEquals(UnifiedLibrarySection.LIBRARY, section.value) }
        compose.onNodeWithText("More").performClick()
        compose.onNodeWithText("Library settings").performClick()
        compose.onNodeWithText("Bottom navigation").performClick()
        compose.onAllNodesWithContentDescription("Move right")[0].performClick()
        compose.runOnIdle { assertEquals("TAGS,HOME,SHELVES,AUDIOBOOKS", saved.value) }
        compose.onNodeWithText("Restore defaults").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("HOME,LIBRARY,SHELVES,AUDIOBOOKS", saved.value) }
    }
}
