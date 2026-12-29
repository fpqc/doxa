package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp

/** The hub owns scrolling and navigation. Quick controls supply their own modal chrome. */
val LocalSettingsPage = staticCompositionLocalOf { false }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsSurface(
    onDismissRequest: () -> Unit,
    sheetState: SheetState,
    readerInsets: Boolean = false,
    content: @Composable () -> Unit,
) {
    when {
        LocalSettingsPage.current -> content()
        readerInsets -> ModalBottomSheet(
            onDismissRequest = onDismissRequest, sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            contentWindowInsets = { WindowInsets.navigationBars },
        ) { content() }
        else -> ModalBottomSheet(onDismissRequest = onDismissRequest, sheetState = sheetState) { content() }
    }
}

@Composable
internal fun Modifier.settingsScroll(maxHeight: Dp = Dp.Unspecified): Modifier =
    if (LocalSettingsPage.current) this else heightIn(max = maxHeight).verticalScroll(rememberScrollState())
