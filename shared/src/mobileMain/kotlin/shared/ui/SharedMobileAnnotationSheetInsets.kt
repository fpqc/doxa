package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity

// Reserve the larger bottom inset at the sheet boundary. Child imePadding consumes only
// the remainder on hosts where Material does not already pad the dialog for the keyboard.
@Composable
fun sharedMobileAnnotationSheetInsets(): WindowInsets =
    WindowInsets.navigationBars.union(WindowInsets.ime)

@Composable
fun currentAnnotationSheetLayout(): SharedMobileAnnotationSheetLayout =
    sharedMobileAnnotationSheetLayout(WindowInsets.ime.getBottom(LocalDensity.current) > 0)
