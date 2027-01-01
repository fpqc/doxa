package io.github.fpqc.doxa

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.navigation.NavHostController
import io.github.fpqc.doxa.epubreader.ControlPanel
import io.github.fpqc.doxa.epubreader.FormatSettings as AndroidFormatSettings
import io.github.fpqc.doxa.epubreader.FormatSettingsPage
import io.github.fpqc.doxa.epubreader.ReaderControls
import io.github.fpqc.doxa.epubreader.ReaderSettingsPage
import io.github.fpqc.doxa.epubreader.SettingsControlEditor
import io.github.fpqc.doxa.epubreader.formatBookId
import io.github.fpqc.doxa.epubreader.loadFormatSettings
import io.github.fpqc.doxa.epubreader.loadPageInfoMode
import io.github.fpqc.doxa.epubreader.loadPageInfoPosition
import io.github.fpqc.doxa.epubreader.loadPageSpreadMode
import io.github.fpqc.doxa.epubreader.loadSystemUiMode
import io.github.fpqc.doxa.epubreader.loadTapToNavigateSetting
import io.github.fpqc.doxa.epubreader.savePageSpreadMode
import io.github.fpqc.doxa.loadPdfReverseColorMode
import io.github.fpqc.doxa.pdf.loadPdfPageNumberOverlayVisible
import io.github.fpqc.doxa.pdf.loadPdfSystemUiMode
import io.github.fpqc.doxa.pdf.loadPdfThemeId
import io.github.fpqc.doxa.pdf.loadPdfVerticalPageGapVisible
import io.github.fpqc.doxa.pdf.savePdfPageNumberOverlayVisible
import io.github.fpqc.doxa.pdf.savePdfThemeId
import io.github.fpqc.doxa.pdf.savePdfVerticalPageGapVisible
import io.github.fpqc.doxa.shared.BuiltInPdfReaderThemes
import io.github.fpqc.doxa.shared.ReaderTheme
import io.github.fpqc.doxa.shared.ReaderTtsReplacementPreferences
import io.github.fpqc.doxa.shared.SharedSettingsDestination
import io.github.fpqc.doxa.shared.reader.ReaderReadingMode
import io.github.fpqc.doxa.shared.reader.ReaderSettings
import io.github.fpqc.doxa.shared.readerThemeById
import io.github.fpqc.doxa.shared.toReaderSettings
import io.github.fpqc.doxa.shared.toReaderSettingsFontFamily
import io.github.fpqc.doxa.shared.toSharedReaderTextAlign
import io.github.fpqc.doxa.tts.loadTtsMode
import kotlin.math.max
import kotlin.math.roundToInt

private const val ANDROID_SETTINGS_GLOBAL_BOOK_ID = "__global_reader_defaults__"

@Composable
internal fun rememberEpubDefaults(context: Context, mode: RenderMode) =
    remember(context, mode) { mutableStateOf(loadAndroidEpubReaderDefaultSettings(context, mode)) }

// Keep the launcher registered for the lifetime of Settings, including nested destinations.
@Composable
internal fun rememberSettingsDefaults(context: Context): SettingsDefaults {
    val textures = remember(context) { mutableStateOf(getImportedTextures(context)) }
    val texturePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            importReaderTexture(context, uri)?.let { textures.value = getImportedTextures(context) }
        }
    }
    val defaults = remember(context, texturePickerLauncher) {
        SettingsDefaults(context, textures) {
            texturePickerLauncher.launch(arrayOf("image/png", "image/jpeg", "image/webp", "image/gif", "image/bmp"))
        }
    }
    return defaults
}

internal class SettingsDefaults(
    private val context: Context,
    imported: androidx.compose.runtime.State<List<String>>,
    private val launchTexture: () -> Unit,
) {
    var pdf by mutableStateOf(loadAndroidPdfReaderDefaultSettings(context))
        private set
    var speech by mutableStateOf(loadTtsReplacementPreferences(context))
        private set
    var themes by mutableStateOf(loadCustomThemes(context))
        private set
    val textures by imported
    private var ttsMode by mutableStateOf(loadTtsMode(context))

    fun importTexture(current: ReaderSettings): ReaderSettings {
        launchTexture()
        return current
    }

    fun updateThemes(next: List<ReaderTheme>) {
        themes = next
        saveCustomThemes(context, next)
    }

    fun updateSpeech(next: ReaderTtsReplacementPreferences) {
        speech = next
        saveTtsReplacementPreferences(context, next)
    }

    fun updatePdf(next: ReaderSettings) {
        saveAndroidPdfReaderDefaultSettings(context, pdf, next)
        pdf = next
    }

    fun updateReader(viewModel: MainViewModel, previous: ReaderSettings, settings: ReaderSettings) {
        if (previous.readingMode != settings.readingMode) viewModel.setRenderMode(settings.toAndroidRenderMode())
        if (previous.rightToLeftPagination != settings.rightToLeftPagination)
            saveEpubRightToLeftPagination(context, settings.rightToLeftPagination)
        if (previous.pageSpreadMode != settings.pageSpreadMode) savePageSpreadMode(context, settings.pageSpreadMode)
    }

    @Composable
    fun Page(
        destination: SharedSettingsDestination,
        navController: NavHostController,
        uiState: ReaderScreenState,
        viewModel: MainViewModel,
        panel: ControlPanel,
        controls: ReaderControls,
        customFonts: List<io.github.fpqc.doxa.data.CustomFontEntity>,
        ttsState: io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState,
        modeLocked: Boolean,
        back: () -> Unit,
    ) {
        val fromReader = remember(navController) {
            navController.previousBackStackEntry?.destination?.route == io.github.fpqc.doxa.shared.ui.SharedMobileAppDestination.EPUB_READER.route
        }
        val book = uiState.selectedEpubBook.takeIf { fromReader }
        val formatBook = book?.let { formatBookId(uiState.selectedBookId, it.fileName, it.title) }
        when (destination) {
            SharedSettingsDestination.CHARACTER, SharedSettingsDestination.PARAGRAPH,
            SharedSettingsDestination.READING_THEMES -> FormatSettingsPage(
                destination, formatBook, book?.title, customFonts.filterNot { it.isDeleted }, viewModel::importFonts,
            )
            SharedSettingsDestination.READER_TOOLBAR_DEFAULTS ->
                SettingsControlEditor(panel, controls, back)
            SharedSettingsDestination.APP_COLORS -> io.github.fpqc.doxa.shared.ui.SharedAppThemeControls(
                appThemeMode = uiState.appThemeMode,
                appContrastOption = uiState.appContrastOption,
                appTextDimFactorLight = uiState.appTextDimFactorLight,
                appTextDimFactorDark = uiState.appTextDimFactorDark,
                appSeedColor = uiState.appSeedColor,
                customAppThemes = uiState.customAppThemes,
                onThemeModeChanged = viewModel::setAppThemeMode,
                onContrastOptionChanged = viewModel::setAppContrastOption,
                onTextDimFactorLightChanged = viewModel::setAppTextDimFactorLight,
                onTextDimFactorDarkChanged = viewModel::setAppTextDimFactorDark,
                onSeedColorChanged = viewModel::setAppSeedColor,
                onCustomThemeAdded = viewModel::addCustomAppTheme,
                onCustomThemeDeleted = viewModel::deleteCustomAppTheme,
            )
            SharedSettingsDestination.VOICE_SPEECH -> androidx.compose.foundation.layout.Column {
                TtsSettingsSheet(
                    isVisible = true,
                    showParagraphSpeech = true,
                    onDismiss = back,
                    currentMode = ttsMode,
                    onModeChange = { mode ->
                        ttsMode = mode
                        viewModel.ttsController.changeTtsMode(mode.name)
                    },
                    currentSpeakerId = ttsState.speakerId,
                    onSpeakerChange = viewModel.ttsController::changeSpeaker,
                    onDeviceVoiceChanged = viewModel.ttsController::changeDeviceVoice,
                    bookTitle = context.getString(R.string.reader_defaults)
                )
                ReaderPlaybackSettings { rate, pitch ->
                    if (ttsState.playbackSource == "READER") viewModel.ttsController.setPlaybackParameters(rate, pitch)
                }
            }
            else -> ReaderSettingsPage(
                destination, uiState.renderMode, viewModel::setRenderMode, modeLocked,
                formatBook, book?.title, speech,
                ::updateSpeech,
            ) { back() }
        }
    }
}

private fun loadAndroidEpubReaderDefaultSettings(
    context: Context,
    renderMode: RenderMode
): ReaderSettings {
    val format = loadFormatSettings(context, ANDROID_SETTINGS_GLOBAL_BOOK_ID, isLocal = false)
    val horizontalMargin = (48f * format.horizontalMargin).roundToInt().coerceIn(0, 160)
    val verticalMargin = (48f * format.verticalMargin).roundToInt().coerceIn(0, 160)
    val base = ReaderSettings(
        fontSize = (18f * format.fontSize).roundToInt().coerceIn(12, 42),
        fontWeight = format.fontWeight,
        letterSpacing = format.letterSpacing,
        lineSpacing = (1.45f * format.lineHeight).coerceIn(1.0f, 2.8f),
        margin = max(horizontalMargin, verticalMargin),
        readingMode = renderMode.toSharedReaderReadingMode(),
        rightToLeftPagination = loadEpubRightToLeftPagination(context),
        pageSpreadMode = loadPageSpreadMode(context),
        textAlign = format.textAlign.toSharedReaderTextAlign(),
        fontFamily = format.toSharedFontFamilyName(),
        paragraphSpacing = format.paragraphGap.coerceIn(0.5f, 2.5f),
        imageScale = format.imageSize.coerceIn(0.5f, 2.0f),
        horizontalMargin = horizontalMargin,
        verticalMargin = verticalMargin,
        themeId = loadReaderThemeId(context),
        textureAlpha = (1f - loadEpubTextureTransparency(context)).coerceIn(0f, 1f),
        customFontPath = format.customPath?.takeIf { it.isNotBlank() },
        systemUiMode = loadSystemUiMode(context),
        pageInfoMode = loadPageInfoMode(context),
        pageInfoPosition = loadPageInfoPosition(context),
    )
    return readerThemeById(base.themeId)?.toReaderSettings(base) ?: base
}

internal fun loadAndroidPdfReaderDefaultSettings(
    context: Context
): ReaderSettings {
    val base = ReaderSettings(
        themeId = loadPdfThemeId(context),
        rightToLeftPagination = loadPdfRightToLeftPagination(context),
        textureAlpha = (1f - loadGlobalTextureTransparency(context)).coerceIn(0f, 1f),
        systemUiMode = loadPdfSystemUiMode(context),
        pdfVerticalPageGapVisible = loadPdfVerticalPageGapVisible(context),
        pdfPageNumberOverlayVisible = loadPdfPageNumberOverlayVisible(context),
        pdfReverseColorMode = loadPdfReverseColorMode(context),
        pdfPreserveImageColors = loadExcludeImages(context),
        tapToNavigateEnabled = loadTapToNavigateSetting(context),
    )
    return BuiltInPdfReaderThemes.firstOrNull { it.id == base.themeId }?.toReaderSettings(base) ?: base
}

internal fun saveAndroidPdfReaderDefaultSettings(
    context: Context,
    previous: ReaderSettings,
    settings: ReaderSettings,
) {
    if (previous.rightToLeftPagination != settings.rightToLeftPagination)
        savePdfRightToLeftPagination(context, settings.rightToLeftPagination)
    if (previous.themeId != settings.themeId) savePdfThemeId(context, settings.themeId ?: "no_theme")
    if (previous.pdfVerticalPageGapVisible != settings.pdfVerticalPageGapVisible)
        savePdfVerticalPageGapVisible(context, settings.pdfVerticalPageGapVisible)
    if (previous.pdfPageNumberOverlayVisible != settings.pdfPageNumberOverlayVisible)
        savePdfPageNumberOverlayVisible(context, settings.pdfPageNumberOverlayVisible)
    if (previous.textureAlpha != settings.textureAlpha)
        saveGlobalTextureTransparency(context, 1f - settings.textureAlpha.coerceIn(0f, 1f))
}

private fun AndroidFormatSettings.toSharedFontFamilyName(): String {
    return customPath?.substringAfterLast('/')?.substringAfterLast('\\')?.takeIf { it.isNotBlank() }
        ?: font.toReaderSettingsFontFamily()
}

private fun RenderMode.toSharedReaderReadingMode(): ReaderReadingMode {
    return when (this) {
        RenderMode.PAGINATED -> ReaderReadingMode.PAGINATED
        RenderMode.VERTICAL_SCROLL -> ReaderReadingMode.VERTICAL
    }
}

private fun ReaderSettings.toAndroidRenderMode(): RenderMode {
    return when (readingMode) {
        ReaderReadingMode.PAGINATED -> RenderMode.PAGINATED
        ReaderReadingMode.VERTICAL -> RenderMode.VERTICAL_SCROLL
    }
}
