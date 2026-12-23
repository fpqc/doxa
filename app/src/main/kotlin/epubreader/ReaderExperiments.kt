package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Process lifetime only. The library and reader have separate compositions. */
internal object ReaderExperiments {
    var composeContent by mutableStateOf(false)
    var curlStyle by mutableStateOf<io.github.fpqc.doxa.shared.ui.PageTurnStyle?>(null)
    var fallbackCount = 0
        private set

    /** Disable for this session until the user explicitly opts in again. */
    fun fallback(reason: String) {
        if (!composeContent) return
        composeContent = false
        fallbackCount++
        android.util.Log.w("DoxaContent", "Fallback #$fallbackCount to standard pager: $reason")
    }
}
