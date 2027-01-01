package io.github.fpqc.doxa.shared.ui

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.text.TextLayoutResult

internal data class SharedNativeReaderTextSelection(
    val chapterIndex: Int,
    val pageIndex: Int,
    val startOffset: Int,
    val endOffset: Int,
    val text: String,
    val startPageIndex: Int = pageIndex,
    val endPageIndex: Int = pageIndex,
    val startBlockIndex: Int = -1,
    val endBlockIndex: Int = -1,
    val startBlockCharOffset: Int = startOffset,
    val endBlockCharOffset: Int = endOffset,
    val startLocalOffset: Int = 0,
    val endLocalOffset: Int = endOffset - startOffset,
    val startBaseCfi: String? = null,
    val endBaseCfi: String? = null,
    val rect: Rect = Rect.Zero,
    val textPerBlock: Map<String, String> = emptyMap()
) {
    val cfi: String
        get() = if (!startBaseCfi.isNullOrBlank() && !endBaseCfi.isNullOrBlank()) {
            "${startBaseCfi}:${startLocalOffset}|${endBaseCfi}:${endLocalOffset}"
        } else {
            "desktop:$chapterIndex:$startOffset:$endOffset"
        }
}

internal data class SharedNativeSelectionBlockKey(
    val pageIndex: Int,
    val blockIndex: Int,
    val blockCharOffset: Int
) {
    val stableKey: String get() = "$pageIndex:$blockIndex:$blockCharOffset"
}

internal data class SharedNativeTextBlockDescriptor(
    val chapterIndex: Int,
    val pageIndex: Int,
    val blockIndex: Int,
    val blockCharOffset: Int,
    val baseCfi: String?,
    val textStartOffset: Int,
    val text: String
) {
    val key: SharedNativeSelectionBlockKey
        get() = SharedNativeSelectionBlockKey(pageIndex, blockIndex, blockCharOffset)
}

internal data class SharedNativeTextLayoutInfo(
    val descriptor: SharedNativeTextBlockDescriptor,
    val layout: TextLayoutResult,
    val coordinates: LayoutCoordinates
)

internal data class SharedNativeTextPosition(
    val descriptor: SharedNativeTextBlockDescriptor,
    val localOffset: Int
)

internal enum class SharedNativeSelectionHandle {
    START,
    END
}
