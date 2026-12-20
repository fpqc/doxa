package io.github.fpqc.doxa

import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.Scaffold
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LibraryNavigationUiTest {
    @get:Rule val compose = createComposeRule()

    private val section = mutableStateOf(UnifiedLibrarySection.HOME)
    private val saved = mutableStateOf<String?>(null)

    private fun start(scale: Float = 1f) {
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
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
                Scaffold(
                    topBar = {
                        UnifiedLibraryTopBar(
                            section = UnifiedLibrarySection.LIBRARY, selectedShelf = null,
                            onAddClick = { imports++ }, onBackFromShelf = {}, uiState = ReaderScreenState(),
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
                ) { padding ->
                    Box(Modifier.fillMaxSize().padding(padding).testTag("books"))
                }
            }
        }
        val add = compose.onNodeWithContentDescription("Import files").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, imports) }
        val books = compose.onNodeWithTag("books").getUnclippedBoundsInRoot()
        val player = compose.onNodeWithTag("AudiobookMiniPlayer").getUnclippedBoundsInRoot()
        check(add.getUnclippedBoundsInRoot().bottom <= books.top)
        check(books.bottom <= player.top)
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
