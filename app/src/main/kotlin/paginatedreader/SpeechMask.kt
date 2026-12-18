package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.unit.Constraints

/** One program per distinct set of publisher conditions. The attached bit
 * vector describes the text already handed to the service. */
data class SpeechMask internal constructor(
    internal val rules: List<SourceMedia.Condition>,
    private val outcomes: List<Boolean>
) {
    internal fun changes(bounds: Constraints, dark: Boolean): Boolean =
        SourceMedia(rules).evaluate(bounds, dark) != outcomes
}
