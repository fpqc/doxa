package io.github.fpqc.doxa.desktop

import io.github.fpqc.doxa.shared.BookShelfRef
import io.github.fpqc.doxa.shared.CustomFontItem
import io.github.fpqc.doxa.shared.SharedLibraryProjectionInput
import io.github.fpqc.doxa.shared.SharedLibrarySnapshot
import io.github.fpqc.doxa.shared.SharedLibraryStateProjector
import io.github.fpqc.doxa.shared.SharedReaderScreenState
import io.github.fpqc.doxa.shared.ShelfRecord
import io.github.fpqc.doxa.shared.toLibraryFeatureState
import io.github.fpqc.doxa.shared.withLibraryFeatureState
import io.github.fpqc.doxa.shared.reader.ReaderSettings
import io.github.fpqc.doxa.shared.reader.SharedEpubBook
import io.github.fpqc.doxa.shared.reader.SharedEpubChapter
import io.github.fpqc.doxa.shared.ui.SharedAppTab

internal val DesktopInitialAppTab = SharedAppTab.LIBRARY

internal fun desktopEmptyReaderBook(): SharedEpubBook {
    val noBookOpen = loadDesktopStringResolver().string("desktop_no_book_open", "No book open")
    return SharedEpubBook(
        id = "desktop_empty_reader",
        fileName = "",
        title = noBookOpen,
        chapters = listOf(
            SharedEpubChapter(
                id = "empty",
                title = noBookOpen,
                plainText = ""
            )
        )
    )
}

internal fun SharedLibrarySnapshot.withDesktopDefaults(): SharedLibrarySnapshot {
    val shouldMigrateReaderDefaults = desktopReaderDefaultsVersion < DesktopReaderDefaultsVersion
    val migratedTextDefaults = if (shouldMigrateReaderDefaults && readerDefaultSettings == ReaderSettings()) {
        DesktopDefaultTextReaderSettings
    } else {
        readerDefaultSettings
    }
    val migratedPdfDefaults = if (shouldMigrateReaderDefaults && pdfReaderDefaultSettings == ReaderSettings(themeId = "no_theme")) {
        DesktopDefaultPdfReaderSettings
    } else {
        pdfReaderDefaultSettings
    }
    val migratedBooks = if (shouldMigrateReaderDefaults) {
        books.map { book ->
            when {
                book.usesDesktopReaderSettingsEngine(DesktopReaderSettingsEngine.TEXT) &&
                    book.readerSettings == ReaderSettings() -> book.copy(readerSettings = migratedTextDefaults)
                book.usesDesktopReaderSettingsEngine(DesktopReaderSettingsEngine.PDF) &&
                    book.readerSettings == ReaderSettings(themeId = "no_theme") -> book.copy(readerSettings = migratedPdfDefaults)
                else -> book
            }
        }
    } else {
        books
    }
    return copy(
        books = migratedBooks,
        readerDefaultSettings = migratedTextDefaults,
        pdfReaderDefaultSettings = migratedPdfDefaults,
        desktopReaderDefaultsVersion = DesktopReaderDefaultsVersion
    )
}

internal fun SharedLibrarySnapshot.toDesktopReaderScreenState(): SharedReaderScreenState {
    val readableBooks = books.filter { it.type in DesktopReadableFileTypes }
    return SharedReaderScreenState(
        rawLibraryBooks = readableBooks,
        allTags = tags.ifEmpty { readableBooks.collectTags() },
        syncedFolders = syncedFolders,
        isTabsEnabled = isTabsEnabled,
        openTabIds = openTabIds,
        activeTabBookId = activeTabBookId,
        pinnedHomeBookIds = pinnedHomeBookIds,
        pinnedLibraryBookIds = pinnedLibraryBookIds,
        useStrictFileFilter = useStrictFileFilter,
        appThemeMode = appThemeMode,
        appContrastOption = appContrastOption,
        appTextDimFactorLight = appTextDimFactorLight,
        appTextDimFactorDark = appTextDimFactorDark,
        appSeedColor = appSeedColor,
        appFontPreference = appFontPreference,
        customAppThemes = customAppThemes,
        customReaderThemes = customReaderThemes,
        readerDefaultSettings = readerDefaultSettings,
        pdfReaderDefaultSettings = pdfReaderDefaultSettings,
        readerToolbarPreferences = readerToolbarPreferences,
        readerHighlightPalette = readerHighlightPalette,
        pdfHighlighterPalette = pdfHighlighterPalette,
        readerTtsReplacementPreferences = readerTtsReplacementPreferences
    )
}

internal fun SharedLibraryStateProjector.projectDesktopLibraryState(
    state: SharedReaderScreenState,
    shelfRecords: List<ShelfRecord>,
    shelfRefs: List<BookShelfRef>
): SharedReaderScreenState {
    val allBooks = state.rawLibraryBooks
    val visibleBooks = allBooks.filterNot { isDesktopPdfReflowBookId(it.id) }
    val projectedFeature = project(
        SharedLibraryProjectionInput(
            state = state.toLibraryFeatureState(),
            booksFromStore = visibleBooks,
            shelfRecords = shelfRecords,
            shelfRefs = shelfRefs,
            tags = state.allTags.ifEmpty { visibleBooks.collectTags() }
        )
    )
    // Desktop resolves raw books and reader tabs against every book, including
    // reflow-mode books that are deliberately excluded from the projection.
    val booksById = allBooks.associateBy { it.id }
    val openTabs = state.openTabIds.mapNotNull { booksById[it] }
    val openTabIds = openTabs.map { it.id }
    return state.withLibraryFeatureState(projectedFeature).copy(
        rawLibraryBooks = allBooks,
        openTabs = openTabs,
        openTabIds = openTabIds,
        activeTabBookId = state.activeTabBookId?.takeIf { it in openTabIds }
    )
}

internal fun SharedReaderScreenState.toDesktopLibrarySnapshot(
    shelfRecords: List<ShelfRecord>,
    shelfRefs: List<BookShelfRef>,
    customFonts: List<CustomFontItem>
): SharedLibrarySnapshot {
    return SharedLibrarySnapshot(
        books = rawLibraryBooks,
        shelfRecords = shelfRecords,
        shelfRefs = shelfRefs,
        tags = allTags,
        customFonts = customFonts,
        syncedFolders = syncedFolders,
        isTabsEnabled = isTabsEnabled,
        openTabIds = openTabIds,
        activeTabBookId = activeTabBookId,
        pinnedHomeBookIds = pinnedHomeBookIds,
        pinnedLibraryBookIds = pinnedLibraryBookIds,
        useStrictFileFilter = useStrictFileFilter,
        appThemeMode = appThemeMode,
        appContrastOption = appContrastOption,
        appTextDimFactorLight = appTextDimFactorLight,
        appTextDimFactorDark = appTextDimFactorDark,
        appSeedColor = appSeedColor,
        appFontPreference = appFontPreference,
        customAppThemes = customAppThemes,
        customReaderThemes = customReaderThemes,
        readerDefaultSettings = readerDefaultSettings,
        pdfReaderDefaultSettings = pdfReaderDefaultSettings,
        desktopReaderDefaultsVersion = DesktopReaderDefaultsVersion,
        readerToolbarPreferences = readerToolbarPreferences,
        readerHighlightPalette = readerHighlightPalette,
        pdfHighlighterPalette = pdfHighlighterPalette,
        readerTtsReplacementPreferences = readerTtsReplacementPreferences
    )
}
