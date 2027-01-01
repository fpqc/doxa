package io.github.fpqc.doxa

import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.fpqc.doxa.shared.ui.MobileUnifiedLibrarySection

private const val KEY_SORT_ORDER = "sort_order"
private const val KEY_ADD_BOOKS_SOURCE = "add_books_source"

private fun maxLibraryPageIndex() = if (BuildConfig.IS_OFFLINE) 2 else 3
internal fun maxLibrarySectionIndex() = MobileUnifiedLibrarySection.MAX_PERSISTED_VALUE

internal fun SharedPreferences.readMainPage() = getInt(KEY_MAIN_SCREEN_START_PAGE, 0).coerceIn(0, 2)
internal fun SharedPreferences.readLibrarySection() =
    getInt(KEY_UNIFIED_LIBRARY_SECTION, 0).coerceIn(0, maxLibrarySectionIndex())

private inline fun <reified T : Enum<T>> SharedPreferences.choice(key: String, default: T): T =
    runCatching { enumValueOf<T>(getString(key, default.name) ?: default.name) }.getOrDefault(default)

internal fun SharedPreferences.readLibraryState() = LibraryState(
    sortOrder = choice(KEY_SORT_ORDER, SortOrder.RECENT),
    filters = LibraryFilters(
        fileTypes = getStringSet(KEY_FILTER_FILE_TYPES, emptySet()).orEmpty()
            .mapNotNullTo(mutableSetOf()) { name -> ANDROID_READABLE_FILE_TYPES.find { it.name == name } },
        sourceFolders = getStringSet(KEY_FILTER_FOLDERS, emptySet()).orEmpty(),
        readStatus = choice(KEY_FILTER_READ_STATUS, ReadStatusFilter.ALL),
        tagIds = getStringSet(KEY_FILTER_TAG_IDS, emptySet()).orEmpty(),
    ),
    libraryPage = getInt(KEY_LIBRARY_SCREEN_START_PAGE, 0).coerceIn(0, maxLibraryPageIndex()),
    searchInsideFiles = getBoolean(KEY_SEARCH_INSIDE_FILES, false),
)

internal fun SharedPreferences.readLibraryShelfState() = AppShelfState(
    // The unified library owns shelf navigation. Ignore the old standalone screen's saved ID.
    viewingShelfId = null,
    isAddingBooks = getBoolean(KEY_LAST_ADDING_BOOKS_TO_SHELF, false),
    addBooksSource = choice(KEY_ADD_BOOKS_SOURCE, AddBooksSource.UNSHELVED),
)

internal fun SharedPreferences.saveSortOrder(order: SortOrder) = edit { putString(KEY_SORT_ORDER, order.name) }
internal fun SharedPreferences.saveAddBooksSource(source: AddBooksSource) = edit { putString(KEY_ADD_BOOKS_SOURCE, source.name) }

internal fun SharedPreferences.saveLibraryFilters(filters: LibraryFilters) = edit {
    putStringSet(KEY_FILTER_FILE_TYPES, filters.fileTypes.map { it.name }.toSet())
    putStringSet(KEY_FILTER_FOLDERS, filters.sourceFolders)
    putString(KEY_FILTER_READ_STATUS, filters.readStatus.name)
    putStringSet(KEY_FILTER_TAG_IDS, filters.tagIds)
}

// Each control owns its key. A delayed shelf projection must not overwrite a newer choice.
internal fun SharedPreferences.saveLibrarySection(section: Int) = edit { putInt(KEY_UNIFIED_LIBRARY_SECTION, section) }
internal fun SharedPreferences.saveLibraryLayout(layout: LibraryLayout) = edit { putString(KEY_LIBRARY_LAYOUT, layout.name) }
internal fun SharedPreferences.saveShelfListView(enabled: Boolean) = edit { putBoolean(KEY_UNIFIED_LIBRARY_SHELF_LIST_VIEW, enabled) }
internal fun SharedPreferences.saveShelfAddMode(adding: Boolean) = edit { putBoolean(KEY_LAST_ADDING_BOOKS_TO_SHELF, adding) }
