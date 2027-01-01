package io.github.fpqc.doxa.epubreader

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.shared.ReaderAutoScrollProfile

/** The inactive profile remains saved for the next switch, but never supplies live speed. */
internal class EpubReaderAutoScrollSpeedState(
    private val context: Context,
    private val bookId: String,
) {
    var isAutoScrollLocal by mutableStateOf(loadAutoScrollLocalMode(context, bookId))
        private set
    private var profile by mutableStateOf(restore())
    val autoScrollSpeed get() = profile.speed
    val autoScrollMinSpeed get() = profile.minSpeed
    val autoScrollMaxSpeed get() = profile.maxSpeed

    private fun restore(): ReaderAutoScrollProfile {
        val local = if (isAutoScrollLocal) loadAutoScrollLocalSettings(context, bookId) else null
        return ReaderAutoScrollProfile(
            local?.first ?: loadAutoScrollSpeed(context),
            local?.second ?: loadAutoScrollMinSpeed(context),
            local?.third ?: loadAutoScrollMaxSpeed(context),
        ).sanitized()
    }

    fun onToggleAutoScrollMode(newIsLocal: Boolean) {
        isAutoScrollLocal = newIsLocal
        saveAutoScrollLocalMode(context, bookId, newIsLocal)
        profile = restore()
        if (newIsLocal) saveLocal()
    }

    private fun saveLocal() =
        saveAutoScrollLocalSettings(context, bookId, autoScrollSpeed, autoScrollMinSpeed, autoScrollMaxSpeed)

    fun updateSpeed(newSpeed: Float) = update(profile.copy(speed = newSpeed).sanitized())
    fun updateMinSpeed(min: Float) = update(profile.withMinSpeed(min))
    fun updateMaxSpeed(max: Float) = update(profile.withMaxSpeed(max))

    private fun update(next: ReaderAutoScrollProfile) {
        val before = profile
        profile = next
        if (isAutoScrollLocal) return saveLocal()
        if (before.minSpeed != next.minSpeed) saveAutoScrollMinSpeed(context, next.minSpeed)
        if (before.maxSpeed != next.maxSpeed) saveAutoScrollMaxSpeed(context, next.maxSpeed)
        saveAutoScrollSpeed(context, next.speed)
    }
}

@Composable
internal fun rememberEpubReaderAutoScrollSpeedState(context: Context, bookId: String) =
    remember(context, bookId) { EpubReaderAutoScrollSpeedState(context, bookId) }
