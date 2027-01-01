package io.github.fpqc.doxa.pdf

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.shared.ReaderAutoScrollProfile

/** Both the PDF viewport and controls read this book's single bounded speed. */
internal class PdfScrollProfile(private val context: Context, private val bookId: String) {
    var local by mutableStateOf(loadPdfAutoScrollLocalMode(context, bookId))
        private set
    var values by mutableStateOf(restore())
        private set

    private fun restore(): ReaderAutoScrollProfile {
        val saved = if (local) loadPdfAutoScrollLocalSettings(context, bookId) else null
        return ReaderAutoScrollProfile(
            saved?.first ?: loadPdfAutoScrollSpeed(context),
            saved?.second ?: loadPdfAutoScrollMinSpeed(context),
            saved?.third ?: loadPdfAutoScrollMaxSpeed(context),
        ).sanitized()
    }

    fun selectLocal(enabled: Boolean) {
        local = enabled
        savePdfAutoScrollLocalMode(context, bookId, enabled)
        values = restore()
        if (enabled) saveLocal()
    }

    private fun saveLocal() = savePdfAutoScrollLocalSettings(
        context, bookId, values.speed, values.minSpeed, values.maxSpeed,
    )

    fun updateSpeed(speed: Float) = update(values.copy(speed = speed).sanitized())
    fun updateMinSpeed(min: Float) = update(values.withMinSpeed(min))
    fun updateMaxSpeed(max: Float) = update(values.withMaxSpeed(max))

    private fun update(next: ReaderAutoScrollProfile) {
        val before = values
        values = next
        if (local) return saveLocal()
        if (before.minSpeed != next.minSpeed) savePdfAutoScrollMinSpeed(context, next.minSpeed)
        if (before.maxSpeed != next.maxSpeed) savePdfAutoScrollMaxSpeed(context, next.maxSpeed)
        savePdfAutoScrollSpeed(context, next.speed)
    }
}
