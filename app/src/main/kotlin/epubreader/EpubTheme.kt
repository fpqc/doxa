package io.github.fpqc.doxa.epubreader

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.ReaderThemePanel
import io.github.fpqc.doxa.loadCustomThemes
import io.github.fpqc.doxa.loadGlobalTextureTransparency
import io.github.fpqc.doxa.loadReaderThemeId
import io.github.fpqc.doxa.saveCustomThemes
import io.github.fpqc.doxa.saveGlobalTextureTransparency
import io.github.fpqc.doxa.saveReaderThemeId

internal class EpubTheme(private val context: Context, private val bookId: String) {
    var local by mutableStateOf(loadThemeIsLocal(context, bookId))
        private set
    var id by mutableStateOf(if (local) loadLocalThemeId(context, bookId) ?: loadReaderThemeId(context)
        else loadReaderThemeId(context))
        private set
    var textureTransparency by mutableFloatStateOf(
        if (local) loadLocalThemeTransparency(context, bookId) ?: loadGlobalTextureTransparency(context)
        else loadGlobalTextureTransparency(context)
    )
        private set
    var custom by mutableStateOf(loadCustomThemes(context))
        private set

    fun select(value: String) {
        id = value
        if (local) saveLocalThemeId(context, bookId, value) else saveReaderThemeId(context, value)
    }

    fun changeTransparency(value: Float) {
        textureTransparency = value
        if (local) saveLocalThemeTransparency(context, bookId, value)
        else saveGlobalTextureTransparency(context, value)
    }

    fun useLocal(enabled: Boolean) {
        if (local == enabled) return
        if (enabled) {
            id = loadLocalThemeId(context, bookId) ?: id.also { saveLocalThemeId(context, bookId, it) }
            textureTransparency = loadLocalThemeTransparency(context, bookId)
                ?: textureTransparency.also { saveLocalThemeTransparency(context, bookId, it) }
        } else {
            id = loadReaderThemeId(context)
            textureTransparency = loadGlobalTextureTransparency(context)
        }
        local = enabled
        saveThemeIsLocal(context, bookId, enabled)
    }

    @Composable
    fun Panel(dismiss: () -> Unit) {
        ReaderThemePanel(
            isVisible = true,
            currentThemeId = id,
            globalTextureTransparency = textureTransparency,
            onGlobalTextureTransparencyChange = ::changeTransparency,
            onThemeSelected = {
                select(it)
                dismiss()
            },
            onDismiss = dismiss,
            customThemes = custom,
            onCustomThemesUpdated = {
                custom = it
                saveCustomThemes(context, it)
            },
            isLocalMode = local,
            onLocalModeChange = ::useLocal,
            localLabel = stringResource(R.string.theme_local),
            globalLabel = stringResource(R.string.theme_global),
            localDescription = stringResource(R.string.auto_scroll_saved_for_file),
            globalDescription = stringResource(R.string.auto_scroll_applies_all_files),
            selectModeLabel = stringResource(R.string.content_desc_select_mode),
        )
    }
}
