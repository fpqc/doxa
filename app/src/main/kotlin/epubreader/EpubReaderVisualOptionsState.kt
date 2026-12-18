package io.github.fpqc.doxa.epubreader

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
