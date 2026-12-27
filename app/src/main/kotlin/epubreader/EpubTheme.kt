package io.github.fpqc.doxa.epubreader

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.ReaderThemePanel
import io.github.fpqc.doxa.loadCustomThemes
import io.github.fpqc.doxa.loadEpubTextureTransparency
import io.github.fpqc.doxa.loadReaderThemeId
import io.github.fpqc.doxa.saveCustomThemes
import io.github.fpqc.doxa.saveEpubTextureTransparency
import io.github.fpqc.doxa.saveReaderThemeId

internal class EpubTheme(private val context: Context, private val bookId: String, private val globalOnly: Boolean = false, private val draft: BookStyle? = null) {
    var local by mutableStateOf(!globalOnly && loadThemeIsLocal(context, bookId))
        private set
    var id by mutableStateOf(draft?.themeId ?: if (local) loadLocalThemeId(context, bookId) ?: loadReaderThemeId(context)
        else loadReaderThemeId(context))
        private set
    var textureTransparency by mutableFloatStateOf(
        draft?.transparency ?: if (local) loadLocalThemeTransparency(context, bookId) ?: loadEpubTextureTransparency(context)
        else loadEpubTextureTransparency(context)
    )
        private set
    var custom by mutableStateOf(loadCustomThemes(context))
        private set

    fun select(value: String) {
        id = value
        if (draft != null) return
        if (local) saveLocalThemeId(context, bookId, value) else saveReaderThemeId(context, value)
    }

    fun changeTransparency(value: Float) {
        textureTransparency = value
        if (draft != null) return
        if (local) saveLocalThemeTransparency(context, bookId, value)
        else saveEpubTextureTransparency(context, value)
    }

    fun useLocal(enabled: Boolean) {
        if (globalOnly || local == enabled) return
        if (enabled) {
            id = loadLocalThemeId(context, bookId) ?: id.also { saveLocalThemeId(context, bookId, it) }
            textureTransparency = loadLocalThemeTransparency(context, bookId)
                ?: textureTransparency.also { saveLocalThemeTransparency(context, bookId, it) }
        } else {
            id = loadReaderThemeId(context)
            textureTransparency = loadEpubTextureTransparency(context)
        }
        local = enabled
        saveThemeIsLocal(context, bookId, enabled)
    }

    @Composable
    fun Panel(gridHeader: (@Composable () -> Unit)? = null) {
        ReaderThemePanel(
            isVisible = true,
            currentThemeId = id,
            globalTextureTransparency = textureTransparency,
            onGlobalTextureTransparencyChange = ::changeTransparency,
            onThemeSelected = ::select,
            onDismiss = {},
            embedded = true,
            gridHeader = gridHeader,
            editCopyLabel = if (globalOnly) null else context.getString(io.github.fpqc.doxa.R.string.style_theme_copy),
            customThemes = custom,
            onCustomThemesUpdated = {
                custom = it
                saveCustomThemes(context, it)
            },
        )
    }
}

// Preserve full contrast on electronic paper. Explicit themes supply their own ink.
internal fun systemEpubInk(dark: Boolean, eInk: Boolean): Color = when {
    !dark -> Color.Black
    eInk -> Color.White
    else -> Color(0xFFCCCCCC)
}
