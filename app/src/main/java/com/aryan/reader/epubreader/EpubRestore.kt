package com.aryan.reader.epubreader

import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

// Estimated chapter counts are positive before cached chapter starts are applied.
// Only the observable loading flag tells us when the startup layout is available.
internal suspend fun awaitRestoreLayout(isLoading: () -> Boolean): Boolean =
    withTimeoutOrNull(5_000L) {
        snapshotFlow { isLoading() }.first { !it }
        true
    } ?: false
