package io.github.fpqc.doxa.shared.ios

import io.github.fpqc.doxa.shared.ui.MobileUnifiedLibraryDrawerAppearance
import io.github.fpqc.doxa.shared.ui.MobileUnifiedLibraryDrawerCapabilities
import io.github.fpqc.doxa.shared.ui.MobileUnifiedLibraryDrawerDestination
import io.github.fpqc.doxa.shared.ui.MobileAppDrawerCapabilities
import io.github.fpqc.doxa.shared.ui.MobileAppDrawerItem
import io.github.fpqc.doxa.shared.ui.mobileAppDrawerModel
import io.github.fpqc.doxa.shared.ui.mobileUnifiedLibraryDrawerModel
import io.github.fpqc.doxa.shared.ui.mobileUnifiedLibraryModel
import io.github.fpqc.doxa.shared.ui.MobileUnifiedLibraryFilter
import io.github.fpqc.doxa.shared.ui.MobileUnifiedLibraryViewState
import io.github.fpqc.doxa.shared.ui.SharedMobileUnifiedLibrarySelectionAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IosUnifiedLibraryParityTest {
    @Test
    fun `ios unified drawer keeps Android section order without Android-only AI row`() {
        val model = mobileUnifiedLibraryDrawerModel(
            MobileUnifiedLibraryDrawerCapabilities(
                catalogsAvailable = true,
                aiSettingsAvailable = false,
            ),
        )

        assertEquals(
            listOf(
                MobileUnifiedLibraryDrawerDestination.HOME,
                MobileUnifiedLibraryDrawerDestination.AUDIOBOOKS,
                MobileUnifiedLibraryDrawerDestination.SHELVES,
                MobileUnifiedLibraryDrawerDestination.TAGS,
                MobileUnifiedLibraryDrawerDestination.FOLDERS,
                MobileUnifiedLibraryDrawerDestination.CATALOGS,
            ),
            model.destinations,
        )
        assertEquals(
            listOf(
                MobileUnifiedLibraryDrawerAppearance.THEME,
                MobileUnifiedLibraryDrawerAppearance.SETTINGS,
                MobileUnifiedLibraryDrawerAppearance.FONTS,
            ),
            model.appearance,
        )
    }

    @Test
    fun `ios unified account drawer omits actions owned by local drawer`() {
        assertEquals(
            listOf(
                MobileAppDrawerItem.SETTINGS,
                MobileAppDrawerItem.ABOUT,
                MobileAppDrawerItem.SUPPORT_PROJECT,
                MobileAppDrawerItem.HELP_FEEDBACK,
            ),
            mobileAppDrawerModel(MobileAppDrawerCapabilities.UNIFIED_LIBRARY_ACCOUNT).items,
        )
    }

    @Test
    fun `ios drawers never expose the support project donation row`() {
        // App Review 3.1.1: iOS must not offer an external donation mechanism, so neither
        // the app drawer nor the unified account drawer may list Support project.
        assertFalse(
            mobileAppDrawerModel(iosGlobalDrawerCapabilities).items
                .contains(MobileAppDrawerItem.SUPPORT_PROJECT)
        )
        assertFalse(
            mobileAppDrawerModel(iosUnifiedAccountDrawerCapabilities).items
                .contains(MobileAppDrawerItem.SUPPORT_PROJECT)
        )
    }

    @Test
    fun iosUnifiedLibraryExposesTheFullContextualSelectionActionSet() {
        assertEquals(
            SharedMobileUnifiedLibrarySelectionAction.entries.toSet(),
            iosUnifiedLibrarySelectionCapabilities().enabledActions,
        )
    }

    @Test
    fun iosUnifiedLibraryUsesTheSharedHomeSearchAndContinueContract() {
        val model = mobileUnifiedLibraryModel(
            viewState = MobileUnifiedLibraryViewState(
                filter = MobileUnifiedLibraryFilter.ALL,
                query = "",
                searchActive = false,
            ),
            visibleBooks = listOf("book"),
            continueReading = "book",
        )
        assertTrue(model.showContinueReading)
        assertFalse(model.showSearchResults)

        val searchModel = mobileUnifiedLibraryModel(
            viewState = MobileUnifiedLibraryViewState(
                query = "reader",
                searchActive = true,
            ),
            visibleBooks = emptyList(),
            continueReading = "book",
        )
        assertFalse(searchModel.showContinueReading)
        assertTrue(searchModel.showSearchResults)
    }
}
