package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.Composable
import io.github.fpqc.doxa.ReaderScreenOrientationSheet
import io.github.fpqc.doxa.shared.ui.SharedPerceptionLinesSheet

@Composable
internal fun EpubDisplaySheets(prefs: EpubReaderReadingPrefsState, paginated: Boolean) {
    if (prefs.showVisualOptionsSheet) {
        VisualOptionsSheet(
            systemUiMode = prefs.systemUiMode,
            onSystemUiModeChange = prefs::changeSystemUiMode,
            pageInfoMode = prefs.pageInfoMode,
            onPageInfoModeChange = prefs::changePageInfoMode,
            pageInfoPosition = prefs.pageInfoPosition,
            onPageInfoPositionChange = prefs::changePageInfoPosition,
            hideImages = prefs.hideImages,
            onHideImagesChange = prefs::changeHideImages,
            pageSpreadMode = prefs.pageSpreadMode,
            onPageSpreadModeChange = prefs::changePageSpreadMode,
            isPaginated = paginated,
            onDismiss = { prefs.showVisualOptionsSheet = false }
        )
    }

    if (prefs.showPerceptionLinesSheet) {
        SharedPerceptionLinesSheet(
            settings = prefs.perceptionLines,
            onSettingsChange = prefs::changePerceptionLines,
            onDismiss = { prefs.showPerceptionLinesSheet = false },
        )
    }

    if (prefs.showScreenOrientationSheet) {
        ReaderScreenOrientationSheet(
            selectedMode = prefs.screenOrientationMode,
            onModeSelected = prefs::changeScreenOrientationMode,
            onDismiss = { prefs.showScreenOrientationSheet = false }
        )
    }
}
