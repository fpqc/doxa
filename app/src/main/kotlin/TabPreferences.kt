package io.github.fpqc.doxa

import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.fpqc.doxa.shared.AppTabGroup
import org.json.JSONArray

private const val KEY_TABS_ENABLED = "tabs_enabled"
private const val KEY_OPEN_TAB_IDS = "open_tab_ids"
private const val KEY_ACTIVE_TAB = "active_tab_book_id"
private const val KEY_OPEN_TEXT_TAB_IDS = "open_text_tab_ids"
private const val KEY_ACTIVE_TEXT_TAB = "active_text_tab_book_id"
private const val TABLET_SMALLEST_WIDTH_DP = 600

internal fun SharedPreferences.readTabState(smallestWidthDp: Int): AppTabState {
    if (!getBoolean(KEY_TABS_ENABLED, smallestWidthDp >= TABLET_SMALLEST_WIDTH_DP)) {
        // Older versions kept one active tab per reader even with tabs off.
        if (contains(KEY_OPEN_TAB_IDS) || contains(KEY_ACTIVE_TAB) ||
            contains(KEY_OPEN_TEXT_TAB_IDS) || contains(KEY_ACTIVE_TEXT_TAB)
        ) {
            edit { clearTabGroups() }
        }
        return AppTabState(isEnabled = false)
    }
    return AppTabState(
        isEnabled = true,
        fixedLayout = readTabGroup(KEY_OPEN_TAB_IDS, KEY_ACTIVE_TAB),
        text = readTabGroup(KEY_OPEN_TEXT_TAB_IDS, KEY_ACTIVE_TEXT_TAB),
    )
}

private fun SharedPreferences.readTabGroup(idsKey: String, activeKey: String): AppTabGroup {
    val raw = getString(idsKey, null) ?: return AppTabGroup()
    val ids = try {
        val array = JSONArray(raw)
        List(array.length()) { array.getString(it) }
    } catch (_: Exception) {
        return AppTabGroup()
    }
    return AppTabGroup(ids, getString(activeKey, null)?.takeIf { it in ids })
}

// Only the settings switch records an explicit choice. Book opens must leave the default intact.
internal fun SharedPreferences.persistTabState(state: AppTabState, saveChoice: Boolean = false) {
    edit {
        if (saveChoice) putBoolean(KEY_TABS_ENABLED, state.isEnabled)
        if (!state.isEnabled) {
            clearTabGroups()
        } else {
            putTabGroup(state.fixedLayout, KEY_OPEN_TAB_IDS, KEY_ACTIVE_TAB)
            putTabGroup(state.text, KEY_OPEN_TEXT_TAB_IDS, KEY_ACTIVE_TEXT_TAB)
        }
    }
}

private fun SharedPreferences.Editor.clearTabGroups() {
    remove(KEY_OPEN_TAB_IDS)
    remove(KEY_ACTIVE_TAB)
    remove(KEY_OPEN_TEXT_TAB_IDS)
    remove(KEY_ACTIVE_TEXT_TAB)
}

private fun SharedPreferences.Editor.putTabGroup(group: AppTabGroup, idsKey: String, activeKey: String) {
    if (group.openBookIds.isEmpty()) remove(idsKey)
    else putString(idsKey, JSONArray(group.openBookIds).toString())
    val activeId = group.activeBookId
    if (activeId == null || activeId !in group.openBookIds) remove(activeKey)
    else putString(activeKey, activeId)
}
