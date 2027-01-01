/*
 * Episteme Reader - A native Android document reader.
 * Copyright (C) 2026 Episteme
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * mail: epistemereader@gmail.com
 */
package io.github.fpqc.doxa.epubreader

import android.media.AudioManager
import android.view.KeyEvent
import android.view.View
import android.view.Window
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import io.github.fpqc.doxa.paginatedreader.AndroidEpubKeyCommand
import io.github.fpqc.doxa.paginatedreader.androidEpubKeyCommandOrNull
import io.github.fpqc.doxa.ReaderSystemBarsEffect
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.shared.reader.mobileEpubSystemBarBackdrops
import io.github.fpqc.doxa.shared.reader.mobileEpubSystemBarsVisibility
import io.github.fpqc.doxa.shared.reader.mobileReaderSystemBarIconFlags

@Composable
fun EpubReaderSystemUiController(
    window: Window?,
    view: View,
    showBars: Boolean,
    readerBackground: ComposeColor,
    systemUiMode: SystemUiMode
) {
    val systemBarIconFlags = mobileReaderSystemBarIconFlags(
        backdrops = mobileEpubSystemBarBackdrops(readerChromeVisible = showBars),
        chromeBackground = MaterialTheme.colorScheme.surface,
        contentBackground = readerBackground,
    )

    ReaderSystemBarsEffect(
        window, view, mobileEpubSystemBarsVisibility(systemUiMode, showBars),
        systemBarIconFlags, alwaysTransient = true,
    )
}

internal inline fun readerOwnsVolumeKey(
    code: Int, enabled: Boolean, readingAloud: Boolean, musicActive: () -> Boolean,
): Boolean = enabled && !readingAloud &&
    (code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_UP) && !musicActive()

internal fun Modifier.volumeScrollHandler(
    volumeScrollEnabled: Boolean,
    renderMode: RenderMode,
    isTtsActive: Boolean,
    audioManager: AudioManager,
    onVerticalStep: (Int) -> Unit,
    onNextPage: () -> Unit = {},
    onPrevPage: () -> Unit = {}
): Modifier = this.onPreviewKeyEvent { keyEvent ->
    val code = keyEvent.nativeKeyEvent.keyCode
    if (!readerOwnsVolumeKey(code, volumeScrollEnabled, isTtsActive) { audioManager.isMusicActive }) {
        return@onPreviewKeyEvent false
    }

    if (keyEvent.type == KeyEventType.KeyDown) {
        val isNext = keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN

        if (renderMode == RenderMode.VERTICAL_SCROLL) {
            onVerticalStep(if (isNext) 1 else -1)
        } else {
            if (isNext) onNextPage() else onPrevPage()
        }
    }
    true
}

fun Modifier.epubReaderKeyboardNavigationHandler(
    enabled: Boolean,
    renderMode: RenderMode,
    isRightToLeftPagination: Boolean,
    verticalLineScrollPx: Int,
    onVerticalScrollBy: (Int) -> Unit,
    onNextPage: () -> Unit,
    onPreviousPage: () -> Unit,
    onFirstPage: () -> Unit,
    onLastPage: () -> Unit
): Modifier = this.onPreviewKeyEvent { keyEvent ->
    if (!enabled) return@onPreviewKeyEvent false
    val command = androidEpubKeyCommandOrNull(
        keyCode = keyEvent.nativeKeyEvent.keyCode,
        rightToLeftPagination = isRightToLeftPagination,
        isCtrlPressed = keyEvent.nativeKeyEvent.isCtrlPressed
    ) ?: return@onPreviewKeyEvent false
    if (keyEvent.type != KeyEventType.KeyDown) {
        return@onPreviewKeyEvent when (command) {
            AndroidEpubKeyCommand.SCROLL_UP,
            AndroidEpubKeyCommand.SCROLL_DOWN -> renderMode == RenderMode.VERTICAL_SCROLL
            else -> true
        }
    }

    when (command) {
        AndroidEpubKeyCommand.SCROLL_UP -> {
            if (renderMode != RenderMode.VERTICAL_SCROLL) return@onPreviewKeyEvent false
            onVerticalScrollBy(-verticalLineScrollPx)
        }
        AndroidEpubKeyCommand.SCROLL_DOWN -> {
            if (renderMode != RenderMode.VERTICAL_SCROLL) return@onPreviewKeyEvent false
            onVerticalScrollBy(verticalLineScrollPx)
        }
        AndroidEpubKeyCommand.PREVIOUS_PAGE -> onPreviousPage()
        AndroidEpubKeyCommand.NEXT_PAGE -> onNextPage()
        AndroidEpubKeyCommand.FIRST_PAGE -> onFirstPage()
        AndroidEpubKeyCommand.LAST_PAGE -> onLastPage()
    }
    true
}
