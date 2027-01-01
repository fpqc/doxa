package io.github.fpqc.doxa.shared.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import io.github.fpqc.doxa.shared.MobileStartupBehavior
import io.github.fpqc.doxa.shared.sharedStartupBehaviorValue
import io.github.fpqc.doxa.shared.BuiltInPdfReaderThemes
import io.github.fpqc.doxa.shared.SharedSettingsAction
import io.github.fpqc.doxa.shared.SharedSettingsDestination
import io.github.fpqc.doxa.shared.reader.ReaderSettings
import io.github.fpqc.doxa.shared.readerThemeById

/** Build previews from the current reader defaults and localized labels. */
internal fun sharedSettingsItemValues(
    epubDefaults: ReaderSettings,
    pdfDefaults: ReaderSettings,
    customFontCount: Int,
    fontSizeLabel: String,
    toolCountLabel: String,
    customFontCountLabel: String,
    versionLabel: String?,
): Map<String, String> = buildMap {
    put(
        SharedSettingsDestination.EPUB_FORMAT.name,
        listOfNotNull(
            epubDefaults.fontFamily.takeIf { it.isNotBlank() },
            fontSizeLabel.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
    )
    readerThemeById(epubDefaults.themeId)?.name?.let { themeName ->
        put(SharedSettingsDestination.EPUB_THEME_TEXTURE.name, themeName)
    }
    BuiltInPdfReaderThemes.firstOrNull { it.id == pdfDefaults.themeId }?.name?.let { themeName ->
        put(SharedSettingsDestination.PDF_APPEARANCE_DEFAULTS.name, themeName)
    }
    put(SharedSettingsDestination.READER_TOOLBAR_DEFAULTS.name, toolCountLabel)
    if (customFontCount > 0) {
        put(SharedSettingsAction.CUSTOM_FONTS.name, customFontCountLabel)
    }
    versionLabel?.takeIf { it.isNotBlank() }?.let { label ->
        put(SharedSettingsAction.ABOUT.name, label)
    }
}

/**
 * Resolves the localized labels for [sharedSettingsItemValues] from the shared resolver and
 * remembers the resulting map, so a host can hand it straight to `SharedSettingsHubInput.itemValues`.
 */
@Composable
fun rememberSharedSettingsItemValues(
    epubDefaults: ReaderSettings,
    pdfDefaults: ReaderSettings,
    toolCountLabel: String,
    customFontCount: Int,
    appVersion: String?,
): Map<String, String> {
    val fontSizeLabel = readerString(
        "settings_hub_value_font_size",
        "%1\$dsp",
        epubDefaults.fontSize
    )
    val customFontCountLabel = readerString(
        "settings_hub_value_fonts",
        "%1\$d fonts",
        customFontCount
    )
    val versionLabel = appVersion
        ?.takeIf { it.isNotBlank() }
        ?.let { version -> readerString("about_version_name", "Version %1\$s", version) }

    return remember(
        epubDefaults,
        pdfDefaults,
        customFontCount,
        fontSizeLabel,
        toolCountLabel,
        customFontCountLabel,
        versionLabel,
    ) {
        sharedSettingsItemValues(
            epubDefaults = epubDefaults,
            pdfDefaults = pdfDefaults,
            customFontCount = customFontCount,
            fontSizeLabel = fontSizeLabel,
            toolCountLabel = toolCountLabel,
            customFontCountLabel = customFontCountLabel,
            versionLabel = versionLabel,
        )
    }
}

/**
 * The value preview for the startup row: what the current choice actually does, in the same words
 * on both platforms.
 */
@Composable
fun rememberStartupBehaviorValue(behavior: MobileStartupBehavior): String = sharedStartupBehaviorValue(
    behavior = behavior,
    openLastBookLabel = readerString("startup_behavior_open_last", "Reopen the last book"),
    homeLabel = readerString("startup_behavior_home", "Start at your library"),
)
