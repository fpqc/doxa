package io.github.fpqc.doxa

import android.content.SharedPreferences

internal fun SharedPreferences.readLibraryLayout(): LibraryLayout {
    val legacy = if (contains(KEY_UNIFIED_LIBRARY_LIST_VIEW)) {
        getBoolean(KEY_UNIFIED_LIBRARY_LIST_VIEW, false)
    } else null
    return LibraryLayout.restore(getString(KEY_LIBRARY_LAYOUT, null), legacy)
}

enum class LibraryLayout(val labelRes: Int) {
    SMALL_ROWS(R.string.library_small_rows),
    LARGE_ROWS(R.string.library_large_rows),
    GRID(R.string.unified_library_grid_view);

    companion object {
        fun restore(saved: String?, legacyList: Boolean?): LibraryLayout =
            entries.firstOrNull { it.name == saved } ?: when (legacyList) {
                true -> LARGE_ROWS
                false -> GRID
                null -> SMALL_ROWS
            }
    }
}
