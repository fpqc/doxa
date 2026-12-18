package io.github.fpqc.doxa.shared.ios

import io.github.fpqc.doxa.shared.ui.SharedMobileUnifiedLibrarySelectionCapabilities

internal fun iosUnifiedLibrarySelectionCapabilities(): SharedMobileUnifiedLibrarySelectionCapabilities =
    SharedMobileUnifiedLibrarySelectionCapabilities(
        selectionActions = true,
        selectAll = true,
        pin = true,
        addToShelf = true,
        tag = true,
        info = true,
        save = true,
        share = true,
        exportAnnotations = true,
        delete = true,
    )
