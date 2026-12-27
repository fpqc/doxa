package io.github.fpqc.doxa.audiobook

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.shared.SharedAudiobookPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Serialize reads with writes even when a sheet closes and reopens between taps.
// A confirmed edit must finish after the sheet leaves composition.
private val bookmarkIo = Dispatchers.IO.limitedParallelism(1)
private val bookmarkWrites = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

@Composable
internal fun rememberAudiobookBookmarks(bookId: String, parts: List<SharedAudiobookPart>): AudiobookBookmarks {
    val context = LocalContext.current.applicationContext
    val bookmarks = remember(context, bookId, parts) { AudiobookBookmarks(context, bookId, parts) }
    LaunchedEffect(bookmarks) { bookmarks.load() }
    return bookmarks
}

internal class AudiobookBookmarks(
    private val context: Context,
    bookId: String,
    parts: List<SharedAudiobookPart>,
) {
    private val store = AudiobookBookmarkStore(context.filesDir, bookId, parts)
    var positions by mutableStateOf<Map<Long, String>>(emptyMap())
        private set
    var ready by mutableStateOf(false)
        private set

    suspend fun load() {
        try {
            positions = withContext(bookmarkIo) { store.read() }
            ready = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Toast.makeText(context, R.string.audiobook_bookmarks_read_error, Toast.LENGTH_LONG).show()
        }
    }

    fun add(positionMs: Long, name: String = "") = edit(positionMs, name)
    fun remove(positionMs: Long) = edit(positionMs, null)

    private fun edit(positionMs: Long, name: String?) {
        if (!ready) return
        bookmarkWrites.launch {
            try {
                positions = withContext(bookmarkIo) { store.edit(positionMs, name) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Toast.makeText(context, R.string.audiobook_bookmarks_write_error, Toast.LENGTH_LONG).show()
            }
        }
    }
}
