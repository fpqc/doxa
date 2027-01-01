package io.github.fpqc.doxa

import android.net.Uri
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.annotation.MainThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import io.github.fpqc.doxa.cloudlibrary.v3.BookGeneration
import io.github.fpqc.doxa.data.RecentFileItem
import java.util.UUID

/** The Library navigation entry owns the source while Android owns the destination picker. */
internal class LibraryOriginalPicker : ViewModel() {
    class Request(val item: RecentFileItem, private val generation: BookGeneration?) {
        val key = "doxa.save-original." + UUID.randomUUID()

        fun stillMatches(current: BookGeneration?): Boolean = generation != null && generation == current
    }

    var pending by mutableStateOf<Request?>(null)
        private set
    private var launched = false

    @MainThread
    fun start(item: RecentFileItem, generation: BookGeneration?) {
        if (pending == null) pending = Request(item, generation)
    }

    // A rotated screen can register after Android has already returned a destination.
    // Never reuse the old key after process death or infer a source from the current selection.
    @MainThread
    fun bind(
        registry: ActivityResultRegistry,
        request: Request,
        save: (Request, Uri) -> Unit,
        failed: (Exception) -> Unit,
    ): ActivityResultLauncher<String> {
        fun consume(): Boolean {
            if (pending !== request) return false
            pending = null
            launched = false
            return true
        }

        val launcher = registry.register(request.key, CreateDocument("application/octet-stream")) { destination ->
            if (consume() && destination != null) save(request, destination)
        }
        if (pending === request && !launched) {
            launched = true
            try {
                launcher.launch(request.item.suggestedOriginalFileName())
            } catch (failure: Exception) {
                if (consume()) failed(failure)
            }
        }
        return launcher
    }
}
