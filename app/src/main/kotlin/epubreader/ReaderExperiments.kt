package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Process lifetime only. The library and reader have separate compositions. */
internal object ReaderExperiments {
    var composeContent by mutableStateOf(false)
}
