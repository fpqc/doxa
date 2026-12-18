package io.github.fpqc.doxa.shared.ui

import androidx.compose.runtime.compositionLocalOf

enum class PageTurnStyle { IBOOKS, PLAY_BOOKS }

data class PageTurnStylePreference(val style: PageTurnStyle, val onChange: (PageTurnStyle) -> Unit)

val LocalPageTurnStyle = compositionLocalOf<PageTurnStylePreference?> { null }
