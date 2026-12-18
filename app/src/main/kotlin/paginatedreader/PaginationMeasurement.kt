package io.github.fpqc.doxa.paginatedreader

import android.util.Log

/** Session lifecycle for external release measurements. No book or user identifiers.
 * These events contain no frame timings. A disposed layout cannot announce readiness. */
internal class PaginationMeasurement {
    private val session = System.nanoTime()
    private var pending = true

    init {
        Log.i("DoxaPagination", "$session start")
    }

    @Synchronized
    fun ready() {
        if (!pending) return
        pending = false
        Log.i("DoxaPagination", "$session ready")
    }

    @Synchronized
    fun close() {
        pending = false
        Log.i("DoxaPagination", "$session closed")
    }
}
