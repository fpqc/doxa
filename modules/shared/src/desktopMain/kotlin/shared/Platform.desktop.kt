package io.github.fpqc.doxa.shared

import androidx.compose.ui.input.pointer.PointerEvent

actual fun currentTimestamp(): Long = System.currentTimeMillis()

actual fun sharedPdfStylusBarrelPressed(event: PointerEvent): Boolean = false
