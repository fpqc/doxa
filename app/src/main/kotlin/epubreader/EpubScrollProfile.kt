package io.github.fpqc.doxa.epubreader

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/** The inactive profile remains saved for the next switch, but never supplies live speed. */
internal class EpubReaderAutoScrollSpeedState(
    private val context: Context,
    private val bookId: String,
) {
    var isAutoScrollLocal by mutableStateOf(loadAutoScrollLocalMode(context, bookId))
        private set
    var autoScrollSpeed by mutableFloatStateOf(0f)
        private set
    var autoScrollMinSpeed by mutableFloatStateOf(0f)
        private set
    var autoScrollMaxSpeed by mutableFloatStateOf(0f)
        private set

    init {
        restore()
    }

    private fun restore() {
        val local = if (isAutoScrollLocal) loadAutoScrollLocalSettings(context, bookId) else null
        autoScrollSpeed = local?.first ?: loadAutoScrollSpeed(context)
        autoScrollMinSpeed = local?.second ?: loadAutoScrollMinSpeed(context)
        autoScrollMaxSpeed = local?.third ?: loadAutoScrollMaxSpeed(context)
    }

    fun onToggleAutoScrollMode(newIsLocal: Boolean) {
        isAutoScrollLocal = newIsLocal
        saveAutoScrollLocalMode(context, bookId, newIsLocal)
        restore()
        if (newIsLocal) saveLocal()
    }

    private fun saveLocal() =
        saveAutoScrollLocalSettings(context, bookId, autoScrollSpeed, autoScrollMinSpeed, autoScrollMaxSpeed)

    fun updateSpeed(newSpeed: Float) {
        autoScrollSpeed = newSpeed
        if (isAutoScrollLocal) saveLocal() else saveAutoScrollSpeed(context, newSpeed)
    }

    fun updateMinSpeed(min: Float) = updateBounds(min, maxOf(min, autoScrollMaxSpeed))

    fun updateMaxSpeed(max: Float) = updateBounds(minOf(max, autoScrollMinSpeed), max)

    private fun updateBounds(min: Float, max: Float) {
        val speed = autoScrollSpeed.coerceIn(min, max)
        if (!isAutoScrollLocal) {
            if (autoScrollMinSpeed != min) saveAutoScrollMinSpeed(context, min)
            if (autoScrollMaxSpeed != max) saveAutoScrollMaxSpeed(context, max)
            if (autoScrollSpeed != speed) saveAutoScrollSpeed(context, speed)
        }
        autoScrollMinSpeed = min
        autoScrollMaxSpeed = max
        autoScrollSpeed = speed
        if (isAutoScrollLocal) saveLocal()
    }
}

@Composable
internal fun rememberEpubReaderAutoScrollSpeedState(context: Context, bookId: String) =
    remember(context, bookId) { EpubReaderAutoScrollSpeedState(context, bookId) }
