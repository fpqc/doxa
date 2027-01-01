package io.github.fpqc.doxa

import io.github.fpqc.doxa.data.BookShelfCrossRef
import io.github.fpqc.doxa.data.BookTagCrossRef
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.ShelfEntity
import io.github.fpqc.doxa.data.TagEntity
import io.github.fpqc.doxa.shared.applyLibraryFilters as sharedApplyLibraryFilters
import io.github.fpqc.doxa.shared.filterBySearch as sharedFilterBySearch
import io.github.fpqc.doxa.shared.sortBooks as sharedSortBooks

fun interface FolderPathResolver {
    fun relativeFolderSegments(item: RecentFileItem): List<String>
}

object EmptyFolderPathResolver : FolderPathResolver {
    override fun relativeFolderSegments(item: RecentFileItem): List<String> = emptyList()
}

data class LibraryProjectionInput(
    val state: ReaderScreenState,
    val recentFilesFromDb: List<RecentFileItem>,
    val dbShelves: List<ShelfEntity>,
    val shelfRefs: List<BookShelfCrossRef>,
    val dbTags: List<TagEntity>,
    val tagRefs: List<BookTagCrossRef>
)

class LibraryStateProjector(
    private val folderPathResolver: FolderPathResolver = EmptyFolderPathResolver
) {
    private var cachedProjection: CachedProjection? = null

    fun project(input: LibraryProjectionInput): ReaderScreenState {
        val start = ReaderPerfLog.nowNanos()
        val internalState = input.state
        // The key is built before [AndroidLibraryProjectionAdapter.prepare]: prepare resolves tags,
        // maps every book through the shared item cache and synthesizes folder fallbacks, and all of
        // that is wasted work when the key matches (every page turn, dialog or selection change
        // re-emits state while the library itself is unchanged). Folder keys come from the state's
        // own folder list; folders synthesized from books are already implied by the book list being
        // part of the key.
        val cacheKey = ProjectionCacheKey(
            recentFilesFromDb = input.recentFilesFromDb,
            dbShelves = input.dbShelves,
            shelfRefs = input.shelfRefs,
            dbTags = input.dbTags,
            tagRefs = input.tagRefs,
            syncedFolders = internalState.syncedFolders,
            searchInsideFiles = internalState.libraryState.searchInsideFiles,
            contentBookIds = if (internalState.libraryState.searchInsideFiles && internalState.searchQuery.isNotBlank()) {
                internalState.libraryState.contentSearchResults.map { it.bookId }
            } else emptyList(),
            sortOrder = internalState.sortOrder,
            searchQuery = internalState.searchQuery,
            libraryFilters = internalState.libraryFilters,
            tabState = internalState.tabState,
            selectedBookIds = internalState.contextualActionItems.map { it.bookId },
            selectedShelfIds = internalState.contextualActionShelfIds.toList(),
            viewingShelfId = internalState.viewingShelfId,
            isAddingBooksToShelf = internalState.isAddingBooksToShelf,
            addBooksSource = internalState.addBooksSource,
            booksSelectedForAdding = internalState.booksSelectedForAdding,
            pinnedHomeBookIds = internalState.pinnedHomeBookIds,
            pinnedLibraryBookIds = internalState.pinnedLibraryBookIds
        )

        cachedProjection?.takeIf { it.key == cacheKey }?.let { cache ->
            val result = buildStateFromCache(internalState, cache)
            val elapsed = ReaderPerfLog.elapsedMs(start)
            if (elapsed >= 8L) {
                ReaderPerfLog.d(
                    "LibraryProject cache-hit took ${elapsed}ms books=${cache.rawLibraryFiles.size} shelves=${cache.shelves.size}"
                )
            }
            return result
        }

        val projectionContext = AndroidLibraryProjectionAdapter.prepare(input, folderPathResolver)
        val projected = AndroidLibraryProjectionAdapter.project(projectionContext)
        val result = AndroidLibraryProjectionAdapter.restoreAndroidState(
            base = internalState,
            sharedState = projected,
            androidBooksById = projectionContext.androidBooksById,
            tagEntitiesById = projectionContext.tagEntitiesById
        )
        cachedProjection = CachedProjection(cacheKey, result)

        val elapsed = ReaderPerfLog.elapsedMs(start)
        if (elapsed >= 16L || projectionContext.androidBooksById.size >= 500) {
            ReaderPerfLog.d(
                "LibraryProject shared recompute took ${elapsed}ms books=${projectionContext.androidBooksById.size} " +
                    "visible=${projected.libraryBooks.size} shelves=${projected.shelves.size} " +
                    "tags=${input.dbTags.size} shelfRefs=${input.shelfRefs.size} tagRefs=${input.tagRefs.size}"
            )
        }

        return result
    }

    private fun buildStateFromCache(
        internalState: ReaderScreenState,
        cache: CachedProjection
    ): ReaderScreenState {
        // Keep live reader, dialog, search results, transfer and appearance state.
        // Only these fields are derived by the projector from the cache key.
        return internalState.copy(
            recentFiles = cache.recentFiles,
            allRecentFiles = cache.allRecentFiles,
            rawLibraryFiles = cache.rawLibraryFiles,
            libraryState = internalState.libraryState.copy(
                selectedBookIds = cache.selectedBookIds,
                selectedShelfIds = cache.contextualActionShelfIds,
            ),
            shelfState = internalState.shelfState.copy(
                viewingShelfId = cache.viewingShelfId,
                isAddingBooks = cache.isAddingBooks,
            ),
            contextualActionShelfIds = cache.contextualActionShelfIds,
            contextualActionItems = cache.contextualActionItems,
            shelves = cache.shelves,
            openTabs = cache.openTabs,
            textOpenTabs = cache.textOpenTabs,
            tabState = cache.tabState,
            booksAvailableForAdding = cache.booksAvailableForAdding,
            allTags = cache.allTags,
            syncedFolders = cache.syncedFolders,
        )
    }

    private data class ProjectionCacheKey(
        val recentFilesFromDb: List<RecentFileItem>,
        val dbShelves: List<ShelfEntity>,
        val shelfRefs: List<BookShelfCrossRef>,
        val dbTags: List<TagEntity>,
        val tagRefs: List<BookTagCrossRef>,
        val syncedFolders: List<SyncedFolder>,
        val searchInsideFiles: Boolean,
        val contentBookIds: List<String>,
        val sortOrder: SortOrder,
        val searchQuery: String,
        val libraryFilters: LibraryFilters,
        val tabState: AppTabState,
        val selectedBookIds: List<String>,
        val selectedShelfIds: List<String>,
        val viewingShelfId: String?,
        val isAddingBooksToShelf: Boolean,
        val addBooksSource: AddBooksSource,
        val booksSelectedForAdding: Set<String>,
        val pinnedHomeBookIds: Set<String>,
        val pinnedLibraryBookIds: Set<String>
    )

    // A single generation of Android rows. Never retain the reader session, parser,
    // shared projection, input lookup maps or an old search result via the cache.
    private class CachedProjection(val key: ProjectionCacheKey, result: ReaderScreenState) {
        val recentFiles = result.recentFiles
        val allRecentFiles = result.allRecentFiles
        val rawLibraryFiles = result.rawLibraryFiles
        val selectedBookIds = result.libraryState.selectedBookIds
        val contextualActionShelfIds = result.contextualActionShelfIds
        val viewingShelfId = result.viewingShelfId
        val isAddingBooks = result.isAddingBooksToShelf
        val contextualActionItems = result.contextualActionItems
        val shelves = result.shelves
        val openTabs = result.openTabs
        val textOpenTabs = result.textOpenTabs
        val tabState = result.tabState
        val booksAvailableForAdding = result.booksAvailableForAdding
        val allTags = result.allTags
        val syncedFolders = result.syncedFolders
    }
}

/**
 * One projection cache per library pass. The helpers below are called back to back on the same
 * book instances (filter -> view filter -> sort), so they must share a cache: each one builds a
 * [SharedBookItem] per book, and a per-call cache maps the whole list 3-4 times per pass.
 */
internal fun projectionCacheFor(files: List<RecentFileItem>): SharedProjectionBookItemCache =
    SharedProjectionBookItemCache(maxEntries = files.size.coerceAtLeast(1))

fun filterBySearch(files: List<RecentFileItem>, searchQuery: String): List<RecentFileItem> =
    filterBySearch(files, searchQuery, projectionCacheFor(files))

internal fun filterBySearch(
    files: List<RecentFileItem>,
    searchQuery: String,
    mapper: SharedProjectionBookItemCache,
    byId: Map<String, RecentFileItem> = files.associateBy { it.bookId },
): List<RecentFileItem> =
    files.mapSharedResults(sharedFilterBySearch(mapper.map(files), searchQuery), byId)

fun applyLibraryFilters(files: List<RecentFileItem>, filters: LibraryFilters): List<RecentFileItem> =
    applyLibraryFilters(files, filters, projectionCacheFor(files))

internal fun applyLibraryFilters(
    files: List<RecentFileItem>,
    filters: LibraryFilters,
    mapper: SharedProjectionBookItemCache,
    byId: Map<String, RecentFileItem> = files.associateBy { it.bookId },
): List<RecentFileItem> =
    files.mapSharedResults(
        sharedApplyLibraryFilters(
            books = mapper.map(files),
            filters = filters
        ),
        byId
    )

fun sortFiles(files: List<RecentFileItem>, sortOrder: SortOrder): List<RecentFileItem> =
    sortFiles(files, sortOrder, projectionCacheFor(files))

internal fun sortFiles(
    files: List<RecentFileItem>,
    sortOrder: SortOrder,
    mapper: SharedProjectionBookItemCache,
    byId: Map<String, RecentFileItem> = files.associateBy { it.bookId },
): List<RecentFileItem> =
    files.mapSharedResults(sharedSortBooks(mapper.map(files), sortOrder), byId)

private fun List<RecentFileItem>.mapSharedResults(
    sharedBooks: List<io.github.fpqc.doxa.shared.BookItem>,
    byId: Map<String, RecentFileItem> = associateBy { it.bookId },
): List<RecentFileItem> = sharedBooks.mapNotNull { byId[it.id] }
