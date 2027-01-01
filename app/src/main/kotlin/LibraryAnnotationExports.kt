package io.github.fpqc.doxa

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.annotation.MainThread
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.fpqc.doxa.shared.AnnotationExportFormat
import java.util.UUID

/** One immutable snapshot per library export. Only the ViewModel retains the pending request. */
internal class LibraryAnnotationExports {
    class Request(val format: AnnotationExportFormat, val fileName: String, val contents: String) {
        // Re-register this exact picker after rotation. A new process never reuses its key.
        val registryKey = "doxa.annotation-export." + UUID.randomUUID()
    }

    var pending by mutableStateOf<Request?>(null)
        private set
    private var preparing = false
    private var launched = false

    @MainThread
    suspend fun prepare(render: suspend () -> Request?) {
        if (preparing || pending != null) return
        preparing = true
        try {
            pending = render()
        } finally {
            preparing = false
        }
    }

    @MainThread
    fun claimLaunch(request: Request): Boolean {
        if (pending !== request || launched) return false
        launched = true
        return true
    }

    @MainThread
    fun finish(request: Request): Boolean {
        if (pending !== request || !launched) return false
        pending = null
        launched = false
        return true
    }
}

@Composable
internal fun LibraryAnnotationPicker(viewModel: MainViewModel) {
    val owner = viewModel.annotationExports
    val request = owner.pending ?: return
    val registry = checkNotNull(LocalActivityResultRegistryOwner.current).activityResultRegistry
    val context = LocalContext.current
    DisposableEffect(registry, owner, request) {
        val launcher = registerAnnotationPicker(registry, owner, request, viewModel::saveAnnotationExport) { error ->
            val message = if (error is ActivityNotFoundException) {
                context.getString(R.string.document_picker_unavailable)
            } else {
                context.getString(R.string.error_exporting_annotations, error.localizedMessage ?: error.message.orEmpty())
            }
            viewModel.showBanner(message, isError = true)
        }
        onDispose { launcher.unregister() }
    }
}

@MainThread
internal fun registerAnnotationPicker(
    registry: ActivityResultRegistry,
    owner: LibraryAnnotationExports,
    request: LibraryAnnotationExports.Request,
    save: (String, Uri) -> Unit,
    onFailure: (Exception) -> Unit,
): ActivityResultLauncher<String> {
    val launcher = registry.register(request.registryKey, CreateDocument(request.format.mimeType)) { destination ->
        if (owner.finish(request) && destination != null) save(request.contents, destination)
    }
    if (owner.claimLaunch(request)) {
        try {
            launcher.launch(request.fileName)
        } catch (failure: Exception) {
            if (owner.finish(request)) onFailure(failure)
        }
    }
    return launcher
}
