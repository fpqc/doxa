package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.BuildConfig
import io.github.fpqc.doxa.shared.ui.PageTurnStyle

internal class PagerExperiment(buildType: String, flavor: String) {
    var enabled by mutableStateOf(buildType == "fastRelease" || (flavor == "libre" && buildType == "release"))
    private var followReader by mutableStateOf(enabled)
    private var overrideStyle by mutableStateOf<PageTurnStyle?>(null)

    fun style(preference: PageTurnStyle?) =
        if (followReader) preference ?: PageTurnStyle.PLAY_BOOKS else overrideStyle

    // Null is an explicit choice of Slide in Agent δ.
    fun select(style: PageTurnStyle?) {
        overrideStyle = style
        followReader = false
    }
}

/** Process lifetime only. The library and reader have separate compositions. */
internal object ReaderExperiments {
    const val DEFAULT_PREVIEW_MS = 200
    var previewMillis by androidx.compose.runtime.mutableIntStateOf(DEFAULT_PREVIEW_MS)
    var animateScrub by mutableStateOf(true)
    val pager = PagerExperiment(BuildConfig.BUILD_TYPE, BuildConfig.FLAVOR)
    var composeContent: Boolean
        get() = pager.enabled
        set(value) { pager.enabled = value }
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
