package io.github.fpqc.doxa.epubreader

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.fpqc.doxa.loadReaderTextureBitmap
import io.github.fpqc.doxa.shared.BuiltInReaderThemes
import io.github.fpqc.doxa.shared.EInkAppearance
import io.github.fpqc.doxa.shared.EInkDisplayProfile
import io.github.fpqc.doxa.shared.LocalEInkDisplay
import io.github.fpqc.doxa.shared.ReaderTheme
import io.github.fpqc.doxa.shared.toEInkGrey
import io.github.fpqc.doxa.shared.ui.DebugMarketingTheme
import io.github.fpqc.doxa.shared.ui.DebugMarketingThemeState

internal class EpubPaper(
    val background: Color,
    val ink: Color,
    val dark: Boolean,
    val textureId: String?,
    val textureAlpha: Float,
) {
    @Composable
    fun textureModifier(): Modifier {
        val context = LocalContext.current
        val brush = remember(textureId) {
            loadReaderTextureBitmap(context, textureId)?.let {
                ShaderBrush(ImageShader(it, TileMode.Repeated, TileMode.Repeated))
            }
        } ?: return Modifier
        return remember(brush, textureAlpha) {
            val alpha = textureAlpha.coerceIn(0f, 1f)
            Modifier.drawBehind { drawRect(brush, alpha = alpha) }
        }
    }
}

@Composable
internal fun rememberEpubPaper(style: BookStyle, custom: List<ReaderTheme>): EpubPaper {
    val marketing by DebugMarketingThemeState.enabled.collectAsStateWithLifecycle()
    val systemDark = isSystemInDarkTheme()
    val display = LocalEInkDisplay.current
    return remember(style.themeId, style.transparency, custom, marketing, systemDark, display) {
        resolveEpubPaper(style.themeId, style.transparency, custom, marketing, systemDark, display)
    }
}

internal fun resolveEpubPaper(
    id: String, transparency: Float, custom: List<ReaderTheme>, marketing: Boolean,
    systemDark: Boolean, display: EInkDisplayProfile,
): EpubPaper {
    val theme = if (marketing) DebugMarketingTheme.readerTheme else
        BuiltInReaderThemes.find { it.id == id } ?: custom.find { it.id == id } ?: BuiltInReaderThemes.first()
    // Only the system theme follows the panel polarity. Explicit colours keep their contrast.
    val system = theme.id == "system"
    val dark = when {
        !system -> theme.isDark
        display.enabled -> display.appearance == EInkAppearance.INK
        else -> systemDark
    }
    val background = if (!system) theme.backgroundColor else if (dark) Color.Black else Color.White
    val ink = if (system) systemEpubInk(dark, display.enabled) else theme.textColor
    return EpubPaper(
        if (display.monochromeContent) background.toEInkGrey() else background,
        if (display.monochromeContent) ink.toEInkGrey() else ink,
        dark,
        // Both colour and monochrome e-ink avoid textured backgrounds to limit ghosting.
        if (display.enabled) null else theme.textureId,
        if (display.enabled) 0f else 1f - transparency,
    )
}
