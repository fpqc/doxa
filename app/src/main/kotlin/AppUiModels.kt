package io.github.fpqc.doxa

import android.net.Uri
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.TagEntity
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.search.SharedLibrarySearchDeepLink
import io.github.fpqc.doxa.shared.MobileStartupBehavior
import io.github.fpqc.doxa.shared.PdfSplitWorkspaceState

typealias BannerMessage = io.github.fpqc.doxa.shared.BannerMessage
typealias AppThemeMode = io.github.fpqc.doxa.shared.AppThemeMode
typealias AppContrastOption = io.github.fpqc.doxa.shared.AppContrastOption
typealias AppFontPreference = io.github.fpqc.doxa.shared.AppFontPreference
typealias AppFontPreferenceKind = io.github.fpqc.doxa.shared.AppFontPreferenceKind
typealias CustomAppTheme = io.github.fpqc.doxa.shared.CustomAppTheme
typealias AppAppearanceState = io.github.fpqc.doxa.shared.AppAppearanceState
typealias AppReaderSessionState = io.github.fpqc.doxa.shared.AppReaderSessionState
typealias AppTabState = io.github.fpqc.doxa.shared.AppTabState
typealias AppShelfState = io.github.fpqc.doxa.shared.AppShelfState
typealias AppPinState = io.github.fpqc.doxa.shared.AppPinState
typealias LibraryState = io.github.fpqc.doxa.shared.LibraryState

data class ReaderScreenState(
    val selectedPdfUri: Uri? = null,
    val selectedEpubBook: EpubBook? = null,
    val selectedEpubUri: Uri? = null,
    val readerSession: AppReaderSessionState = AppReaderSessionState(),
    // Reopening the same book can select a different source while the first parse is still running.
    val readerOpenId: Long = 0L,
    /** The Android PDF split workspace uses a portable shared model for future iOS adoption. */
    val pdfSplitWorkspace: PdfSplitWorkspaceState = PdfSplitWorkspaceState(),
    val tabState: AppTabState = AppTabState(),
    val shelfState: AppShelfState = AppShelfState(),
    val pinState: AppPinState = AppPinState(),
    val libraryState: LibraryState = LibraryState(),
    val isLoading: Boolean = false,
    val isTemporaryExternalOpen: Boolean = false,
    val errorMessage: String? = null,
    val contextualActionItems: Set<RecentFileItem> = emptySet(),
    val renderMode: RenderMode = RenderMode.VERTICAL_SCROLL,
    val initialLocator: Locator? = null,
    val initialCfi: String? = null,
    val initialBookmarksJson: String? = null,
    val initialHighlightsJson: String? = null,
    val initialPageInBook: Int? = null,
    val initialPageInBookIsExplicit: Boolean = false,
    val isOpeningFromTtsNotification: Boolean = false,
    /**
     * Library inside-files hit awaiting reader deep-link. Set by
     * [MainViewModel.openLibrarySearchHit], consumed once by the reader
     * (which seeds jump history + pre-loads the query), cleared on consume
     * and on every [startReaderSession] so stale hits never re-fire.
     */
    val librarySearchDeepLink: SharedLibrarySearchDeepLink? = null,
    /**
     * Resolved TTS-audiobook target whose playback sheet should be presented
     * after its notification was tapped. Cleared by the consuming surface.
     */
    val pendingAudiobookTtsPlayerTarget: RecentFileItem? = null,
    val shelves: List<Shelf> = emptyList(),
    val mainScreenStartPage: Int = 0,
    /** Android-only section selected inside the experimental unified library. */
    val unifiedLibrarySection: Int = 0,
    /** Android-only display preference for the experimental unified library. */
    val libraryLayout: LibraryLayout = LibraryLayout.SMALL_ROWS,
    /**
     * Shelf surfaces default to rows so a shelf keeps the library column layout
     * it had before Library Beta became the only library destination.
     */
    val unifiedShelfListView: Boolean = true,
    val booksAvailableForAdding: List<RecentFileItem> = emptyList(),
    val contextualActionShelfIds: Set<String> = emptySet(),
    internal val bannerDelivery: BannerDelivery? = null,
    val downloadingBookIds: Set<String> = emptySet(),
    val uploadingBookIds: Set<String> = emptySet(),
    val syncedFolders: List<SyncedFolder> = emptyList(),
    val lastFolderScanTime: Long? = null,
    val isSearchActive: Boolean = false,
    val isRefreshing: Boolean = false,
    val reflowProgress: Float? = null,
    val recentFiles: List<RecentFileItem> = emptyList(),
    val allRecentFiles: List<RecentFileItem> = emptyList(),
    val rawLibraryFiles: List<RecentFileItem> = emptyList(),
    val openTabs: List<RecentFileItem> = emptyList(),
    /** Text-reader (EPUB-engine) tabs, kept separate from [openTabs]: each reader only offers its own set. */
    val textOpenTabs: List<RecentFileItem> = emptyList(),
    val externalCopyPrompt: ExternalCopyPrompt? = null,
    val externalFileBehavior: String = "ASK",
    /** What a cold start opens: the last book (default, historical behaviour) or the library. */
    val startupBehavior: MobileStartupBehavior = MobileStartupBehavior.DEFAULT,
    val useStrictFileFilter: Boolean = false,
    val usePdfFileNameAsDisplayName: Boolean = false,
    val appAppearance: AppAppearanceState = AppAppearanceState(),
    val allTags: List<TagEntity> = emptyList(),
    val showTagSelectionDialogFor: Set<String> = emptySet(),
    val showAddSelectedToShelfDialogFor: Set<String> = emptySet(),
    val isScreenCaptureProtectionEnabled: Boolean = false,
    // A seamless switch reserves readerOpenId before replacing the visible PDF.
    internal val fixedDocumentOpenId: Long = 0L,
) {
    val bannerMessage: BannerMessage? get() = bannerDelivery?.content
    val selectedBookId: String? get() = readerSession.bookId
    val selectedFileType: FileType? get() = readerSession.fileType
    val isTabsEnabled: Boolean get() = tabState.isEnabled
    val openTabIds: List<String> get() = tabState.fixedLayout.openBookIds
    val activeTabBookId: String? get() = tabState.fixedLayout.activeBookId
    val textOpenTabIds: List<String> get() = tabState.text.openBookIds
    val activeTextTabBookId: String? get() = tabState.text.activeBookId
    val viewingShelfId: String? get() = shelfState.viewingShelfId
    val isAddingBooksToShelf: Boolean get() = shelfState.isAddingBooks
    val showCreateShelfDialog: Boolean get() = shelfState.showCreateDialog
    val createShelfSelectedBookIds: Set<String> get() = shelfState.createShelfBookIds
    val addBooksSource: AddBooksSource get() = shelfState.addBooksSource
    val booksSelectedForAdding: Set<String> get() = shelfState.selectedBookIdsForAdding
    val pinnedHomeBookIds: Set<String> get() = pinState.homeBookIds
    val pinnedLibraryBookIds: Set<String> get() = pinState.libraryBookIds
    val searchQuery: String get() = libraryState.searchQuery
    val sortOrder: SortOrder get() = libraryState.sortOrder
    val libraryFilters: LibraryFilters get() = libraryState.filters
    val libraryScreenStartPage: Int get() = libraryState.libraryPage
    val appThemeMode: AppThemeMode get() = appAppearance.themeMode
    val appContrastOption: AppContrastOption get() = appAppearance.contrastOption
    val appTextDimFactorLight: Float get() = appAppearance.textDimFactorLight
    val appTextDimFactorDark: Float get() = appAppearance.textDimFactorDark
    val appSeedColor: androidx.compose.ui.graphics.Color? get() = appAppearance.seedColor
    val appFontPreference: AppFontPreference get() = appAppearance.fontPreference
    val customAppThemes: List<CustomAppTheme> get() = appAppearance.customThemes
}

internal fun setTabsEnabled(current: ReaderScreenState, enabled: Boolean): ReaderScreenState =
    if (enabled && current.isTabsEnabled) current
    else current.copy(tabState = AppTabState(isEnabled = enabled), openTabs = emptyList(), textOpenTabs = emptyList())
