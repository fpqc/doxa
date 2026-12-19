package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalWindowInfo

/** Resolve the policy against the whole app window, before page gutters or reader insets. */
@Composable
internal fun ReaderPageSpreadMode.forReaderWindow(): ReaderPageSpreadMode {
    val window = LocalWindowInfo.current.containerSize
    return resolved(window.width, window.height)
}
