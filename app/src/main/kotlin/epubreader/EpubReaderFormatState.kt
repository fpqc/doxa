package io.github.fpqc.doxa.epubreader

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.font.FontFamily

/** One profile for one book. Delayed writes always use the scope that produced them. */
internal class EpubReaderFormatState(
    private val context: Context,
    private val bookId: String,
    val isLocal: Boolean = loadFormatIsLocal(context, bookId),
) {
    private val initialFormatSettings: FormatSettings = loadFormatSettings(context, bookId, isLocal)

    var currentFontSizeEm by mutableFloatStateOf(initialFormatSettings.fontSize)
    var currentLineHeight by mutableFloatStateOf(initialFormatSettings.lineHeight)
    var currentParagraphGap by mutableFloatStateOf(initialFormatSettings.paragraphGap)
    var currentImageSize by mutableFloatStateOf(initialFormatSettings.imageSize)
    var currentHorizontalMargin by mutableFloatStateOf(initialFormatSettings.horizontalMargin)
    var currentVerticalMargin by mutableFloatStateOf(initialFormatSettings.verticalMargin)
    var currentFontWeight by mutableIntStateOf(initialFormatSettings.fontWeight)
    var currentLetterSpacing by mutableFloatStateOf(initialFormatSettings.letterSpacing)
    var currentSpreadGapDp by mutableFloatStateOf(initialFormatSettings.spreadGapDp)
    var currentTextAlign by mutableStateOf(initialFormatSettings.textAlign)
    var currentFontFamily by mutableStateOf(initialFormatSettings.font)
        private set
    var currentCustomFontPath by mutableStateOf(initialFormatSettings.customPath)
        private set

    fun selectFont(font: ReaderFont, path: String?) {
        currentFontFamily = font
        currentCustomFontPath = path
    }

    fun reset(tab: FormatTab? = null) {
        if (tab == null || tab == FormatTab.Character) {
            currentFontSizeEm = DEFAULT_FONT_SIZE_VAL
            currentFontWeight = DEFAULT_FONT_WEIGHT_VAL
            currentLetterSpacing = DEFAULT_LETTER_SPACING_VAL
            selectFont(ReaderFont.ORIGINAL, null)
        }
        if (tab == null || tab == FormatTab.Paragraph) {
            currentLineHeight = DEFAULT_LINE_HEIGHT_VAL
            currentParagraphGap = DEFAULT_PARAGRAPH_GAP_VAL
            currentImageSize = DEFAULT_IMAGE_SIZE_VAL
            currentHorizontalMargin = DEFAULT_HORIZONTAL_MARGIN_VAL
            currentVerticalMargin = DEFAULT_VERTICAL_MARGIN_VAL
            currentSpreadGapDp = DEFAULT_SPREAD_GAP_DP_VAL
            currentTextAlign = ReaderTextAlign.DEFAULT
        }
    }

    // Capture a complete preference record, independent of either renderer.
    fun snapshot() = FormatSettings(
        fontSize = currentFontSizeEm,
        lineHeight = currentLineHeight,
        paragraphGap = currentParagraphGap,
        imageSize = currentImageSize,
        horizontalMargin = currentHorizontalMargin,
        verticalMargin = currentVerticalMargin,
        font = currentFontFamily,
        customPath = currentCustomFontPath,
        textAlign = currentTextAlign,
        fontWeight = currentFontWeight,
        letterSpacing = currentLetterSpacing,
        spreadGapDp = currentSpreadGapDp,
    )

    private var saved: FormatSettings = initialFormatSettings

    fun flush() = persist(snapshot())

    internal fun persist(value: FormatSettings) {
        if (value == saved) return
        with(value) {
            if (isLocal) {
                saveLocalReaderSettings(
                    context, bookId, fontSize, lineHeight, paragraphGap, imageSize, horizontalMargin,
                    verticalMargin, font, customPath, textAlign, fontWeight, letterSpacing, spreadGapDp, previous = saved,
                )
            } else {
                saveReaderSettings(
                    context, fontSize, lineHeight, paragraphGap, imageSize, horizontalMargin,
                    verticalMargin, font, customPath, textAlign, fontWeight, letterSpacing, spreadGapDp,
                )
            }
        }
        saved = value
    }

    fun switchTo(local: Boolean): EpubReaderFormatState {
        if (isLocal == local) return this
        // A new local profile inherits missing fields from the current global values.
        flush()
        val next = EpubReaderFormatState(context, bookId, local)
        saveFormatIsLocal(context, bookId, local)
        return next
    }

    val activeFontFamily: FontFamily by derivedStateOf {
        getComposeFontFamily(
            font = currentFontFamily,
            customFontPath = currentCustomFontPath,
            assetManager = context.assets
        )
    }
}

@Composable
internal fun rememberEpubReaderFormatState(
    context: Context,
    bookId: String,
    globalOnly: Boolean = false,
): MutableState<EpubReaderFormatState> {
    val profile = remember(context, bookId, globalOnly) {
        mutableStateOf(EpubReaderFormatState(context, bookId, !globalOnly && loadFormatIsLocal(context, bookId)))
    }
    val active = profile.value
    // Observe edits away from the host. Keep one write for a multi-field reset.
    LaunchedEffect(active) {
        snapshotFlow(active::snapshot).collect { active.persist(it) }
    }
    DisposableEffect(active) {
        onDispose { active.flush() }
    }
    return profile
}
