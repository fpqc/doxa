package io.github.fpqc.doxa.epubreader

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.ui.SharedReaderEpubTopBarHeight
import io.github.fpqc.doxa.shared.ui.SharedReaderTabStripHeight
import io.github.fpqc.doxa.shared.PageInfoMode
import io.github.fpqc.doxa.shared.shouldShowEpubPageInfoBar as shouldShowSharedEpubPageInfoBar
import io.github.fpqc.doxa.shared.shouldReserveEpubPageInfoBarSpace as shouldReserveSharedEpubPageInfoBarSpace

internal fun shouldShowEpubPageInfoBar(
    pageInfoMode: PageInfoMode,
    showReaderChrome: Boolean
): Boolean = shouldShowSharedEpubPageInfoBar(pageInfoMode, showReaderChrome)

internal fun shouldReserveEpubPageInfoBarSpace(
    pageInfoMode: PageInfoMode,
    showReaderChrome: Boolean,
    isNativeVerticalMode: Boolean
): Boolean = shouldReserveSharedEpubPageInfoBarSpace(pageInfoMode, showReaderChrome, isNativeVerticalMode)

/** Moves only the progress overlay. Opening tabs must never resize the book. */
internal fun epubPageInfoTopPadding(position: PageInfoPosition, toolbar: Boolean, tabs: Boolean): Dp {
    if (position != PageInfoPosition.TOP || !toolbar) return 0.dp
    return SharedReaderEpubTopBarHeight + if (tabs) SharedReaderTabStripHeight else 0.dp
}
